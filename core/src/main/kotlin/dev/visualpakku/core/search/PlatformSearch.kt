package dev.visualpakku.core.search

import dev.visualpakku.core.i18n.tr

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.ProjectSearch
import dev.visualpakku.core.model.Category
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.SearchPage
import dev.visualpakku.core.model.SearchQuery
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.net.HttpJson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Combined search over Modrinth (public API) and CurseForge (official API, only with a key).
 * Hits with the same slug on both platforms are merged into one.
 */
class PlatformSearch(private val curseForgeKey: () -> String?) : ProjectSearch {

    override suspend fun search(query: SearchQuery, platforms: Set<Platform>): Outcome<SearchPage> = coroutineScope {
        val key = curseForgeKey()?.takeIf { it.isNotBlank() }
        val mr = if (Platform.MODRINTH in platforms) async { runCatchingNet { modrinth(query) } } else null
        val cf = if (Platform.CURSEFORGE in platforms && key != null) async { runCatchingNet { curseForge(query, key) } } else null

        val mrResult = mr?.await()
        val cfResult = cf?.await()
        val warnings = buildList {
            (mrResult as? Outcome.Failure)?.let { add("Modrinth: ${it.error.message}") }
            (cfResult as? Outcome.Failure)?.let { add("CurseForge: ${it.error.message}") }
        }
        val mrPage = (mrResult as? Outcome.Ok)?.value
        val cfPage = (cfResult as? Outcome.Ok)?.value
        if (mrPage == null && cfPage == null) {
            return@coroutineScope Outcome.Failure(
                (mrResult as? Outcome.Failure)?.error ?: (cfResult as? Outcome.Failure)?.error
                    ?: CoreError.Network(tr("No platform available", "Keine Plattform verfügbar"))
            )
        }
        Outcome.Ok(
            SearchPage(
                hits = merge(mrPage?.hits.orEmpty(), cfPage?.hits.orEmpty()),
                totalHits = maxOf(mrPage?.totalHits ?: 0, cfPage?.totalHits ?: 0),
                warnings = warnings,
            )
        )
    }

    override suspend fun categories(kind: ProjectKind): Outcome<List<Category>> = runCatchingNet {
        val type = modrinthType(kind)
        HttpJson.getJson<List<MrCategory>>("https://api.modrinth.com/v2/tag/category")
            .filter { it.projectType == (if (kind == ProjectKind.DATA_PACK) "mod" else type) && it.header == "categories" }
            .map { Category(it.name, kind) }
            .sortedBy { it.id }
    }

    // -- MODRINTH --

    @Serializable private data class MrCategory(val name: String, @SerialName("project_type") val projectType: String, val header: String)

    @Serializable private data class MrSearch(val hits: List<MrHit>, @SerialName("total_hits") val totalHits: Int)

    @Serializable private data class MrHit(
        @SerialName("project_id") val id: String,
        val slug: String,
        val title: String,
        val description: String = "",
        val author: String = "",
        @SerialName("icon_url") val iconUrl: String? = null,
        val downloads: Long = 0,
        @SerialName("display_categories") val categories: List<String> = emptyList(),
        @SerialName("client_side") val clientSide: String = "unknown",
        @SerialName("server_side") val serverSide: String = "unknown",
    )

    private suspend fun modrinth(q: SearchQuery): SearchPage {
        val facets = buildList {
            add(listOf("project_type:${modrinthType(q.kind)}"))
            q.mcVersion?.let { add(listOf("versions:$it")) }
            if (q.kind == ProjectKind.MOD) q.loader?.let { add(listOf("categories:$it")) }
            q.category?.let { add(listOf("categories:$it")) }
        }
        val url = "https://api.modrinth.com/v2/search?" + params(
            "query" to q.text,
            "facets" to Json.encodeToString(facets),
            "limit" to q.limit.toString(),
            "offset" to q.offset.toString(),
            "index" to if (q.text.isBlank()) "downloads" else "relevance",
        )
        val page = HttpJson.getJson<MrSearch>(url)
        return SearchPage(
            page.hits.map { h ->
                SearchHit(
                    key = h.id, name = h.title, summary = h.description, author = h.author, iconUrl = h.iconUrl,
                    downloads = h.downloads, slugs = mapOf(Platform.MODRINTH to h.slug),
                    side = sideOf(h.clientSide, h.serverSide), categories = h.categories,
                )
            },
            page.totalHits,
        )
    }

    // -- CURSEFORGE --

    @Serializable private data class CfSearch(val data: List<CfMod>, val pagination: CfPagination)
    @Serializable private data class CfPagination(val totalCount: Int = 0)
    @Serializable private data class CfMod(
        val id: Long,
        val slug: String,
        val name: String,
        val summary: String = "",
        val downloadCount: Double = 0.0,
        val logo: CfLogo? = null,
        val authors: List<CfAuthor> = emptyList(),
        val categories: List<CfCategory> = emptyList(),
    )
    @Serializable private data class CfLogo(val thumbnailUrl: String? = null)
    @Serializable private data class CfAuthor(val name: String)
    @Serializable private data class CfCategory(val slug: String)

    private suspend fun curseForge(q: SearchQuery, key: String): SearchPage {
        val url = "https://api.curseforge.com/v1/mods/search?" + params(
            "gameId" to "432",
            "classId" to curseForgeClass(q.kind).toString(),
            "searchFilter" to q.text,
            "gameVersion" to q.mcVersion,
            "modLoaderType" to q.loader?.takeIf { q.kind == ProjectKind.MOD }?.let(::curseForgeLoader)?.toString(),
            "sortField" to if (q.text.isBlank()) "6" else "2", // 6 = total downloads, 2 = popularity
            "sortOrder" to "desc",
            "pageSize" to q.limit.toString(),
            "index" to q.offset.toString(),
        )
        val page = HttpJson.getJson<CfSearch>(url, mapOf("x-api-key" to key))
        return SearchPage(
            page.data.map { m ->
                SearchHit(
                    key = "cf:${m.id}", name = m.name, summary = m.summary, author = m.authors.firstOrNull()?.name.orEmpty(),
                    iconUrl = m.logo?.thumbnailUrl, downloads = m.downloadCount.toLong(),
                    slugs = mapOf(Platform.CURSEFORGE to m.slug), side = null, categories = m.categories.map { it.slug },
                )
            },
            page.pagination.totalCount,
        )
    }

    companion object {
        /** Modrinth order first; CurseForge hits with the same slug are folded into the Modrinth hit. */
        internal fun merge(modrinth: List<SearchHit>, curseForge: List<SearchHit>): List<SearchHit> {
            val cfBySlug = curseForge.associateBy { it.slugs.getValue(Platform.CURSEFORGE).lowercase() }
            val used = mutableSetOf<String>()
            val merged = modrinth.map { mr ->
                val slug = mr.slugs.getValue(Platform.MODRINTH).lowercase()
                val cf = cfBySlug[slug] ?: return@map mr
                used += slug
                mr.copy(slugs = mr.slugs + cf.slugs, downloads = mr.downloads + cf.downloads)
            }
            return merged + curseForge.filter { it.slugs.getValue(Platform.CURSEFORGE).lowercase() !in used }
        }

        internal fun sideOf(client: String, server: String): Side? {
            val c = client == "required" || client == "optional"
            val s = server == "required" || server == "optional"
            return when {
                c && s -> Side.BOTH
                c -> Side.CLIENT
                s -> Side.SERVER
                else -> null
            }
        }

        private fun modrinthType(kind: ProjectKind) = when (kind) {
            ProjectKind.MOD -> "mod"
            ProjectKind.RESOURCE_PACK -> "resourcepack"
            ProjectKind.SHADER -> "shader"
            ProjectKind.DATA_PACK -> "datapack"
            ProjectKind.WORLD -> "mod"
            ProjectKind.MODPACK -> "modpack"
        }

        private fun curseForgeClass(kind: ProjectKind) = when (kind) {
            ProjectKind.MOD -> 6
            ProjectKind.RESOURCE_PACK -> 12
            ProjectKind.SHADER -> 6552
            ProjectKind.DATA_PACK -> 6945
            ProjectKind.WORLD -> 17
            ProjectKind.MODPACK -> 4471
        }

        private fun curseForgeLoader(loader: String) = when (loader.lowercase()) {
            "forge" -> 1
            "fabric" -> 4
            "quilt" -> 5
            "neoforge" -> 6
            else -> null
        }

        private fun params(vararg pairs: Pair<String, String?>): String = pairs
            .filter { it.second != null }
            .joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, StandardCharsets.UTF_8) }

        private suspend fun <T> runCatchingNet(block: suspend () -> T): Outcome<T> = try {
            Outcome.Ok(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpJson.HttpError) {
            Outcome.Failure(CoreError.Network(if (e.status == 403) tr("Invalid API key (403)", "API-Key ungültig (403)") else e.message ?: "HTTP ${e.status}"))
        } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
            Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
        }
    }
}
