package dev.visualpakku.core.importing

import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.PlannedProject
import java.nio.file.Path

/** Result of analyzing an import source. Nothing is written until [ImportRequest] is applied. */
data class ImportPreview(
    val token: String,
    val sourceLabel: String,
    val suggestedName: String,
    val version: String,
    val mcVersion: String?,
    val loader: Loader?,
    val target: PackTarget,
    /** Projects found on a platform; they become normal Pakku projects. */
    val recognized: List<PlannedProject>,
    /** Files no platform knows; they are copied into the pack as local files. */
    val localFiles: List<String>,
    /** Folders (configs, scripts, …) that can be taken over, with a suggested default selection. */
    val folders: List<ImportFolder>,
    /** Number of override files inside an imported .mrpack/.zip. */
    val overrideFiles: Int,
    val warnings: List<String>,
    /** CurseForge modpack without a key: files only CurseForge has. The user decides how they get into the pack. */
    val curseForgeOnly: List<dev.visualpakku.core.curseforge.BlockedFile> = emptyList(),
)

data class ImportFolder(val name: String, val fileCount: Int, val selectedByDefault: Boolean)

data class ImportRequest(
    val token: String,
    val parentDir: Path,
    val folderName: String,
    val name: String,
    val includeFolders: Set<String>,
    /** Files only on CurseForge: take the automatic download (true) or only what the user downloaded in the browser. */
    val curseForgeAutomatic: Boolean = false,
    /** Imported from this public modpack: the pack is based on it and can take its updates. */
    val base: BaseSource? = null,
)

/** The public modpack (and version) a pack is created from. */
data class BaseSource(
    val platform: dev.visualpakku.core.model.Platform,
    val projectId: String,
    val slug: String?,
    val name: String,
    val iconUrl: String?,
    val versionId: String,
    val versionNumber: String,
)
