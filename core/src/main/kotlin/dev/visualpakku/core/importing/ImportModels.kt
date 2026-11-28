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
)

data class ImportFolder(val name: String, val fileCount: Int, val selectedByDefault: Boolean)

data class ImportRequest(
    val token: String,
    val parentDir: Path,
    val folderName: String,
    val name: String,
    val includeFolders: Set<String>,
)
