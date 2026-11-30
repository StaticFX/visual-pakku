package dev.visualpakku.core.search

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.pakku.PakkuBootstrap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** A GitHub repository whose releases carry mod files, for "Add from GitHub". */
data class GitHubProject(
    val fullName: String,
    val name: String,
    val description: String,
    val owner: String,
    val avatarUrl: String?,
    val pageUrl: String,
    val releases: List<GitHubRelease>,
)

data class GitHubRelease(val tag: String, val title: String, val preRelease: Boolean, val publishedAt: String?, val files: List<GitHubAsset>)

data class GitHubAsset(val name: String, val size: Long)

/**
 * Reads a GitHub repository and its releases (the public REST API; with the user's token when
 * signed in, for the higher rate limit). Adding goes through Pakku's GitHub provider afterwards.
 */
class GitHubReleases(private val token: () -> String? = { null }) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()

    @Serializable private data class Repo(
        val name: String,
        @SerialName("full_name") val fullName: String,
        val description: String? = null,
        @SerialName("html_url") val htmlUrl: String,
        val owner: Owner,
    )
    @Serializable private data class Owner(val login: String, @SerialName("avatar_url") val avatarUrl: String? = null)
    @Serializable private data class Release(
        @SerialName("tag_name") val tag: String,
        val name: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        @SerialName("published_at") val publishedAt: String? = null,
        val assets: List<Asset> = emptyList(),
    )
    @Serializable private data class Asset(val name: String, val size: Long = 0)

    /** "owner/repo", a github.com link (also to a release), with an optional "@tag". */
    suspend fun lookup(input: String): Outcome<Pair<GitHubProject, String?>> {
        val ref = parse(input) ?: return Outcome.Failure(CoreError.Network(
            tr("That isn't a GitHub repository. Paste its link or write owner/repository.",
                "Das ist kein GitHub-Repository. Füge den Link ein oder schreibe besitzer/repository.")))
        return try {
            val repo = json.decodeFromString<Repo>(get("/repos/${ref.first}") ?: return Outcome.Failure(CoreError.Network(
                tr("There's no public repository ${ref.first} on GitHub.", "Auf GitHub gibt es kein öffentliches Repository ${ref.first}."))))
            val releases = json.decodeFromString<List<Release>>(get("/repos/${repo.fullName}/releases?per_page=30") ?: "[]")
                .filter { !it.draft }
                .map { r -> GitHubRelease(r.tag, r.name?.takeIf { it.isNotBlank() } ?: r.tag, r.prerelease, r.publishedAt,
                    r.assets.filter { usable(it.name) }.map { GitHubAsset(it.name, it.size) }) }
                .filter { it.files.isNotEmpty() }
            Outcome.Ok(GitHubProject(repo.fullName, repo.name, repo.description.orEmpty(), repo.owner.login, repo.owner.avatarUrl, repo.htmlUrl, releases) to ref.second)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            dev.visualpakku.core.CoreLog.caught(e)
            Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
        }
    }

    private suspend fun get(path: String): String? = withContext(Dispatchers.IO) {
        val req = HttpRequest.newBuilder(URI.create("https://api.github.com$path")).timeout(Duration.ofSeconds(20))
            .header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", PakkuBootstrap.USER_AGENT)
            .apply { token()?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
            .GET().build()
        val res = http.sendAsync(req, HttpResponse.BodyHandlers.ofString()).await()
        when (res.statusCode()) {
            in 200..299 -> res.body()
            404 -> null
            403, 429 -> error(tr("GitHub is limiting requests right now. Sign in to GitHub (Settings → Accounts) or try again later.",
                "GitHub begrenzt Anfragen gerade. Melde dich bei GitHub an (Einstellungen → Konten) oder versuche es später."))
            else -> error(tr("GitHub responded with HTTP ${res.statusCode()}", "GitHub antwortet mit HTTP ${res.statusCode()}"))
        }
    }

    companion object {
        /** Files a pack can use: jars (mods) and zips (resource packs, shaders), not sources or dev builds. */
        fun usable(name: String): Boolean {
            val n = name.lowercase()
            if (!(n.endsWith(".jar") || n.endsWith(".zip"))) return false
            return listOf("-sources", "-javadoc", "-dev", "-api.jar", "-slim").none { it in n }
        }

        /** (owner/repo, tag) from what the user typed, or null. */
        fun parse(input: String): Pair<String, String?>? {
            val t = input.trim().removeSuffix("/").removeSuffix(".git")
            if ("github.com" in t) {
                val base = Regex("github\\.com[/:]([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)").find(t)?.groupValues ?: return null
                val tag = Regex("/releases/tag/([^/?#]+)").find(t)?.groupValues?.get(1)
                return "${base[1]}/${base[2].removeSuffix(".git")}" to tag
            }
            val base = t.substringBefore('@')
            if (!base.matches(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$"))) return null
            return base to t.substringAfter('@', "").takeIf { it.isNotBlank() }
        }

        /**
         * The file of [release] that fits the pack best: names that mention its loader and Minecraft
         * version first, then the loader alone, then the version, else the first one.
         */
        fun suggest(release: GitHubRelease, mcVersion: String?, loader: String?): GitHubAsset? {
            fun has(a: GitHubAsset, s: String?) = s != null && s.lowercase() in a.name.lowercase()
            val other = listOf("fabric", "forge", "neoforge", "quilt").filter { it != loader?.lowercase() }
            val fitting = release.files.filterNot { a -> loader != null && other.any { o -> has(a, o) && !has(a, loader) } }
            return fitting.firstOrNull { has(it, loader) && has(it, mcVersion) } ?: fitting.firstOrNull { has(it, loader) }
                ?: fitting.firstOrNull { has(it, mcVersion) } ?: fitting.firstOrNull() ?: release.files.firstOrNull()
        }

        /**
         * The search hit that goes into the change list. Its GitHub "slug" carries the choice for the
         * installer: `owner/repo@tag#file`.
         */
        fun hitFor(project: GitHubProject, release: GitHubRelease, file: GitHubAsset) = SearchHit(
            key = "gh:${project.fullName.lowercase()}",
            name = project.name,
            summary = project.description,
            author = project.owner,
            iconUrl = project.avatarUrl,
            downloads = 0,
            slugs = mapOf(Platform.GITHUB to "${project.fullName}@${release.tag}#${file.name}"),
            side = null,
            categories = emptyList(),
        )

        /** (owner/repo, tag, file name) from a hit made by [hitFor]. */
        fun choiceOf(slug: String): Triple<String, String?, String?> {
            val repo = slug.substringBefore('@').substringBefore('#')
            val tag = slug.substringAfter('@', "").substringBefore('#').takeIf { it.isNotBlank() }
            val file = slug.substringAfter('#', "").takeIf { it.isNotBlank() }
            return Triple(repo, tag, file)
        }
    }
}
