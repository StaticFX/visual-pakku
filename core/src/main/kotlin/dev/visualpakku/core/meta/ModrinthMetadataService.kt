package dev.visualpakku.core.meta

import dev.visualpakku.core.MetadataService
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.net.HttpJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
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
 * Fetches icons and human-readable version numbers from Modrinth in batches and caches them in
 * the app data dir. Version ids never change, so their numbers are cached forever; project icons
 * may change and are refreshed once per app run.
 * CurseForge-only projects get no metadata yet (would need the API key; can be added later).
 */
class ModrinthMetadataService(private val cacheDir: Path) : MetadataService {
    @Serializable private data class MrProject(val id: String, @SerialName("icon_url") val iconUrl: String? = null)
    @Serializable private data class MrVersion(val id: String, @SerialName("version_number") val versionNumber: String)
    @Serializable private data class Disk(val versions: Map<String, String> = emptyMap(), val icons: Map<String, String?> = emptyMap())

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val file get() = cacheDir.resolve("metadata.json")
    private var versions: MutableMap<String, String>? = null
    private var icons: MutableMap<String, String?>? = null
    private val iconsFetchedThisRun = mutableSetOf<String>()

    override suspend fun metadata(entries: List<ProjectEntry>): Map<String, ProjectMeta> = mutex.withLock {
        loadDisk()
        val v = versions!!
        val i = icons!!

        val projectIds = entries.mapNotNull { it.platformIds[Platform.MODRINTH] }.filter { it !in iconsFetchedThisRun }
        val versionIds = entries.mapNotNull { it.fileIds[Platform.MODRINTH] }.filter { it !in v }

        try {
            projectIds.chunked(100).forEach { chunk ->
                HttpJson.getJson<List<MrProject>>("https://api.modrinth.com/v2/projects?ids=" + idsParam(chunk))
                    .forEach { i[it.id] = it.iconUrl }
                iconsFetchedThisRun += chunk
            }
            versionIds.chunked(100).forEach { chunk ->
                HttpJson.getJson<List<MrVersion>>("https://api.modrinth.com/v2/versions?ids=" + idsParam(chunk))
                    .forEach { v[it.id] = it.versionNumber }
            }
            saveDisk()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Metadata is cosmetic: fall back to whatever is cached.
        }

        entries.associate { e ->
            e.id to ProjectMeta(
                iconUrl = e.platformIds[Platform.MODRINTH]?.let { i[it] },
                versionNumber = e.fileIds[Platform.MODRINTH]?.let { v[it] },
            )
        }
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

    private fun idsParam(ids: List<String>) =
        URLEncoder.encode(Json.encodeToString(ids), StandardCharsets.UTF_8)

    private suspend fun loadDisk() {
        if (versions != null) return
        val disk = withContext(Dispatchers.IO) {
            if (file.exists()) runCatching { json.decodeFromString<Disk>(file.readText()) }.getOrNull() else null
        } ?: Disk()
        versions = disk.versions.toMutableMap()
        icons = disk.icons.toMutableMap()
    }

    private suspend fun saveDisk() = withContext(Dispatchers.IO) {
        cacheDir.createDirectories()
        file.writeText(json.encodeToString(Disk(versions!!, icons!!)))
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
