package dev.visualpakku.core.importing

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.net.HttpJson
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.sync.Hashing.hex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
import java.nio.file.Files
import java.nio.file.Path
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Duration
import kotlin.io.path.deleteIfExists
import kotlin.io.path.outputStream

data class ModpackVersion(
    val id: String,
    val versionNumber: String,
    val gameVersions: List<String>,
    val loaders: List<String>,
    val published: String,
    val releaseType: String,
    val fileName: String,
    val url: String,
    val sha512: String?,
    val size: Long,
    val platform: Platform = Platform.MODRINTH,
    val sha1: String? = null,
)

/**
 * Versions and downloads of public modpacks for the import wizard. Searching goes through the
 * shared PlatformSearch (ProjectKind.MODPACK); CurseForge needs the API key, like everywhere else.
 */
class ModpackBrowser(private val curseForgeKey: () -> String? = { null }) {
    @Serializable private data class CfFiles(val data: List<CfFile>)
    @Serializable private data class CfHash(val value: String, val algo: Int)
    @Serializable private data class CfFile(
        val id: Long, val displayName: String = "", val fileName: String, val releaseType: Int = 1,
        val fileDate: String = "", val downloadUrl: String? = null, val gameVersions: List<String> = emptyList(),
        val hashes: List<CfHash> = emptyList(), val fileLength: Long = 0, val isServerPack: Boolean = false,
    )
    private val cfLoaders = setOf("forge", "neoforge", "fabric", "quilt")

    @Serializable private data class MrSearch(val hits: List<MrHit>, @SerialName("total_hits") val totalHits: Int)
    @Serializable private data class MrHit(
        @SerialName("project_id") val id: String, val slug: String, val title: String,
        val description: String = "", val author: String = "", @SerialName("icon_url") val iconUrl: String? = null,
        val downloads: Long = 0, @SerialName("display_categories") val categories: List<String> = emptyList(),
    )
    @Serializable private data class MrFile(val url: String, val filename: String, val primary: Boolean = false, val size: Long = 0, val hashes: Map<String, String> = emptyMap())
    @Serializable private data class MrVersion(
        val id: String, @SerialName("version_number") val versionNumber: String,
        @SerialName("game_versions") val gameVersions: List<String> = emptyList(), val loaders: List<String> = emptyList(),
        @SerialName("date_published") val published: String = "", @SerialName("version_type") val type: String = "release",
        val files: List<MrFile> = emptyList(),
    )

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()

    /** Versions newest first, only those that ship an .mrpack. */
    suspend fun versions(hit: SearchHit): Outcome<List<ModpackVersion>> {
        val cfId = hit.key.removePrefix("cf:").takeIf { hit.key.startsWith("cf:") }
        return if (cfId != null) curseForgeVersions(cfId) else versions(hit.key)
    }

    /** Versions of a modpack by its platform id, newest first. */
    suspend fun versions(platform: Platform, projectId: String): Outcome<List<ModpackVersion>> =
        if (platform == Platform.CURSEFORGE) curseForgeVersions(projectId) else versions(projectId)

    private suspend fun curseForgeVersions(modId: String): Outcome<List<ModpackVersion>> = net {
        val key = curseForgeKey()?.takeIf { it.isNotBlank() }
            ?: return@net Outcome.Failure(CoreError.Network(tr("CurseForge needs an API key (Settings).", "CurseForge braucht einen API-Key (Einstellungen).")))
        val files = HttpJson.getJson<CfFiles>("https://api.curseforge.com/v1/mods/${enc(modId)}/files?pageSize=50", mapOf("x-api-key" to key)).data
        Outcome.Ok(files.filter { !it.isServerPack }.sortedByDescending { it.fileDate }.map { f ->
            ModpackVersion(
                id = f.id.toString(), versionNumber = f.displayName.ifBlank { f.fileName },
                gameVersions = f.gameVersions.filter { v -> v.firstOrNull()?.isDigit() == true },
                loaders = f.gameVersions.map { it.lowercase() }.filter { it in cfLoaders },
                published = f.fileDate, releaseType = when (f.releaseType) { 2 -> "beta"; 3 -> "alpha"; else -> "release" },
                fileName = f.fileName, url = f.downloadUrl.orEmpty(), sha512 = null, size = f.fileLength,
                platform = Platform.CURSEFORGE, sha1 = f.hashes.firstOrNull { it.algo == 1 }?.value,
            )
        })
    }

    private suspend fun versions(projectId: String): Outcome<List<ModpackVersion>> = net {
        val list = HttpJson.getJson<List<MrVersion>>("https://api.modrinth.com/v2/project/${enc(projectId)}/version")
        Outcome.Ok(list.mapNotNull { v ->
            val f = v.files.firstOrNull { it.primary && it.filename.endsWith(".mrpack") } ?: v.files.firstOrNull { it.filename.endsWith(".mrpack") }
                ?: return@mapNotNull null
            ModpackVersion(v.id, v.versionNumber, v.gameVersions, v.loaders, v.published, v.type, f.filename, f.url, f.hashes["sha512"], f.size)
        })
    }

    /** Downloads the modpack file into a temp folder (or [into], where a finished download is reused), verifying its checksum. */
    suspend fun download(version: ModpackVersion, into: Path? = null, onProgress: suspend (Long, Long) -> Unit = { _, _ -> }): Outcome<Path> = net {
        if (version.url.isBlank()) return@net Outcome.Failure(CoreError.Network(tr(
            "The author doesn't allow downloads through other apps. Download it on curseforge.com and import the file.",
            "Der Autor erlaubt keine Downloads über andere Apps. Lade es auf curseforge.com herunter und importiere die Datei.")))
        // the name comes from the platform: one plain file name, or it could point anywhere
        if (!dev.visualpakku.core.local.SafePaths.isSingleName(version.fileName)) return@net Outcome.Failure(CoreError.Network(tr(
            "The modpack file has an invalid name: ${version.fileName}", "Die Modpack-Datei hat einen ungültigen Namen: ${version.fileName}")))
        withContext(Dispatchers.IO) {
            val target = (into?.also { Files.createDirectories(it) } ?: Files.createTempDirectory("visual-pakku-modpack")).resolve(version.fileName)
            val expectedHash = version.sha512 ?: version.sha1
            // a finished download is reused only if it's still exactly that file
            if (into != null && Files.isRegularFile(target, java.nio.file.LinkOption.NOFOLLOW_LINKS) && (expectedHash == null ||
                    expectedHash.equals(digestOf(target, if (version.sha512 != null) "SHA-512" else "SHA-1"), ignoreCase = true)))
                return@withContext Outcome.Ok(target)
            val res = http.send(
                HttpRequest.newBuilder(dev.visualpakku.core.net.Urls.toUri(version.url)).timeout(Duration.ofMinutes(5)).header("User-Agent", PakkuBootstrap.USER_AGENT).GET().build(),
                HttpResponse.BodyHandlers.ofInputStream(),
            )
            if (res.statusCode() !in 200..299) return@withContext Outcome.Failure(CoreError.Network("HTTP ${res.statusCode()}"))
            val partial = target.resolveSibling(version.fileName + ".part")
            val md = MessageDigest.getInstance(if (version.sha512 != null) "SHA-512" else "SHA-1")
            var done = 0L
            res.body().use { input ->
                // written under another name first, so an interrupted download is never taken for a finished one
                DigestOutputStream(partial.outputStream(), md).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n; onProgress(done, version.size)
                    }
                }
            }
            val expected = version.sha512 ?: version.sha1
            if (expected != null && !expected.equals(md.digest().hex(), ignoreCase = true)) {
                partial.deleteIfExists()
                return@withContext Outcome.Failure(CoreError.Network(tr("The download is corrupted (checksum mismatch).", "Der Download ist beschädigt (Prüfsumme stimmt nicht).")))
            }
            Files.move(partial, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            Outcome.Ok(target)
        }
    }

    private fun digestOf(file: Path, algorithm: String): String {
        val md = MessageDigest.getInstance(algorithm)
        Files.newInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().hex()
    }

    private fun enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8)

    private suspend fun <T> net(block: suspend () -> Outcome<T>): Outcome<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }
}
