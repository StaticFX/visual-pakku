package dev.visualpakku.core.net

import dev.visualpakku.core.i18n.S

import dev.visualpakku.core.i18n.tr

import dev.visualpakku.core.pakku.PakkuBootstrap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** Small JSON-over-HTTP helper for the public metadata APIs core talks to directly (not via Pakku). */
internal object HttpJson {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NORMAL)
        .build()

    class HttpError(val status: Int, url: String) : Exception(S.hTTP(status, url))

    /** Streams [url] into [target] (via a temp file, so a failed download leaves nothing behind). */
    suspend fun download(url: String, target: java.nio.file.Path) = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(dev.visualpakku.core.net.Urls.toUri(url)).timeout(Duration.ofMinutes(5))
            .header("User-Agent", PakkuBootstrap.USER_AGENT).GET().build()
        val part = target.resolveSibling(target.fileName.toString() + ".part")
        val response = client.sendAsync(request, HttpResponse.BodyHandlers.ofFile(part)).await()
        if (response.statusCode() !in 200..299) { java.nio.file.Files.deleteIfExists(part); throw HttpError(response.statusCode(), url) }
        java.nio.file.Files.move(part, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(dev.visualpakku.core.net.Urls.toUri(url))
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", PakkuBootstrap.USER_AGENT)
            .header("Accept", "application/json")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .GET().build()
        val response = client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
        if (response.statusCode() !in 200..299) throw HttpError(response.statusCode(), url)
        response.body()
    }

    suspend inline fun <reified T> getJson(url: String, headers: Map<String, String> = emptyMap()): T =
        json.decodeFromString(get(url, headers))
}
