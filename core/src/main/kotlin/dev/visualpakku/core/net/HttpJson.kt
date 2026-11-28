package dev.visualpakku.core.net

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

    class HttpError(val status: Int, url: String) : Exception(tr("HTTP $status for $url", "HTTP $status für $url"))

    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String = withContext(Dispatchers.IO) {
        val request = HttpRequest.newBuilder(URI.create(url))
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
