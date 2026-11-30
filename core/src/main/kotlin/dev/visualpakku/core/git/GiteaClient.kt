package dev.visualpakku.core.git

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Gitea and Forgejo (same API, `/api/v1`), with a personal access token. */
class GiteaClient(baseUrl: String) : ServerHost(baseUrl) {
    override val kind = GitServerKind.GITEA
    override val tokenPageUrl: String get() = "$webUrl/user/settings/applications"
    private val json = Json { ignoreUnknownKeys = true }
    private fun auth(token: String) = mapOf("Authorization" to "token $token")

    @Serializable private data class User(val login: String, val id: Long, @SerialName("full_name") val fullName: String? = null,
                                          val email: String? = null, @SerialName("avatar_url") val avatarUrl: String? = null)
    @Serializable private data class Repo(
        @SerialName("full_name") val fullName: String, @SerialName("clone_url") val cloneUrl: String, @SerialName("html_url") val htmlUrl: String,
        val private: Boolean = false, val description: String? = null, val permissions: Permissions? = null,
    ) { fun toModel() = GitHubRepo(fullName, cloneUrl, htmlUrl, private, description?.ifBlank { null }, canPush = permissions?.push ?: true) }
    @Serializable private data class Permissions(val push: Boolean = false)
    @Serializable private data class Create(val name: String, val private: Boolean, val description: String, @SerialName("auto_init") val autoInit: Boolean = false)

    override suspend fun user(token: String): Outcome<GitHubUser> = net {
        val u = json.decodeFromString<User>(call("GET", "/api/v1/user", auth(token)))
        Outcome.Ok(GitHubUser(u.login, u.id, u.fullName?.ifBlank { null }, u.avatarUrl, email = u.email?.ifBlank { null }))
    }

    override suspend fun repos(token: String): Outcome<List<GitHubRepo>> = net {
        Outcome.Ok(json.decodeFromString<List<Repo>>(call("GET", "/api/v1/user/repos?limit=50", auth(token))).map { it.toModel() })
    }

    override suspend fun createRepo(token: String, name: String, private: Boolean, description: String): Outcome<GitHubRepo> = net {
        Outcome.Ok(json.decodeFromString<Repo>(call("POST", "/api/v1/user/repos", auth(token), json.encodeToString(Create(name, private, description)))).toModel())
    }

    override suspend fun repo(token: String, fullName: String): Outcome<GitHubRepo> = net {
        Outcome.Ok(json.decodeFromString<Repo>(call("GET", "/api/v1/repos/$fullName", auth(token))).toModel())
    }

    override suspend fun invite(token: String, fullName: String, username: String): Outcome<Unit> = net {
        val user = username.trim().removePrefix("@")
        require(user.matches(Regex("^[A-Za-z0-9_.-]+$"))) { tr("\"$username\" isn't a valid user name.", "\"$username\" ist kein gültiger Benutzername.") }
        call("PUT", "/api/v1/repos/$fullName/collaborators/$user", auth(token), """{"permission":"write"}""")
        Outcome.Ok(Unit)
    }
}
