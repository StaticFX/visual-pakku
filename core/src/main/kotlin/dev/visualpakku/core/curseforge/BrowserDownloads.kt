package dev.visualpakku.core.curseforge

import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.net.HttpJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.fileSize
import kotlin.io.path.getLastModifiedTime
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries

/**
 * "Search CurseForge in the browser": without an API key Visual Pakku can't search CurseForge, but
 * the website can. The user browses curseforge.com (opened with the pack's version and loader preset)
 * and downloads mods; Visual Pakku watches the Downloads folder and picks the files up.
 */
object CurseForgeBrowse {
    /** CurseForge's mod loader type ids, as used by the website's search filter. */
    private val loaderTypeIds = mapOf("forge" to 1, "fabric" to 4, "quilt" to 5, "neoforge" to 6)

    fun classSlug(kind: ProjectKind) = when (kind) {
        ProjectKind.MOD -> "mc-mods"
        ProjectKind.RESOURCE_PACK -> "texture-packs"
        ProjectKind.SHADER -> "shaders"
        ProjectKind.DATA_PACK -> "data-packs"
        ProjectKind.WORLD -> "worlds"
        ProjectKind.MODPACK -> "modpacks"
    }

    /** curseforge.com search with the pack's Minecraft version, loader (mods only) and kind preset. */
    fun searchUrl(query: String?, mcVersion: String?, loader: String?, kind: ProjectKind): String {
        val params = buildList {
            add("page" to "1"); add("pageSize" to "20"); add("sortBy" to if (query.isNullOrBlank()) "popularity" else "relevancy")
            add("class" to classSlug(kind))
            mcVersion?.let { add("version" to it) }
            if (kind == ProjectKind.MOD) loader?.lowercase()?.let(loaderTypeIds::get)?.let { add("gameVersionTypeId" to it.toString()) }
            query?.trim()?.takeIf { it.isNotEmpty() }?.let { add("search" to it) }
        }
        return "https://www.curseforge.com/minecraft/search?" + params.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, Charsets.UTF_8) }
    }
}

/** Where a downloaded file came from, if the browser recorded it. */
data class CurseForgeOrigin(val slug: String?, val fileId: Long?, val pageUrl: String?)

object DownloadOrigin {
    /**
     * The URLs a browser stored for a download: macOS keeps them in the kMDItemWhereFroms extended
     * attribute (a binary plist), Windows in the Zone.Identifier stream.
     */
    fun urls(file: Path): List<String> = runCatching {
        val os = System.getProperty("os.name").lowercase()
        when {
            os.contains("mac") -> macWhereFroms(file)
            os.contains("win") -> {
                val zone = Path.of(file.toString() + ":Zone.Identifier")
                Files.readAllLines(zone).mapNotNull { l -> l.substringAfter('=', "").takeIf { l.startsWith("HostUrl=") || l.startsWith("ReferrerUrl=") } }
            }
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

    private fun macWhereFroms(file: Path): List<String> {
        val hex = ProcessBuilder("xattr", "-px", "com.apple.metadata:kMDItemWhereFroms", file.toString())
            .redirectErrorStream(true).start().let { p -> p.inputStream.readBytes().decodeToString().also { p.waitFor() }.takeIf { p.exitValue() == 0 } }
            ?: return emptyList()
        val bytes = hex.filter { it.isLetterOrDigit() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        // let macOS parse its own plist format
        val plutil = ProcessBuilder("plutil", "-convert", "json", "-o", "-", "-").start()
        plutil.outputStream.use { it.write(bytes) }
        val json = plutil.inputStream.readBytes().decodeToString().also { plutil.waitFor() }
        return (Json.parseToJsonElement(json) as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
    }

    /**
     * "…curseforge.com/minecraft/mc-mods/example-mod/download/5846880" (referrer) and
     * "…forgecdn.net/files/5846/880/example-mod.jar" (file) both identify a CurseForge download.
     */
    fun curseForge(urls: List<String>): CurseForgeOrigin? {
        var slug: String? = null; var fileId: Long? = null; var page: String? = null
        for (u in urls) {
            Regex("""curseforge\.com/minecraft/[a-z-]+/([a-z0-9-]+)(?:/(?:download|files)/(\d+))?""").find(u)?.let { m ->
                slug = slug ?: m.groupValues[1]
                fileId = fileId ?: m.groupValues[2].toLongOrNull()
                page = page ?: u.substringBefore("/download").substringBefore("/files")
            }
            Regex("""forgecdn\.net/files/(\d+)/(\d+)/""").find(u)?.let { m ->
                fileId = fileId ?: (m.groupValues[1] + m.groupValues[2].padStart(3, '0')).toLongOrNull()
            }
        }
        return if (slug != null || fileId != null) CurseForgeOrigin(slug, fileId, page) else null
    }
}

/** A mod file the user downloaded, identified as far as possible. */
data class DownloadedMod(
    val file: Path,
    val kind: ProjectKind,
    /** Loaders the jar declares (fabric, quilt, forge, neoforge); empty for non-mods. */
    val loaders: Set<String>,
    val curseForge: CurseForgeOrigin?,
    /** The exact same file on Modrinth: added as a proper project, with dependencies. */
    val modrinth: SearchHit?,
    val modrinthVersion: String? = null,
    val modrinthGameVersions: List<String> = emptyList(),
    val side: Side = Side.BOTH,
)

/** Watches download folders for new, complete files. */
class DownloadWatcher(private val dirs: List<Path>, private val since: Long = System.currentTimeMillis()) {
    private val seen = HashSet<Path>()
    private val sizes = HashMap<Path, Long>()

    /** Files that appeared since the watcher started and stopped growing; each reported once. */
    fun poll(): List<Path> = dirs.filter { it.exists() }.flatMap { dir ->
        runCatching { dir.listDirectoryEntries() }.getOrDefault(emptyList())
    }.filter { p ->
        p.isRegularFile() && p !in seen && p.extension.lowercase() in setOf("jar", "zip") &&
            runCatching { p.getLastModifiedTime().toMillis() >= since - 2_000 }.getOrDefault(false)
    }.filter { p ->
        // a browser may still be writing it: only take it once the size stopped changing
        val size = runCatching { p.fileSize() }.getOrDefault(-1)
        val stable = size > 0 && sizes[p] == size
        sizes[p] = size
        stable
    }.onEach { seen.add(it) }
}

object DownloadIdentifier {
    @Serializable private data class MrVersion(
        @SerialName("project_id") val projectId: String,
        @SerialName("version_number") val versionNumber: String = "",
        val loaders: List<String> = emptyList(),
        @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    )
    @Serializable private data class MrProject(
        val id: String, val slug: String, val title: String, val description: String = "",
        @SerialName("icon_url") val iconUrl: String? = null, val downloads: Long = 0,
        @SerialName("project_type") val projectType: String = "mod",
        @SerialName("client_side") val clientSide: String = "required",
        @SerialName("server_side") val serverSide: String = "required",
        val categories: List<String> = emptyList(),
    )

    suspend fun identify(file: Path): DownloadedMod = withContext(Dispatchers.IO) {
        val kind = kindOf(file)
        val origin = DownloadOrigin.curseForge(DownloadOrigin.urls(file))?.let { o ->
            // browsers usually record only the CDN address and "curseforge.com/" as the referrer: find the project
            if (o.slug == null && o.fileId != null) o.copy(slug = CurseForgeLink.findSlug(file, o.fileId, kindOf(file))) else o
        }
        val sha1 = MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(file)).joinToString("") { "%02x".format(it) }
        val mr = runCatching { HttpJson.getJson<MrVersion>("https://api.modrinth.com/v2/version_file/$sha1?algorithm=sha1") }.getOrNull()
        val project = mr?.let { v -> runCatching { HttpJson.getJson<MrProject>("https://api.modrinth.com/v2/project/${v.projectId}") }.getOrNull() }
        val side = project?.let {
            when {
                it.serverSide == "unsupported" -> Side.CLIENT
                it.clientSide == "unsupported" -> Side.SERVER
                else -> Side.BOTH
            }
        } ?: if (kind == ProjectKind.RESOURCE_PACK || kind == ProjectKind.SHADER) Side.CLIENT else Side.BOTH
        DownloadedMod(
            file = file, kind = kind, loaders = if (kind == ProjectKind.MOD) loadersOf(file) else emptySet(), curseForge = origin,
            modrinth = project?.let { p ->
                SearchHit(p.id, p.title, p.description, "", p.iconUrl, p.downloads, mapOf(Platform.MODRINTH to p.slug), side, p.categories)
            },
            modrinthVersion = mr?.versionNumber, modrinthGameVersions = mr?.gameVersions.orEmpty(), side = side,
        )
    }

    /** jar: mod; zip: data pack (data/), shader (shaders/) or resource pack (assets/ or pack.mcmeta). */
    fun kindOf(file: Path): ProjectKind {
        if (file.extension.lowercase() == "jar") return ProjectKind.MOD
        return runCatching {
            ZipFile(file.toFile()).use { zip ->
                val names = zip.entries().asSequence().map { it.name }.take(5000).toList()
                when {
                    names.any { it.startsWith("shaders/") } -> ProjectKind.SHADER
                    names.any { it.startsWith("data/") } && names.none { it.startsWith("assets/") } -> ProjectKind.DATA_PACK
                    else -> ProjectKind.RESOURCE_PACK
                }
            }
        }.getOrDefault(ProjectKind.RESOURCE_PACK)
    }

    fun loadersOf(jar: Path): Set<String> = runCatching {
        ZipFile(jar.toFile()).use { zip ->
            buildSet {
                if (zip.getEntry("fabric.mod.json") != null) add("fabric")
                if (zip.getEntry("quilt.mod.json") != null) add("quilt")
                if (zip.getEntry("META-INF/neoforge.mods.toml") != null) add("neoforge")
                if (zip.getEntry("META-INF/mods.toml") != null) add("forge")
            }
        }
    }.getOrDefault(emptySet())

    /** Whether a jar made for [declared] loaders runs on [packLoader] (Quilt runs Fabric mods). */
    fun fitsLoader(declared: Set<String>, packLoader: String?): Boolean {
        if (declared.isEmpty() || packLoader == null) return true
        val l = packLoader.lowercase()
        return l in declared || (l == "quilt" && "fabric" in declared)
    }
}
