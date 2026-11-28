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
)

/** Finds public modpacks on Modrinth and downloads their .mrpack for the import wizard. */
class ModpackBrowser {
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

    suspend fun search(query: String, offset: Int = 0): Outcome<Pair<List<SearchHit>, Int>> = net {
        val facets = Json.encodeToString(listOf(listOf("project_type:modpack")))
        val url = "https://api.modrinth.com/v2/search?query=" + enc(query) + "&facets=" + enc(facets) +
            "&limit=20&offset=$offset&index=" + (if (query.isBlank()) "downloads" else "relevance")
        val page = HttpJson.getJson<MrSearch>(url)
        Outcome.Ok(page.hits.map {
            SearchHit(it.id, it.title, it.description, it.author, it.iconUrl, it.downloads, mapOf(Platform.MODRINTH to it.slug), null, it.categories)
        } to page.totalHits)
    }

    /** Versions newest first, only those that ship an .mrpack. */
    suspend fun versions(projectId: String): Outcome<List<ModpackVersion>> = net {
        val list = HttpJson.getJson<List<MrVersion>>("https://api.modrinth.com/v2/project/${enc(projectId)}/version")
        Outcome.Ok(list.mapNotNull { v ->
            val f = v.files.firstOrNull { it.primary && it.filename.endsWith(".mrpack") } ?: v.files.firstOrNull { it.filename.endsWith(".mrpack") }
                ?: return@mapNotNull null
            ModpackVersion(v.id, v.versionNumber, v.gameVersions, v.loaders, v.published, v.type, f.filename, f.url, f.hashes["sha512"], f.size)
        })
    }

    /** Downloads the .mrpack into a temp folder, verifying its sha512. */
    suspend fun download(version: ModpackVersion, onProgress: suspend (Long, Long) -> Unit = { _, _ -> }): Outcome<Path> = net {
        withContext(Dispatchers.IO) {
            val target = Files.createTempDirectory("visual-pakku-modpack").resolve(version.fileName)
            val res = http.send(
                HttpRequest.newBuilder(URI.create(version.url)).timeout(Duration.ofMinutes(5)).header("User-Agent", PakkuBootstrap.USER_AGENT).GET().build(),
                HttpResponse.BodyHandlers.ofInputStream(),
            )
            if (res.statusCode() !in 200..299) return@withContext Outcome.Failure(CoreError.Network("HTTP ${res.statusCode()}"))
            val md = MessageDigest.getInstance("SHA-512")
            var done = 0L
            res.body().use { input ->
                DigestOutputStream(target.outputStream(), md).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); done += n; onProgress(done, version.size)
                    }
                }
            }
            if (version.sha512 != null && version.sha512 != md.digest().hex()) {
                target.deleteIfExists()
                return@withContext Outcome.Failure(CoreError.Network(tr("The download is corrupted (checksum mismatch).", "Der Download ist beschädigt (Prüfsumme stimmt nicht).")))
            }
            Outcome.Ok(target)
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, StandardCharsets.UTF_8)

    private suspend fun <T> net(block: suspend () -> Outcome<T>): Outcome<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }
}
