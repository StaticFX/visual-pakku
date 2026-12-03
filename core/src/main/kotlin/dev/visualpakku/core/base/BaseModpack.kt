package dev.visualpakku.core.base

import dev.visualpakku.core.CoreLog
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption
import dev.visualpakku.core.local.SafePaths
import kotlin.io.path.readText

/**
 * The public modpack a pack is based on, and a snapshot of what that version contained. Stored in
 * the pack folder ([BaseStore.FILE_NAME]) so it travels with the pack (git included). The snapshot is
 * the "old" side of a three-way merge when the modpack gets a new version: what the modpack changed
 * comes in, what the user changed stays.
 */
@Serializable
data class BaseModpack(
    /** "modrinth" or "curseforge". */
    val platform: String,
    val projectId: String,
    val slug: String? = null,
    val name: String,
    val iconUrl: String? = null,
    val versionId: String,
    val versionNumber: String,
    val mcVersions: List<String> = emptyList(),
    /** Loader name → version, as the modpack version declares it. */
    val loaders: Map<String, String> = emptyMap(),
    val projects: List<BaseProject> = emptyList(),
    /** Files the modpack ships (configs, local jars, …): pack-relative path → sha1. */
    val files: Map<String, String> = emptyMap(),
    /**
     * The user confirmed they want to change the pack (and that the modpack's future updates may then
     * need their decisions). Until then a based pack is locked to its modpack.
     */
    val customized: Boolean = false,
) {
    val platformEnum: Platform get() = if (platform == "curseforge") Platform.CURSEFORGE else Platform.MODRINTH
}

/** One project of the modpack version: its platform ids and the exact file (per platform). */
@Serializable
data class BaseProject(
    val name: String,
    /** "modrinth"/"curseforge" → project id. */
    val ids: Map<String, String>,
    /** "modrinth"/"curseforge" → file id (Modrinth version id, CurseForge file id). */
    val fileIds: Map<String, String> = emptyMap(),
    val fileName: String? = null,
) {
    /** Stable across versions: the Modrinth project id, else the CurseForge one. */
    val key: String get() = ids["modrinth"]?.let { "modrinth:$it" } ?: ids["curseforge"]?.let { "curseforge:$it" } ?: "name:$name"

    /** The same project as [entry] (any shared platform id). */
    fun matches(entry: ProjectEntry): Boolean = ids.any { (p, id) -> platformOf(p)?.let { entry.platformIds[it] == id } == true }

    /** [entry] has this exact file (on any platform both know). */
    fun sameFileAs(entry: ProjectEntry): Boolean = fileIds.any { (p, id) -> platformOf(p)?.let { entry.fileIds[it] == id } == true }

    fun sameFileAs(other: BaseProject): Boolean = fileIds.any { (p, id) -> other.fileIds[p] == id }

    companion object {
        fun platformOf(p: String): Platform? = when (p) { "modrinth" -> Platform.MODRINTH; "curseforge" -> Platform.CURSEFORGE; else -> null }
    }
}

/** How the pack differs from the modpack version it's based on (names, for display). */
data class BaseDrift(
    /** Mods and files the user added. */
    val added: List<String> = emptyList(),
    /** The modpack's mods (and jars) that aren't in the pack anymore. */
    val removed: List<String> = emptyList(),
    /** The modpack's mods in another version. */
    val changed: List<String> = emptyList(),
    /** The modpack's other files (configs, scripts, …) edited or deleted. */
    val files: List<String> = emptyList(),
    /** Loader or Minecraft version set differently. */
    val settings: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty() && changed.isEmpty() && files.isEmpty() && settings.isEmpty()
    val count: Int get() = added.size + removed.size + changed.size + files.size + settings.size

    companion object {
        fun of(base: BaseModpack, pack: dev.visualpakku.core.model.PackDetails, fileHash: (String) -> String?): BaseDrift {
            val entries = pack.projects
            val platform = entries.filter { !it.isLocal }
            val added = platform.filter { e -> base.projects.none { it.matches(e) } }.map { it.name } +
                entries.filter { it.isLocal && it.localFile?.relativePath !in base.files }.map { it.name }
            val removed = mutableListOf<String>()
            val changed = mutableListOf<String>()
            for (p in base.projects) {
                val e = platform.firstOrNull { p.matches(it) }
                if (e == null) removed += p.name else if (!p.sameFileAs(e)) changed += e.name
            }
            val files = mutableListOf<String>()
            for ((path, hash) in base.files) {
                val now = fileHash(path)
                val jar = path.startsWith(".pakku/")
                when {
                    now == hash -> Unit
                    jar && now == null -> removed += path.substringAfterLast('/')
                    jar -> changed += path.substringAfterLast('/')
                    else -> files += path
                }
            }
            val settings = buildList {
                val packLoaders = pack.summary.loaders.associate { it.name.lowercase() to it.version }
                for ((loader, v) in base.loaders) packLoaders[loader]?.takeIf { it != v }?.let { add(dev.visualpakku.core.model.Loader(loader, it).displayName + " " + it) }
                if (base.mcVersions.isNotEmpty() && pack.summary.mcVersions != base.mcVersions) add("Minecraft " + pack.summary.mcVersions.joinToString())
            }
            return BaseDrift(added, removed, changed, files, settings)
        }
    }
}

object BaseStore {
    const val FILE_NAME = "visualpakku-base.json"
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = false }

    /**
     * The pack's base record. It travels with the pack, so whoever shared the pack wrote it: file
     * paths that don't stay inside the pack (absolute, `..`, the git folder) are dropped.
     */
    fun read(packDir: Path): BaseModpack? {
        val f = packDir.resolve(FILE_NAME)
        if (!Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS)) return null
        val base = runCatching { json.decodeFromString<BaseModpack>(f.readText()) }.onFailure { CoreLog.caught(it) }.getOrNull() ?: return null
        return base.copy(files = base.files.filterKeys { SafePaths.isPlainRelative(it) && !SafePaths.touchesGit(it) && it != FILE_NAME })
    }

    /** Written next to the pack's files through a fresh temp file, so a link at either name is replaced, not followed. */
    fun write(packDir: Path, base: BaseModpack) {
        SafePaths.writeAtomically(packDir.resolve(FILE_NAME), json.encodeToString(BaseModpack.serializer(), base))
    }

    fun remove(packDir: Path) { Files.deleteIfExists(packDir.resolve(FILE_NAME)) }

    /** [BaseDrift.of] against the files in the pack folder. */
    fun drift(base: BaseModpack, pack: dev.visualpakku.core.model.PackDetails): BaseDrift =
        BaseDrift.of(base, pack) { rel -> SafePaths.inside(pack.summary.id.path, rel)?.takeIf { Files.isRegularFile(it) }?.let(dev.visualpakku.core.sync.Hashing::sha1) }

    /** Pack entries that came from the base (and are still the same project), by entry id. */
    fun entriesFromBase(base: BaseModpack, entries: List<ProjectEntry>): Set<String> = entries.filter { e ->
        if (e.isLocal) e.localFile?.relativePath in base.files else base.projects.any { it.matches(e) }
    }.map { it.id }.toSet()
}
