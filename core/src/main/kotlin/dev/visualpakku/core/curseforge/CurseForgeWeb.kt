package dev.visualpakku.core.curseforge

import dev.visualpakku.core.net.HttpJson
import kotlinx.serialization.Serializable

/**
 * The few public curseforge.com website endpoints that still work without an API key (file details
 * for a known project/file id). Project info and search answer 403 without a key.
 * Undocumented, so used only as a stopgap until Visual Pakku has its own key.
 */
object CurseForgeWeb {
    private const val BASE = "https://www.curseforge.com/api/v1"

    @Serializable data class FileInfo(val id: Long, val fileName: String, val displayName: String = "", val fileLength: Long = 0)
    @Serializable private data class One(val data: FileInfo)

    suspend fun file(projectId: Long, fileId: Long): FileInfo =
        HttpJson.getJson<One>("$BASE/mods/$projectId/files/$fileId").data

    /** curseforge.com resolves this to the project page; the manifest only knows the id, not the slug. */
    fun projectPage(projectId: Long) = "https://www.curseforge.com/projects/$projectId"
}
