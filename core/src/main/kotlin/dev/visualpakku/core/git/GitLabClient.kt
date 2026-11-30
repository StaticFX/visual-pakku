package dev.visualpakku.core.git

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** GitLab (gitlab.com or self-managed, `/api/v4`), with a personal access token (scopes: api, write_repository). */
class GitLabClient(baseUrl: String) : ServerHost(baseUrl) {
    override val kind = GitServerKind.GITLAB
    override val tokenPageUrl: String get() = "$webUrl/-/user_settings/personal_access_tokens"
    override val nested = true
    private val json = Json { ignoreUnknownKeys = true }
    private fun auth(token: String) = mapOf("PRIVATE-TOKEN" to token)
    private fun enc(path: String) = URLEncoder.encode(path, StandardCharsets.UTF_8)

    @Serializable private data class User(val username: String, val id: Long, val name: String? = null, val email: String? = null,
                                          @SerialName("public_email") val publicEmail: String? = null, @SerialName("commit_email") val commitEmail: String? = null,
                                          @SerialName("avatar_url") val avatarUrl: String? = null)
    @Serializable private data class Access(@SerialName("access_level") val level: Int = 0)
    @Serializable private data class Perms(@SerialName("project_access") val project: Access? = null, @SerialName("group_access") val group: Access? = null)
    @Serializable private data class Project(
        val id: Long, @SerialName("path_with_namespace") val path: String, @SerialName("http_url_to_repo") val cloneUrl: String,
        @SerialName("web_url") val webUrl: String, val visibility: String = "private", val description: String? = null, val permissions: Perms? = null,
    ) {
        /** Developer (30) or more may push. Without permission info (e.g. right after creating) assume yes. */
        fun toModel() = GitHubRepo(path, cloneUrl, webUrl, visibility != "public", description?.ifBlank { null },
            canPush = permissions?.let { maxOf(it.project?.level ?: 0, it.group?.level ?: 0) >= 30 } ?: true)
    }
    @Serializable private data class Create(val name: String, val visibility: String, val description: String)
    @Serializable private data class Member(@SerialName("user_id") val userId: Long, @SerialName("access_level") val accessLevel: Int = 30)
    @Serializable private data class Found(val id: Long)

    override suspend fun user(token: String): Outcome<GitHubUser> = net {
        val u = json.decodeFromString<User>(call("GET", "/api/v4/user", auth(token)))
        Outcome.Ok(GitHubUser(u.username, u.id, u.name?.ifBlank { null }, u.avatarUrl,
            email = listOf(u.commitEmail, u.publicEmail, u.email).firstOrNull { !it.isNullOrBlank() }))
    }

    override suspend fun repos(token: String): Outcome<List<GitHubRepo>> = net {
        Outcome.Ok(json.decodeFromString<List<Project>>(call("GET", "/api/v4/projects?membership=true&per_page=100&order_by=last_activity_at", auth(token))).map { it.toModel() })
    }

    override suspend fun createRepo(token: String, name: String, private: Boolean, description: String): Outcome<GitHubRepo> = net {
        val body = json.encodeToString(Create(name, if (private) "private" else "public", description))
        Outcome.Ok(json.decodeFromString<Project>(call("POST", "/api/v4/projects", auth(token), body)).toModel())
    }

    override suspend fun repo(token: String, fullName: String): Outcome<GitHubRepo> = net {
        Outcome.Ok(json.decodeFromString<Project>(call("GET", "/api/v4/projects/${enc(fullName)}", auth(token))).toModel())
    }

    override suspend fun invite(token: String, fullName: String, username: String): Outcome<Unit> = net {
        val user = username.trim().removePrefix("@")
        require(user.matches(Regex("^[A-Za-z0-9_.-]+$"))) { tr("\"$username\" isn't a valid user name.", "\"$username\" ist kein gültiger Benutzername.") }
        val id = json.decodeFromString<List<Found>>(call("GET", "/api/v4/users?username=${enc(user)}", auth(token))).firstOrNull()?.id
            ?: return@net Outcome.Failure(dev.visualpakku.core.CoreError.Pakku(tr("There's no user @$user on $name.", "Auf $name gibt es keinen Benutzer @$user.")))
        call("POST", "/api/v4/projects/${enc(fullName)}/members", auth(token), json.encodeToString(Member(id)))
        Outcome.Ok(Unit)
    }
}
