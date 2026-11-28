package dev.modmanager.core.model

import java.nio.file.Path

/** Where a project's files may be installed. `null` on [ProjectEntry.side] means "not declared by the platform". */
enum class Side { CLIENT, SERVER, BOTH }

enum class Platform(val displayName: String) {
    MODRINTH("Modrinth"),
    CURSEFORGE("CurseForge"),
    GITHUB("GitHub"),
}

enum class ProjectKind {
    MOD,
    RESOURCE_PACK,
    DATA_PACK,
    SHADER,
    WORLD,
}

/** Stable identifier of a pack: its normalized absolute directory. */
@JvmInline
value class PackId(val value: String) {
    val path: Path get() = Path.of(value)

    companion object {
        fun of(dir: Path): PackId = PackId(dir.toAbsolutePath().normalize().toString())
    }
}

data class Loader(val name: String, val version: String) {
    /** "fabric" -> "Fabric", "neoforge" -> "NeoForge" */
    val displayName: String
        get() = when (name.lowercase()) {
            "neoforge" -> "NeoForge"
            "quilt" -> "Quilt"
            "forge" -> "Forge"
            "fabric" -> "Fabric"
            else -> name.replaceFirstChar { it.uppercase() }
        }
}

data class PackSummary(
    val id: PackId,
    val name: String,
    val version: String,
    val mcVersions: List<String>,
    val loaders: List<Loader>,
    /** Platforms the pack targets (from the lockfile's `target`). */
    val targets: Set<Platform>,
)

data class ProjectEntry(
    /** Pakku's internal id; stable across updates. */
    val id: String,
    val name: String,
    val slugs: Map<Platform, String>,
    val kind: ProjectKind,
    val side: Side?,
    val platforms: Set<Platform>,
    val fileName: String?,
    val releaseType: String?,
    /**
     * CurseForge forbids third-party downloads for this project. It has to be downloaded manually
     * unless it is also available on another platform.
     */
    val blockedOnCurseForge: Boolean,
    /** Ids of projects this one depends on. */
    val dependencyIds: Set<String>,
    /** Ids of projects that depend on this one. */
    val dependentIds: Set<String>,
) {
    /** Blocked on CurseForge and there is no alternative source. */
    val requiresManualDownload: Boolean
        get() = blockedOnCurseForge && platforms.none { it != Platform.CURSEFORGE }
}

data class PackDetails(
    val summary: PackSummary,
    val projects: List<ProjectEntry>,
) {
    fun projectById(id: String): ProjectEntry? = projects.firstOrNull { it.id == id }
}
