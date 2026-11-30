package dev.visualpakku.core.git

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.pakku.PakkuBootstrap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** The kinds of Git server Visual Pakku can talk to. */
enum class GitServerKind(val label: String) { GITHUB("GitHub"), GITEA("Gitea / Forgejo"), GITLAB("GitLab") }

/**
 * A place packs live online: who you are there, your repositories, making one, looking one up and
 * inviting someone. GitHub, or your own Gitea/Forgejo or GitLab. Pushing and pulling don't go
 * through this (that's plain Git with the token, see [PackGit]); a host only answers which remote
 * URLs are its own.
 */
interface GitHost {
    val kind: GitServerKind
    /** Shown to people: "GitHub", "git.example.com". */
    val name: String
    /** The web address, e.g. "https://github.com". */
    val webUrl: String
    /** Where to make a personal access token. */
    val tokenPageUrl: String

    /** "owner/name" (GitLab: "group/sub/name") of a link or remote on this host, else null. */
    fun fullNameOf(url: String?): String?
    /** Clone URL for a pasted link or "owner/name" on this host; null if it isn't one. */
    fun cloneUrlOf(input: String): String?
    fun owns(url: String?): Boolean = fullNameOf(url) != null

    suspend fun user(token: String): Outcome<GitHubUser>
    suspend fun repos(token: String): Outcome<List<GitHubRepo>>
    suspend fun createRepo(token: String, name: String, private: Boolean, description: String): Outcome<GitHubRepo>
    suspend fun repo(token: String, fullName: String): Outcome<GitHubRepo>
    suspend fun invite(token: String, fullName: String, username: String): Outcome<Unit>

    companion object {
        /** A self-hosted server of [kind] at [url] ("https://git.example.com", maybe with a sub path). */
        fun server(kind: GitServerKind, url: String): GitHost = when (kind) {
            GitServerKind.GITEA -> GiteaClient(url)
            GitServerKind.GITLAB -> GitLabClient(url)
            GitServerKind.GITHUB -> error("GitHub isn't a self-hosted server")
        }
    }
}

/** HTTP and URL handling shared by the self-hosted servers. */
abstract class ServerHost(baseUrl: String) : GitHost {
    /** "https://git.example.com" or "https://example.com/gitea", without a trailing slash. */
    final override val webUrl: String = baseUrl.trim().removeSuffix("/").let { if ("://" in it) it else "https://$it" }
    private val uri = URI.create(webUrl)
    private val host: String = uri.host ?: webUrl
    private val basePath: String = uri.path.orEmpty().trim('/')
    override val name: String get() = host
    /** GitLab allows nested groups; Gitea is always owner/name. */
    protected open val nested: Boolean = false

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()

    override fun fullNameOf(url: String?): String? {
        val u = url?.trim()?.removeSuffix("/")?.removeSuffix(".git") ?: return null
        val prefix = Regex.escape(host) + "(?::\\d+)?[/:]" + (if (basePath.isEmpty()) "" else Regex.escape(basePath) + "/")
        val path = if (nested) "[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)+" else "[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"
        return Regex("$prefix($path)$").find(u)?.groupValues?.get(1)
    }

    override fun cloneUrlOf(input: String): String? {
        val t = input.trim()
        val full = fullNameOf(t) ?: t.takeIf { it.matches(Regex("^[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)+$")) && (nested || it.count { c -> c == '/' } == 1) } ?: return null
        return "$webUrl/$full.git"
    }

    protected suspend fun call(method: String, path: String, headers: Map<String, String>, body: String? = null): String {
        val req = HttpRequest.newBuilder(URI.create("$webUrl$path")).timeout(Duration.ofSeconds(20))
            .header("Accept", "application/json").header("User-Agent", PakkuBootstrap.USER_AGENT)
            .apply { headers.forEach { (k, v) -> header(k, v) }; if (body != null) header("Content-Type", "application/json") }
            .method(method, body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody())
            .build()
        return withContext(Dispatchers.IO) {
            val res = http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).await()
            when (res.statusCode()) {
                in 200..299 -> res.body()
                401, 403 -> throw IllegalStateException(tr("$name didn't accept the token. Check it and its permissions.", "$name hat den Token nicht akzeptiert. Prüfe ihn und seine Rechte."))
                404 -> throw IllegalStateException(tr("$name: not found (wrong address, or no access).", "$name: nicht gefunden (falsche Adresse oder kein Zugriff)."))
                409, 422 -> throw IllegalStateException(tr("$name rejected the request (e.g. the repository name already exists).", "$name hat die Anfrage abgelehnt (z. B. Repo-Name existiert schon)."))
                else -> throw IllegalStateException(tr("$name responded with HTTP ${res.statusCode()}", "$name antwortet mit HTTP ${res.statusCode()}"))
            }
        }
    }

    protected suspend fun <T> net(block: suspend () -> Outcome<T>): Outcome<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }
}
