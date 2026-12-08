package dev.visualpakku.core.meta

import dev.visualpakku.core.MetadataService
import dev.visualpakku.core.model.DependencyEdge
import dev.visualpakku.core.model.DependencyGraph
import dev.visualpakku.core.model.DependencyType
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.net.HttpJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

/**
 * Fetches icons, human-readable version numbers and dependency lists from Modrinth in batches and
 * caches them in the app data dir. Version data never changes, so it is cached forever; project
 * data (icons, titles) may change and is refreshed once per app run.
 * CurseForge-only projects fall back to the required dependencies Pakku stores in the lockfile, and
 * get their icon and version name from CurseForge's public pages (no API key).
 */
class ModrinthMetadataService(private val cacheDir: Path) : MetadataService {
    @Serializable data class Dep(
        @SerialName("project_id") val projectId: String? = null,
        @SerialName("dependency_type") val type: String = "required",
    )
    @Serializable private data class MrProject(
        val id: String, val slug: String? = null, val title: String? = null, @SerialName("icon_url") val iconUrl: String? = null,
    )
    @Serializable private data class MrVersion(
        val id: String, @SerialName("version_number") val versionNumber: String, val dependencies: List<Dep> = emptyList(),
        val changelog: String? = null, @SerialName("date_published") val published: String? = null,
    )
    private val changelogs = HashMap<String, dev.visualpakku.core.model.VersionInfo>()
    @Serializable private data class CachedProject(val slug: String? = null, val title: String? = null, val icon: String? = null)
    /** A CurseForge project's icon (from cfwidget) and when it was asked for. */
    @Serializable private data class CfIcon(val url: String? = null, @SerialName("checked_at") val checkedAt: Long = 0)
    @Serializable private data class Disk(
        val versions: Map<String, String> = emptyMap(),
        val icons: Map<String, String?> = emptyMap(),
        val deps: Map<String, List<Dep>> = emptyMap(),
        val projects: Map<String, CachedProject> = emptyMap(),
        /** CurseForge mod id -> icon, for projects not on Modrinth. */
        @SerialName("cf_icons") val cfIcons: Map<String, CfIcon> = emptyMap(),
        /** CurseForge file id -> its version as shown on curseforge.com. Files never change. */
        @SerialName("cf_versions") val cfVersions: Map<String, String> = emptyMap(),
    )
    @Serializable private data class CfWidget(val thumbnail: String? = null)

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val file get() = cacheDir.resolve("metadata.json")
    private var disk: Disk? = null
    private val projectsFetchedThisRun = mutableSetOf<String>()

    override suspend fun metadata(entries: List<ProjectEntry>): Map<String, ProjectMeta> = withContext(Dispatchers.Default) { mutex.withLock {
        val d = load()
        fetchVersions(entries.mapNotNull { it.fileIds[Platform.MODRINTH] })
        fetchProjects(entries.mapNotNull { it.platformIds[Platform.MODRINTH] })
        // not on Modrinth: CurseForge without a key (cfwidget for the icon, curseforge.com for the version)
        val curseForgeOnly = entries.filter { Platform.MODRINTH !in it.platformIds && Platform.CURSEFORGE in it.platformIds }
        fetchCurseForge(curseForgeOnly)
        val now = disk!!
        entries.associate { e ->
            val cfId = e.platformIds[Platform.CURSEFORGE]
            val cfFile = e.fileIds[Platform.CURSEFORGE]
            e.id to ProjectMeta(
                iconUrl = e.platformIds[Platform.MODRINTH]?.let { now.projects[it]?.icon ?: now.icons[it] }
                    ?: cfId?.let { now.cfIcons[it]?.url },
                versionNumber = e.fileIds[Platform.MODRINTH]?.let { now.versions[it] }
                    ?: cfFile?.let { now.cfVersions[it] },
            )
        }.also { if (now != d) save() }
    } }

    override suspend fun projectIcons(modrinthIds: List<String>): Map<String, String?> = withContext(Dispatchers.Default) { mutex.withLock {
        load()
        fetchProjects(modrinthIds)
        save()
        modrinthIds.associateWith { disk!!.projects[it]?.icon }
    } }

    override suspend fun dependencies(entries: List<ProjectEntry>): DependencyGraph = withContext(Dispatchers.Default) { mutex.withLock {
        load()
        fetchVersions(entries.mapNotNull { it.fileIds[Platform.MODRINTH] })
        val mrDepIds = entries.mapNotNull { it.fileIds[Platform.MODRINTH] }
            .flatMap { disk!!.deps[it].orEmpty() }.mapNotNull { it.projectId }
        fetchProjects(mrDepIds)
        save()

        val byModrinth = entries.mapNotNull { e -> e.platformIds[Platform.MODRINTH]?.let { it to e.id } }.toMap()
        val byCurseForge = entries.mapNotNull { e -> e.platformIds[Platform.CURSEFORGE]?.let { it to e.id } }.toMap()
        val names = entries.associate { it.id to it.name }
        // Local jars satisfy a dependency when they declare the dependency's slug as mod id.
        fun norm(x: String) = x.lowercase().filter { it.isLetterOrDigit() }
        val byLocalModId = entries.flatMap { e -> e.localFile?.modIds.orEmpty().map { norm(it) to e.id } }.toMap()
        // The same mod can be in the pack from the other platform (e.g. imported from the CurseForge app):
        // Modrinth dependencies then match by slug or, failing that, by name on any platform.
        val bySlug = entries.flatMap { e -> e.slugs.values.map { norm(it) to e.id } }.toMap()
        val byName = entries.associate { norm(it.name) to it.id }
        val d = disk!!

        DependencyGraph(entries.associate { e ->
            val mrVersion = e.fileIds[Platform.MODRINTH]
            val edges = if (mrVersion != null && mrVersion in d.deps) {
                d.deps.getValue(mrVersion).mapNotNull { dep ->
                    val pid = dep.projectId ?: return@mapNotNull null
                    val proj = d.projects[pid]
                    val installed = byModrinth[pid]
                        ?: proj?.slug?.let { bySlug[norm(it)] ?: byLocalModId[norm(it)] }
                        ?: proj?.title?.let { byName[norm(it)] }
                    DependencyEdge(
                        type = typeOf(dep.type), name = installed?.let(names::get) ?: proj?.title ?: pid,
                        platformId = pid, platform = Platform.MODRINTH, slug = proj?.slug, iconUrl = proj?.icon,
                        installedEntryId = installed,
                    )
                }
            } else {
                // No Modrinth data (e.g. CurseForge-only): use the links Pakku keeps in the lockfile.
                e.dependencyIds.map { depId ->
                    DependencyEdge(DependencyType.REQUIRED, names[depId] ?: depId, depId, Platform.CURSEFORGE, null, null, depId)
                }
            }
            e.id to edges.distinctBy { it.platformId to it.type }
        })
    } }

    override suspend fun versions(ids: List<String>): Map<String, dev.visualpakku.core.model.VersionInfo> = mutex.withLock {
        val missing = ids.distinct().filter { it !in changelogs }
        quietly {
            missing.chunked(100).forEach { chunk ->
                HttpJson.getJson<List<MrVersion>>("https://api.modrinth.com/v2/versions?ids=" + idsParam(chunk)).forEach {
                    changelogs[it.id] = dev.visualpakku.core.model.VersionInfo(it.versionNumber, it.changelog?.takeIf { c -> c.isNotBlank() }, it.published)
                }
            }
        }
        ids.mapNotNull { id -> changelogs[id]?.let { id to it } }.toMap()
    }

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL).build()

    override suspend fun icon(url: String): ByteArray? = withContext(Dispatchers.IO) {
        val target = cacheDir.resolve("icons").resolve(sha1(url))
        if (target.exists()) return@withContext target.readBytes()
        try {
            val response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray())
            if (response.statusCode() !in 200..299) return@withContext null
            target.parent.createDirectories()
            target.writeBytes(response.body())
            response.body()
        } catch (_: Exception) {
            null
        }
    }

    // -- fetching (callers hold the mutex) --

    private suspend fun fetchVersions(ids: List<String>) {
        val missing = ids.distinct().filter { it !in disk!!.versions || it !in disk!!.deps }
        quietly {
            missing.chunked(100).forEach { chunk ->
                val got = HttpJson.getJson<List<MrVersion>>("https://api.modrinth.com/v2/versions?ids=" + idsParam(chunk))
                disk = disk!!.copy(
                    versions = disk!!.versions + got.associate { it.id to it.versionNumber },
                    deps = disk!!.deps + got.associate { it.id to it.dependencies },
                )
            }
        }
    }

    private suspend fun fetchProjects(ids: List<String>) {
        val missing = ids.distinct().filter { it !in projectsFetchedThisRun }
        quietly {
            missing.chunked(100).forEach { chunk ->
                val got = HttpJson.getJson<List<MrProject>>("https://api.modrinth.com/v2/projects?ids=" + idsParam(chunk))
                disk = disk!!.copy(projects = disk!!.projects + got.associate { it.id to CachedProject(it.slug, it.title, it.iconUrl) })
                projectsFetchedThisRun += chunk
            }
        }
    }

    /**
     * Icons and version names of projects only on CurseForge, without an API key. A few at a time:
     * these are one request per project or file. Icons are asked again after [CF_ICON_MAX_AGE_MS].
     */
    private suspend fun fetchCurseForge(entries: List<ProjectEntry>) {
        if (entries.isEmpty()) return
        val now = System.currentTimeMillis()
        val icons = entries.mapNotNull { it.platformIds[Platform.CURSEFORGE] }.distinct()
            .filter { id -> disk!!.cfIcons[id]?.let { now - it.checkedAt > CF_ICON_MAX_AGE_MS } ?: true }
        val files = entries.mapNotNull { e -> e.platformIds[Platform.CURSEFORGE]?.let { p -> e.fileIds[Platform.CURSEFORGE]?.let { p to it } } }
            .distinctBy { it.second }.filter { (_, f) -> f !in disk!!.cfVersions }
        val gotIcons = parallelQuietly(icons) { id ->
            id to CfIcon(HttpJson.getJson<CfWidget>("https://api.cfwidget.com/" + id.toLong()).thumbnail, now)
        }
        val gotVersions = parallelQuietly(files) { (projectId, fileId) ->
            val f = dev.visualpakku.core.curseforge.CurseForgeWeb.file(projectId.toLong(), fileId.toLong())
            fileId to f.displayName.ifBlank { f.fileName }.removeSuffix(".jar").removeSuffix(".zip")
        }
        disk = disk!!.copy(cfIcons = disk!!.cfIcons + gotIcons, cfVersions = disk!!.cfVersions + gotVersions)
    }

    /** [work] for every item, [CF_PARALLEL] at a time; items that fail are left out. */
    private suspend fun <T, R> parallelQuietly(items: List<T>, work: suspend (T) -> R): List<R> = coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(CF_PARALLEL)
        items.map { item ->
            async {
                gate.withPermit {
                    try { work(item) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                }
            }
        }.awaitAll().filterNotNull()
    }

    /** Metadata is cosmetic: network problems fall back to whatever is cached. */
    private suspend fun quietly(block: suspend () -> Unit) {
        try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    private fun typeOf(t: String) = when (t) {
        "optional" -> DependencyType.OPTIONAL
        "incompatible" -> DependencyType.INCOMPATIBLE
        "embedded" -> DependencyType.EMBEDDED
        else -> DependencyType.REQUIRED
    }

    private fun idsParam(ids: List<String>) = URLEncoder.encode(Json.encodeToString(ids), StandardCharsets.UTF_8)

    private suspend fun load(): Disk {
        disk?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            if (file.exists()) runCatching { json.decodeFromString<Disk>(file.readText()) }.getOrNull() else null
        } ?: Disk()
        disk = loaded
        return loaded
    }

    private suspend fun save() = withContext(Dispatchers.IO) {
        cacheDir.createDirectories()
        file.writeText(json.encodeToString(disk!!))
    }

    private companion object {
        const val CF_ICON_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        const val CF_PARALLEL = 6
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
