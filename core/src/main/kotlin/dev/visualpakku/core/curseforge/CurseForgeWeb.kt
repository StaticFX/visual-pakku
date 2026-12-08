package dev.visualpakku.core.curseforge

import dev.visualpakku.core.net.HttpJson
import kotlinx.serialization.Serializable

/**
 * The few public curseforge.com website endpoints that still work without an API key (a project's
 * files; one file's details). Project info and search answer 403 without a key. The file list sorts
 * and filters by loader, but its Minecraft version filter wants CurseForge's numeric version ids,
 * which only the keyed API lists: callers filter versions themselves. No checksums either.
 * Undocumented, so used only as a stopgap until Visual Pakku has its own key.
 */
object CurseForgeWeb {
    private const val BASE = "https://www.curseforge.com/api/v1"
    /** The most files the site gives per page. */
    const val PAGE_SIZE = 50

    @Serializable data class FileInfo(
        val id: Long, val fileName: String, val displayName: String = "", val fileLength: Long = 0,
        /** Minecraft versions, loaders ("NeoForge") and sides ("Client") in one list. */
        val gameVersions: List<String> = emptyList(),
        /** 1 release, 2 beta, 3 alpha. */
        val releaseType: Int = 1,
        val dateCreated: String? = null,
    ) {
        val releaseTypeName: String get() = when (releaseType) { 2 -> "beta"; 3 -> "alpha"; else -> "release" }
    }
    @Serializable private data class One(val data: FileInfo)
    @Serializable private data class Page(val data: List<FileInfo> = emptyList())

    suspend fun file(projectId: Long, fileId: Long): FileInfo =
        HttpJson.getJson<One>("$BASE/mods/$projectId/files/$fileId").data

    /**
     * One page of [projectId]'s files, newest first ([page] counts from 0); only files for [loader]
     * ("neoforge", "fabric", …) when it's given and CurseForge knows it.
     */
    suspend fun files(projectId: Long, page: Int, loader: String? = null): List<FileInfo> =
        HttpJson.getJson<Page>("$BASE/mods/$projectId/files?pageSize=$PAGE_SIZE&pageIndex=$page&sort=dateCreated&sortDescending=true" +
            (loader?.let { LOADER_IDS[it.lowercase()] }?.let { "&gameFlavorId=$it" } ?: "")).data

    /** CurseForge's ids of the loaders ("game flavors"), as the file list's filter takes them. */
    private val LOADER_IDS = mapOf("forge" to 1, "fabric" to 4, "quilt" to 5, "neoforge" to 6)

    /** A project's page on curseforge.com: it is addressed by slug (an id-only address doesn't open). */
    fun projectPage(slug: String, kind: dev.visualpakku.core.model.ProjectKind) =
        "https://www.curseforge.com/minecraft/${CurseForgeBrowse.classSlug(kind)}/$slug"

    @Serializable private data class Widget(val title: String = "", val urls: Map<String, String> = emptyMap())

    /** A project's page on curseforge.com, its slug (the page's last part) and its title. */
    data class ProjectInfo(val page: String, val slug: String, val title: String)

    /**
     * A project known only by its id (a CurseForge modpack's manifest): cfwidget knows its page and
     * title. Null when it can't be found.
     */
    suspend fun project(projectId: Long): ProjectInfo? = try {
        val w = HttpJson.getJson<Widget>("https://api.cfwidget.com/$projectId")
        w.urls["curseforge"]?.takeIf { it.startsWith("https://www.curseforge.com/") }?.let { page ->
            ProjectInfo(page, page.trimEnd('/').substringAfterLast('/'), w.title)
        }
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

    /** The page of a project known only by its id; see [project]. */
    suspend fun projectPage(projectId: Long): String? = project(projectId)?.page
}
