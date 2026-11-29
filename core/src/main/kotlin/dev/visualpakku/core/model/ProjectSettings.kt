package dev.visualpakku.core.model

/**
 * A project's settings in pakku.json, as the form in the detail panel shows them. null fields
 * mean "not set" (Pakku's default applies).
 */
data class ProjectSettings(
    val side: Side? = null,
    /** Update strategy "none": updates skip it. */
    val pinned: Boolean = false,
    /** Included in exports (.mrpack, CurseForge zip, server pack); null = Pakku's default (yes). */
    val export: Boolean? = null,
    /** CurseForge lets third parties download the file; null = as the platform says. */
    val redistributable: Boolean? = null,
    /** Folder inside the target directory, e.g. "optional". */
    val subpath: String? = null,
    /** Other names Pakku should recognize this project by. */
    val aliases: Set<String> = emptySet(),
)

/** One project as it is written down in the pack's Pakku files. */
data class ProjectInPakku(
    val settings: ProjectSettings,
    /** The key of its entry in pakku.json "projects" (null: no entry yet). */
    val configKey: String?,
    /** Its pakku.json entry as JSON (null: no entry). */
    val configJson: String?,
    /** Its pakku-lock.json entry as JSON (read only: Pakku writes it). */
    val lockJson: String,
)
