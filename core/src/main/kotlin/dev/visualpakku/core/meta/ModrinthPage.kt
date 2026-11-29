package dev.visualpakku.core.meta

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.net.HttpJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URLEncoder

/** A Modrinth project page, as the app shows it: text, numbers, links and pictures. */
@Serializable
data class ModrinthPage(
    val id: String,
    val slug: String,
    val title: String,
    val description: String = "",
    /** The page text, Markdown. */
    val body: String = "",
    @SerialName("icon_url") val iconUrl: String? = null,
    val downloads: Long = 0,
    val followers: Long = 0,
    val categories: List<String> = emptyList(),
    @SerialName("project_type") val projectType: String = "mod",
    @SerialName("client_side") val clientSide: String = "",
    @SerialName("server_side") val serverSide: String = "",
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("issues_url") val issuesUrl: String? = null,
    @SerialName("wiki_url") val wikiUrl: String? = null,
    @SerialName("discord_url") val discordUrl: String? = null,
    val updated: String? = null,
    val license: License? = null,
    val gallery: List<Image> = emptyList(),
) {
    @Serializable data class License(val id: String = "", val name: String = "")
    @Serializable data class Image(val url: String, val title: String? = null, val featured: Boolean = false)

    val pageUrl: String get() = "https://modrinth.com/$projectType/$slug"

    companion object {
        suspend fun load(slugOrId: String): Outcome<ModrinthPage> = runCatching {
            HttpJson.getJson<ModrinthPage>("https://api.modrinth.com/v2/project/" + URLEncoder.encode(slugOrId, Charsets.UTF_8))
        }.fold({ Outcome.Ok(it) }, { Outcome.Failure(CoreError.Network(it.message ?: it.toString())) })
    }
}
