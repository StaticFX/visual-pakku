package dev.visualpakku.core.sync

import kotlinx.serialization.Serializable
import java.nio.file.Path

enum class SyncCategory { MOD, RESOURCE, CONFIG }

/** Where a desired file comes from. */
sealed interface FileSource {
    data class Remote(val url: String, val sha1: String?, val sha512: String?, val size: Long) : FileSource
    data class Local(val path: Path) : FileSource
    /** Must be downloaded by hand (CurseForge blocks third-party downloads); [blocked] says where. */
    data class Manual(val projectName: String, val blocked: dev.visualpakku.core.curseforge.BlockedFile? = null) : FileSource
}

/** A file the instance should contain according to the pack. Paths use '/' and are relative to the game dir. */
data class DesiredFile(
    val relPath: String,
    /** Groups files of the same project, so a new file name for the same project counts as an update. */
    val group: String,
    val label: String,
    val category: SyncCategory,
    val sha1: String?,
    val source: FileSource,
    val origin: dev.visualpakku.core.model.Origin = dev.visualpakku.core.model.Origin.LOCAL_FILE,
)

/** Files Visual Pakku put into an instance, persisted in `<gameDir>/.visualpakku/sync.json`. */
@Serializable
data class SyncManifest(
    val packId: String? = null,
    val files: Map<String, ManagedFile> = emptyMap(),
) {
    @Serializable
    data class ManagedFile(val group: String, val sha1: String)
}

enum class ChangeKind { NEW, UPDATED, REMOVED, CONFLICT, MANUAL, UNCHANGED }

data class SyncChange(
    val kind: ChangeKind,
    val relPath: String,
    val label: String,
    val category: SyncCategory,
    /** For UPDATED: the file being replaced (may differ from [relPath] when the file name changed). */
    val oldRelPath: String? = null,
    val desired: DesiredFile? = null,
)

data class SyncPlan(
    val token: String,
    val instanceName: String,
    val changes: List<SyncChange>,
    /** Jars/zips in the instance Visual Pakku doesn't manage; never touched. */
    val unmanaged: List<String>,
    val warnings: List<String>,
    /** Set when syncing must not happen right now (Minecraft is running from this instance). */
    val blockedReason: String? = null,
    /** This launcher manages its own files and must be closed while syncing (shown live, as it can change). */
    val closeFirst: dev.visualpakku.core.instances.LauncherKind? = null,
    /** The instance's loader version differs from the pack's. */
    val loader: LoaderSync? = null,
) {
    fun count(kind: ChangeKind) = changes.count { it.kind == kind }
    /** What an update would do: file changes (not conflicts) plus the loader version. */
    val pendingCount: Int get() = actionable.count { it.kind != ChangeKind.CONFLICT } + (if (loader != null) 1 else 0)
    val actionable: List<SyncChange> get() = changes.filter { it.kind in setOf(ChangeKind.NEW, ChangeKind.UPDATED, ChangeKind.REMOVED, ChangeKind.CONFLICT) }
}

/**
 * The pack wants [loader] [to], the instance has [from]. [canSet]: we set it in the launcher's files;
 * otherwise the user changes it in the launcher. [downgrade]: the instance has the newer one.
 */
data class LoaderSync(val loader: String, val from: String?, val to: String, val canSet: Boolean, val downgrade: Boolean) {
    val displayName: String get() = dev.visualpakku.core.model.Loader(loader, to).displayName
}

data class SyncResult(
    val written: Int, val removed: Int, val skipped: Int, val backupDir: Path?, val errors: List<String>,
    /** The user's keybinds put into the instance afterwards (null: none to put in). */
    val keybinds: dev.visualpakku.core.keybinds.KeybindSync.Report? = null,
)
