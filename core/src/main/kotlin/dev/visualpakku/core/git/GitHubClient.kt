package dev.visualpakku.core.git

import dev.visualpakku.core.i18n.tr

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.pakku.PakkuBootstrap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.future.await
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
import java.time.Duration
import dev.visualpakku.core.CoreLog

/**
 * GitHub login via the OAuth device flow (no client secret needed) plus the few REST calls the
 * app uses. The OAuth App's client id is configuration, not a secret, but still not hardcoded.
 */
class GitHubClient(private val clientId: () -> String?) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    @Serializable private data class DeviceCodeResponse(
        @SerialName("device_code") val deviceCode: String,
        @SerialName("user_code") val userCode: String,
        @SerialName("verification_uri") val verificationUri: String,
        val interval: Int = 5,
        @SerialName("expires_in") val expiresIn: Int = 900,
    )
    @Serializable private data class TokenResponse(
        @SerialName("access_token") val accessToken: String? = null,
        val error: String? = null,
        val interval: Int? = null,
    )
    @Serializable private data class UserResponse(val login: String, val id: Long, val name: String? = null, @SerialName("avatar_url") val avatarUrl: String? = null)
    @Serializable private data class RepoResponse(
        @SerialName("full_name") val fullName: String,
        @SerialName("clone_url") val cloneUrl: String,
        @SerialName("html_url") val htmlUrl: String,
        val private: Boolean = false,
        /** "public", "private" or "internal" (an organisation's members only). */
        val visibility: String? = null,
        val description: String? = null,
        val permissions: Permissions? = null,
    ) {
        fun toModel() = GitHubRepo(fullName, cloneUrl, htmlUrl, private, description, canPush = permissions?.push ?: true)
    }
    @Serializable private data class Permissions(val push: Boolean = false)
    @Serializable private data class CreateRepo(val name: String, val private: Boolean, val description: String, @SerialName("auto_init") val autoInit: Boolean = false)

    val isConfigured: Boolean get() = !clientId().isNullOrBlank()

    suspend fun startDeviceFlow(): Outcome<DeviceCode> = net {
        val id = clientId()?.takeIf { it.isNotBlank() } ?: return@net Outcome.Failure(CoreError.Pakku(NO_CLIENT_ID))
        val r = json.decodeFromString<DeviceCodeResponse>(
            postForm("https://github.com/login/device/code", mapOf("client_id" to id, "scope" to "repo"))
        )
        Outcome.Ok(DeviceCode(r.deviceCode, r.userCode, r.verificationUri, r.interval, r.expiresIn))
    }

    /** Polls until the user confirmed the code (returns the token), denied it, or it expired. */
    suspend fun awaitToken(code: DeviceCode): Outcome<String> = net {
        val id = clientId() ?: return@net Outcome.Failure(CoreError.Pakku(NO_CLIENT_ID))
        var interval = code.intervalSeconds.coerceAtLeast(1)
        val deadline = System.currentTimeMillis() + code.expiresInSeconds * 1000L
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            val r = json.decodeFromString<TokenResponse>(
                postForm(
                    "https://github.com/login/oauth/access_token",
                    mapOf("client_id" to id, "device_code" to code.deviceCode, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code"),
                )
            )
            when {
                r.accessToken != null -> return@net Outcome.Ok(r.accessToken)
                r.error == "authorization_pending" -> Unit
                r.error == "slow_down" -> interval = r.interval ?: (interval + 5)
                r.error == "access_denied" -> return@net Outcome.Failure(CoreError.Pakku(tr("GitHub sign-in was denied.", "Anmeldung auf GitHub abgelehnt.")))
                r.error == "expired_token" -> break
                else -> return@net Outcome.Failure(CoreError.Pakku("GitHub: ${r.error}"))
            }
        }
        Outcome.Failure(CoreError.Pakku(tr("The code expired. Please sign in again.", "Der Code ist abgelaufen. Bitte erneut anmelden.")))
    }

    suspend fun user(token: String): Outcome<GitHubUser> = net {
        val u = json.decodeFromString<UserResponse>(api("GET", "/user", token))
        Outcome.Ok(GitHubUser(u.login, u.id, u.name, u.avatarUrl))
    }

    suspend fun repos(token: String): Outcome<List<GitHubRepo>> = net {
        val list = json.decodeFromString<List<RepoResponse>>(api("GET", "/user/repos?per_page=100&sort=updated&affiliation=owner,collaborator,organization_member", token))
        Outcome.Ok(list.map { it.toModel() })
    }

    suspend fun createRepo(token: String, name: String, private: Boolean, description: String): Outcome<GitHubRepo> = net {
        val body = json.encodeToString(CreateRepo(name, private, description))
        Outcome.Ok(json.decodeFromString<RepoResponse>(api("POST", "/user/repos", token, body)).toModel())
    }

    /** One repository ("owner/name"), e.g. to see whether it is private before sharing. */
    /**
     * Whether [fullName] is private (true) or public (false), asked anew every time. Without a
     * [token] only a public repository answers; a private one looks like it doesn't exist (a failure).
     */
    suspend fun isPrivate(token: String?, fullName: String): Outcome<Boolean> = net {
        val r = json.decodeFromString<RepoResponse>(api("GET", "/repos/$fullName", token))
        Outcome.Ok(r.private || r.visibility == "private" || r.visibility == "internal")
    }

    suspend fun repo(token: String, fullName: String): Outcome<GitHubRepo> = net {
        Outcome.Ok(json.decodeFromString<RepoResponse>(api("GET", "/repos/$fullName", token)).toModel())
    }

    /** Invites a GitHub user to the repository with write access (they get an email/notification). */
    suspend fun invite(token: String, fullName: String, username: String): Outcome<Unit> = net {
        val user = username.trim().removePrefix("@")
        require(user.matches(Regex("^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})$"))) { tr("\"$username\" isn't a valid GitHub username.", "\"$username\" ist kein gültiger GitHub-Name.") }
        api("PUT", "/repos/$fullName/collaborators/$user", token, """{"permission":"push"}""")
        Outcome.Ok(Unit)
    }

    // -- HTTP --

    private suspend fun postForm(url: String, form: Map<String, String>): String {
        val body = form.entries.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, StandardCharsets.UTF_8) }
        val req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
            .header("Accept", "application/json").header("Content-Type", "application/x-www-form-urlencoded")
            .header("User-Agent", PakkuBootstrap.USER_AGENT)
            .POST(HttpRequest.BodyPublishers.ofString(body)).build()
        return send(req)
    }

    private suspend fun api(method: String, path: String, token: String?, body: String? = null): String {
        val req = HttpRequest.newBuilder(URI.create("https://api.github.com$path")).timeout(Duration.ofSeconds(20))
            .header("Accept", "application/vnd.github+json").apply { if (!token.isNullOrBlank()) header("Authorization", "Bearer $token") }
            .header("X-GitHub-Api-Version", "2022-11-28").header("User-Agent", PakkuBootstrap.USER_AGENT)
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .apply { if (body != null) header("Content-Type", "application/json") }
            .build()
        return send(req)
    }

    private suspend fun send(req: HttpRequest): String = withContext(Dispatchers.IO) {
        val res = http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).await()
        when (res.statusCode()) {
            in 200..299 -> res.body()
            401 -> throw IllegalStateException(tr("GitHub sign-in is invalid or expired. Please sign in again.", "GitHub-Anmeldung ungültig oder abgelaufen. Bitte neu anmelden."))
            422 -> throw IllegalStateException(tr("GitHub rejected the request (e.g. the repository name already exists).", "GitHub hat die Anfrage abgelehnt (z. B. Repository-Name existiert schon)."))
            else -> throw IllegalStateException(tr("GitHub responded with HTTP ${res.statusCode()}", "GitHub antwortet mit HTTP ${res.statusCode()}"))
        }
    }

    private suspend fun <T> net(block: suspend () -> Outcome<T>): Outcome<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { CoreLog.caught(e)
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }

    companion object {
        /** "owner/name" from a GitHub link or remote (https or ssh), else null. */
        fun fullNameOf(url: String?): String? {
            val u = url?.trim()?.removeSuffix("/")?.removeSuffix(".git") ?: return null
            return Regex("github\\.com[/:]([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)").find(u)?.groupValues?.get(1)
        }

        /** Clone URL for a pasted GitHub link ("https://github.com/o/r", "o/r", ssh …); null if it isn't one. */
        fun cloneUrlOf(input: String): String? {
            val t = input.trim()
            val full = fullNameOf(t) ?: t.takeIf { it.matches(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")) } ?: return null
            return "https://github.com/$full.git"
        }

        val NO_CLIENT_ID: String
            get() = tr("GitHub sign-in needs the client ID of a GitHub OAuth App (see README).", "Für den GitHub-Login fehlt die Client-ID einer GitHub OAuth App (siehe README).")
    }
}
