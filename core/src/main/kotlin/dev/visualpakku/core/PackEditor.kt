package dev.visualpakku.core

import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.NewPackRequest
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.RemovalPlan
import dev.visualpakku.core.model.Side
import java.nio.file.Path

/** Write access to packs. All operations are serialized per process (see PakkuSession). */
interface PackEditor {
    suspend fun createPack(request: NewPackRequest): Outcome<PackId>
    suspend fun updatePackInfo(pack: PackId, name: String, version: String, author: String): Outcome<Unit>

    suspend fun setSide(pack: PackId, projectId: String, side: Side): Outcome<Unit>

    /** Pinned projects keep their version: Pakku's update strategy "none" in pakku.json. */
    suspend fun setPinned(pack: PackId, projectId: String, pinned: Boolean): Outcome<Unit>
    /** The version of the pack's mod loader [loader] ("neoforge", "fabric", …). */
    suspend fun setLoaderVersion(pack: PackId, loader: String, version: String): Outcome<Unit>

    suspend fun planRemoval(pack: PackId, projectId: String): Outcome<RemovalPlan>
    suspend fun remove(pack: PackId, projectIds: Set<String>): Outcome<Unit>

    /** Queries the platforms. Non-fatal problems (e.g. one project not found) go to [onWarning]. */
    suspend fun checkUpdates(pack: PackId, onWarning: suspend (String) -> Unit = {}): Outcome<List<AvailableUpdate>>
    /** Applies updates found by the last [checkUpdates] for this pack. */
    suspend fun applyUpdates(pack: PackId, projectIds: Set<String>): Outcome<Int>

    /** Copies [file] into the pack as a manual override. [side] is ignored for client-only kinds. */
    suspend fun addLocalFile(pack: PackId, file: Path, kind: ProjectKind, side: Side): Outcome<Unit>

    /** How a project is written down in pakku.json and pakku-lock.json. */
    suspend fun projectInPakku(pack: PackId, projectId: String): Outcome<dev.visualpakku.core.model.ProjectInPakku> =
        Outcome.Failure(CoreError.Pakku("not supported"))

    /** The files [projectId] could use instead, for the pack's Minecraft version and loader, newest first. */
    suspend fun versionsOf(pack: PackId, projectId: String): Outcome<List<dev.visualpakku.core.model.ModVersion>> =
        Outcome.Failure(CoreError.Pakku("not supported"))

    /** Switches [projectId] to the file [fileIds] names (per platform) and pins it, so updates don't switch it back. */
    suspend fun setVersion(pack: PackId, projectId: String, fileIds: Map<String, String>): Outcome<Unit> =
        Outcome.Failure(CoreError.Pakku("not supported"))

    /** Writes a project's pakku.json settings (unset fields are removed). */
    suspend fun setProjectSettings(pack: PackId, projectId: String, settings: dev.visualpakku.core.model.ProjectSettings): Outcome<Unit> =
        Outcome.Failure(CoreError.Pakku("not supported"))

}
