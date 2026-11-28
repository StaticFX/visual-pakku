package dev.modmanager.core

import dev.modmanager.core.model.AvailableUpdate
import dev.modmanager.core.model.NewPackRequest
import dev.modmanager.core.model.PackId
import dev.modmanager.core.model.ProjectKind
import dev.modmanager.core.model.RemovalPlan
import dev.modmanager.core.model.Side
import java.nio.file.Path

/** Write access to packs. All operations are serialized per process (see PakkuSession). */
interface PackEditor {
    suspend fun createPack(request: NewPackRequest): Outcome<PackId>
    suspend fun updatePackInfo(pack: PackId, name: String, version: String, author: String): Outcome<Unit>

    suspend fun setSide(pack: PackId, projectId: String, side: Side): Outcome<Unit>

    suspend fun planRemoval(pack: PackId, projectId: String): Outcome<RemovalPlan>
    suspend fun remove(pack: PackId, projectIds: Set<String>): Outcome<Unit>

    /** Queries the platforms. Non-fatal problems (e.g. one project not found) go to [onWarning]. */
    suspend fun checkUpdates(pack: PackId, onWarning: suspend (String) -> Unit = {}): Outcome<List<AvailableUpdate>>
    /** Applies updates found by the last [checkUpdates] for this pack. */
    suspend fun applyUpdates(pack: PackId, projectIds: Set<String>): Outcome<Int>

    /** Copies [file] into the pack as a manual override. [side] is ignored for client-only kinds. */
    suspend fun addLocalFile(pack: PackId, file: Path, kind: ProjectKind, side: Side): Outcome<Unit>
}
