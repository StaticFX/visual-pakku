package dev.visualpakku.core.model

import java.nio.file.Path

/** Where a project's files may be installed. `null` on [ProjectEntry.side] means "not declared by the platform". */
enum class Side { CLIENT, SERVER, BOTH }

enum class Platform(val displayName: String) {
    MODRINTH("Modrinth"),
    CURSEFORGE("CurseForge"),
    GITHUB("GitHub"),
}

/** Which platform(s) a pack resolves its projects from (Pakku's lockfile `target`). */
enum class PackTarget(val serialName: String, val displayName: String) {
    MODRINTH("modrinth", "Modrinth"),
    CURSEFORGE("curseforge", "CurseForge"),
    MULTIPLATFORM("multiplatform", "Modrinth + CurseForge"),
    ;

    val needsCurseForgeKey: Boolean get() = this != MODRINTH
}

enum class ProjectKind {
    MOD,
    RESOURCE_PACK,
    DATA_PACK,
    SHADER,
    WORLD,
    /** Only used for searching: whole modpacks (import wizard). Never part of a pack. */
    MODPACK,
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
    val target: PackTarget? = null,
    val author: String = "",
    val projectCount: Int = 0,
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
    /** Set for files the user added manually (stored under `.pakku/<overrides>/`), null for platform projects. */
    val localFile: LocalFile? = null,
    /** Platform project ids (Modrinth project id, CurseForge mod id). */
    val platformIds: Map<Platform, String> = emptyMap(),
    /** Ids of the currently locked file per platform (Modrinth version id, CurseForge file id). */
    val fileIds: Map<Platform, String> = emptyMap(),
    /** Update strategy "none": updates skip this project. */
    val pinned: Boolean = false,
    /** Loaders and Minecraft versions the locked file declares (empty if unknown). */
    val fileLoaders: List<String> = emptyList(),
    val fileMcVersions: List<String> = emptyList(),
    val fileSha1: String? = null,
) {
    val isLocal: Boolean get() = localFile != null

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

/** A manually added file inside the pack, relative to the pack directory. */
data class LocalFile(
    val relativePath: String,
    val sizeBytes: Long,
    /** Mod ids declared inside the jar (fabric.mod.json, mods.toml, …). */
    val modIds: Set<String> = emptySet(),
)

data class NewPackRequest(
    val parentDir: Path,
    val folderName: String,
    val name: String,
    val version: String,
    val author: String,
    val mcVersion: String,
    val loader: Loader,
    val target: PackTarget,
) {
    val directory: Path get() = parentDir.resolve(folderName)
}

data class AvailableUpdate(
    val projectId: String,
    val name: String,
    val currentFile: String?,
    val newFile: String?,
    /** "release", "beta" or "alpha" of the new file. */
    val releaseType: String? = null,
    /** ISO-8601 publish date of the new file. */
    val published: String? = null,
    /** Platform file ids of the new version (Modrinth version id, CurseForge file id). */
    val newFileIds: Map<Platform, String> = emptyMap(),
    /** Download link and checksum of the new file (to read what the new jar needs). */
    val newFileUrl: String? = null,
    val newFileSha1: String? = null,
) {
    val isStable: Boolean get() = releaseType == null || releaseType == "release"
}

/** Human-facing info about one Modrinth version. */
data class VersionInfo(val versionNumber: String, val changelog: String?, val published: String?)

/** What happens when [target] is removed. Computed before anything is written. */
data class RemovalPlan(
    val target: ProjectEntry,
    /** Projects that still need [target]; removing it may break them. */
    val requiredBy: List<ProjectEntry>,
    /** Dependencies of [target] nothing else needs any more, down the chain; suggested for removal. */
    val orphanedDependencies: List<ProjectEntry>,
    /** Per orphaned dependency (by id): the names of the removed mods that needed it. */
    val neededFor: Map<String, List<String>> = emptyMap(),
    /** Dependencies that stay because other mods still need them, with those mods. */
    val keptDependencies: List<Pair<ProjectEntry, List<ProjectEntry>>> = emptyList(),
)

/** One file of a project a pack can use instead of its current one (same Minecraft version and loader). */
data class ModVersion(
    /** The file's id per platform ("modrinth" to "lrsX3TMS"); the same file on each platform it's on. */
    val fileIds: Map<String, String>,
    val fileName: String,
    /** "release", "beta" or "alpha". */
    val releaseType: String,
    /** ISO date, or null. */
    val published: String?,
    val url: String?,
    val sha1: String?,
    val isCurrent: Boolean,
)

// -- SEARCH & ADD --

data class SearchQuery(
    val text: String,
    val kind: ProjectKind,
    /** Restrict to this Minecraft version (usually the pack's). */
    val mcVersion: String?,
    /** Restrict to this loader (mods only). */
    val loader: String?,
    val category: String? = null,
    val offset: Int = 0,
    val limit: Int = 20,
)

data class Category(val id: String, val kind: ProjectKind)

@kotlinx.serialization.Serializable
data class SearchHit(
    /** Stable key for lists: Modrinth id, or "cf:<id>" for CurseForge-only hits. */
    val key: String,
    val name: String,
    val summary: String,
    val author: String,
    val iconUrl: String?,
    val downloads: Long,
    /** Per platform: the slug used to add the project. */
    val slugs: Map<Platform, String>,
    val side: Side?,
    val categories: List<String>,
)

data class SearchPage(
    val hits: List<SearchHit>,
    val totalHits: Int,
    /** E.g. "CurseForge nicht erreichbar"; the page still contains the other platform's results. */
    val warnings: List<String> = emptyList(),
)

data class PlannedProject(
    val name: String,
    val fileName: String?,
    val side: Side?,
    val platforms: Set<Platform>,
    /** File name of the version this replaces, if the project is already in the pack. */
    val replacesFile: String? = null,
    /** Pakku advises against it, e.g. versions differ across platforms. */
    val notRecommended: Boolean = false,
    /** Platform project ids (for icons). */
    val platformIds: Map<Platform, String> = emptyMap(),
)

/** Preview of an addition including dependencies. Nothing is written until it's applied. */
data class AdditionPlan(
    val token: String,
    val root: PlannedProject,
    val dependencies: List<PlannedProject>,
    /** Names of required dependencies that are already in the pack. */
    val alreadyPresent: List<String>,
    val warnings: List<String>,
    /** The exact same version is already in the pack; applying would change nothing. */
    val rootAlreadyInstalled: Boolean,
    /** The project is already in the pack; applying links it to this platform as well (same file). */
    val linksTo: Platform? = null,
) {
    val newProjectCount: Int get() = (if (rootAlreadyInstalled) 0 else 1) + dependencies.size
    /** Applying changes the pack: new projects, or a new source for one it has. */
    val changesPack: Boolean get() = newProjectCount > 0 || linksTo != null
}

data class ProjectMeta(val iconUrl: String?, val versionNumber: String?)

// -- DEPENDENCIES --

enum class DependencyType { REQUIRED, OPTIONAL, INCOMPATIBLE, EMBEDDED }

/** One dependency of a project, resolved against the pack. */
data class DependencyEdge(
    val type: DependencyType,
    val name: String,
    /** Modrinth project id or CurseForge mod id of the dependency. */
    val platformId: String,
    val platform: Platform,
    val slug: String?,
    val iconUrl: String?,
    /** Id of the pack entry that satisfies it, null if it is not in the pack. */
    val installedEntryId: String?,
)

/** Dependencies of every project in a pack, keyed by entry id. */
data class DependencyGraph(val edges: Map<String, List<DependencyEdge>>) {
    fun of(entryId: String): List<DependencyEdge> = edges[entryId].orEmpty()

    /** Entries that declare [entryId] as a dependency, with the type. */
    fun dependentsOf(entryId: String): List<Pair<String, DependencyType>> =
        edges.flatMap { (from, list) -> list.filter { it.installedEntryId == entryId }.map { from to it.type } }

    /** Required dependencies that are not in the pack. */
    val missingRequired: List<Pair<String, DependencyEdge>>
        get() = edges.flatMap { (from, list) -> list.filter { it.type == DependencyType.REQUIRED && it.installedEntryId == null }.map { from to it } }

    /** Incompatible projects that ARE in the pack. */
    val conflicts: List<Pair<String, DependencyEdge>>
        get() = edges.flatMap { (from, list) -> list.filter { it.type == DependencyType.INCOMPATIBLE && it.installedEntryId != null }.map { from to it } }
}

/** Where a file in a pack comes from; shown wherever mods are listed. */
enum class Origin {
    MODRINTH,
    CURSEFORGE,
    /** A file from a GitHub release. */
    GITHUB,
    /** CurseForge file whose author blocks other apps: downloaded by hand in the browser. */
    BROWSER_DOWNLOAD,
    /** A file added to the pack by hand (no platform). */
    LOCAL_FILE,
    /** Config and other files the pack ships from its own folders. */
    PACK_CONFIG;

    companion object {
        fun of(platform: Platform) = when (platform) {
            Platform.MODRINTH -> MODRINTH
            Platform.CURSEFORGE -> CURSEFORGE
            Platform.GITHUB -> GITHUB
        }

        /** Origins of a pack entry: local file, or its platforms (blocked CurseForge files count as browser downloads). */
        fun of(entry: ProjectEntry): List<Origin> =
            if (entry.localFile != null) listOf(LOCAL_FILE)
            else entry.platforms.sortedBy { it.ordinal }.map { p ->
                if (p == Platform.CURSEFORGE && entry.blockedOnCurseForge) BROWSER_DOWNLOAD else of(p)
            }
    }
}
