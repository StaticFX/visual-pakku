package dev.visualpakku.core.library

import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * The last mod update check per pack, kept in the app's data folder (not in the pack), so the
 * results survive switching packs and restarting the app.
 */
class ModUpdateCache(private val dir: Path) {
    /** What a check found and when. */
    data class Entry(val checkedAt: Long, val updates: List<AvailableUpdate>)

    @Serializable
    private data class Stored(
        @SerialName("checked_at") val checkedAt: Long,
        val updates: List<StoredUpdate>,
    )

    @Serializable
    private data class StoredUpdate(
        @SerialName("project_id") val projectId: String,
        val name: String,
        @SerialName("current_file") val currentFile: String? = null,
        @SerialName("new_file") val newFile: String? = null,
        @SerialName("release_type") val releaseType: String? = null,
        val published: String? = null,
        @SerialName("new_file_ids") val newFileIds: Map<String, String> = emptyMap(),
        @SerialName("new_file_url") val newFileUrl: String? = null,
        @SerialName("new_file_sha1") val newFileSha1: String? = null,
    )

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    private fun file(pack: PackId): Path {
        val hash = MessageDigest.getInstance("SHA-1").digest(pack.value.toByteArray()).joinToString("") { "%02x".format(it) }
        return dir.resolve("$hash.json")
    }

    fun read(pack: PackId): Entry? = runCatching {
        val f = file(pack)
        if (!f.exists()) return null
        val s = json.decodeFromString<Stored>(f.readText())
        Entry(s.checkedAt, s.updates.map { u ->
            AvailableUpdate(u.projectId, u.name, u.currentFile, u.newFile, u.releaseType, u.published,
                u.newFileIds.mapNotNull { (k, v) -> runCatching { Platform.valueOf(k) }.getOrNull()?.let { it to v } }.toMap(),
                u.newFileUrl, u.newFileSha1)
        })
    }.getOrNull()

    fun write(pack: PackId, entry: Entry) {
        runCatching {
            dir.createDirectories()
            file(pack).writeText(json.encodeToString(Stored.serializer(), Stored(entry.checkedAt, entry.updates.map { u ->
                StoredUpdate(u.projectId, u.name, u.currentFile, u.newFile, u.releaseType, u.published, u.newFileIds.mapKeys { it.key.name }, u.newFileUrl, u.newFileSha1)
            })))
        }
    }

    companion object {
        /**
         * The updates that still apply to [details]: the project is still there with the same file
         * it had at the check (an update that was applied or a changed file drops out).
         */
        fun stillValid(updates: List<AvailableUpdate>, details: PackDetails): List<AvailableUpdate> = updates.filter { u ->
            val p = details.projectById(u.projectId) ?: return@filter false
            u.currentFile == null || p.fileName == u.currentFile
        }
    }
}
