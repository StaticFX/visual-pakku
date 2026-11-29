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

    /** Writes a project's pakku.json settings (unset fields are removed). */
    suspend fun setProjectSettings(pack: PackId, projectId: String, settings: dev.visualpakku.core.model.ProjectSettings): Outcome<Unit> =
        Outcome.Failure(CoreError.Pakku("not supported"))

    /** Why [json] isn't a valid pakku.json project entry, or null when it is. */
    fun checkProjectConfigJson(json: String): String? = null

    /** Replaces a project's pakku.json entry with [json] (checked first); blank removes the entry. */
    suspend fun setProjectConfigJson(pack: PackId, projectId: String, json: String): Outcome<Unit> =
        Outcome.Failure(CoreError.Pakku("not supported"))
}
