package dev.visualpakku.core.resync

import com.github.michaelbull.result.get
import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.pakku.PakkuMapper
import dev.visualpakku.core.pakku.PakkuSession
import dev.visualpakku.core.sync.Hashing
import kotlinx.coroutines.CancellationException
import teksturepako.pakku.api.actions.sync.detectProjects
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.projects.Project
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.name

/** Something a resync found: a better source for a file or project of the pack. */
sealed interface ResyncFinding {
    /** Stable id; also the key of the staged change. */
    val key: String
    val name: String

    /** A local jar that a platform knows (matched by checksum): it can become a normal platform project. */
    data class LocalFileOnPlatform(
        override val key: String, override val name: String,
        val localId: String, val fileName: String, val platforms: Set<Platform>,
    ) : ResyncFinding

    /** A project that is also on another platform of the pack (matched by slug, names checked). */
    data class AlsoOnPlatform(
        override val key: String, override val name: String,
        val projectId: String, val platform: Platform, val foundName: String,
    ) : ResyncFinding
}

data class ResyncResult(val findings: List<ResyncFinding>, val notes: List<String>)

/**
 * "Where do these mods come from?" again: matches local files against the platforms by checksum
 * (Pakku's detection, like importing an instance) and looks for projects on the pack's other
 * platforms. Findings are kept in memory and applied to any copy of the pack (the changeset sandbox).
 */
class PackResync(private val hasCurseForgeKey: () -> Boolean) {
    private val found = ConcurrentHashMap<String, Project>()

    suspend fun analyze(pack: PackId): Outcome<ResyncResult> = try {
        val notes = mutableListOf<String>()
        val (lock, platforms) = PakkuSession.withPack(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@withPack null }
            lock to (lock.getPlatforms().get() ?: emptyList())
        } ?: return Outcome.Failure(CoreError.InvalidPack(pack.path, tr("pakku-lock.json can't be read.", "pakku-lock.json ist nicht lesbar.")))
        val usable = platforms.filter { it.serialName != "curseforge" || hasCurseForgeKey() }
        if (usable.size < platforms.size) notes += tr("CurseForge is skipped: it needs an API key (Settings).", "CurseForge wird übersprungen: Dafür braucht es einen API-Key (Einstellungen).")

        val findings = mutableListOf<ResyncFinding>()
        findings += localFiles(pack, lock, usable)
        findings += otherPlatforms(lock, usable)
        Outcome.Ok(ResyncResult(findings, notes))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Failure(CoreError.Network(e.message ?: e.toString()))
    }

    /** Local jars → copied into a scratch game dir, detected there by checksum. */
    private suspend fun localFiles(pack: PackId, lock: LockFile, platforms: List<teksturepako.pakku.api.platforms.Platform>): List<ResyncFinding> {
        val locals = LocalFiles.scan(pack.path).mapNotNull { e -> LocalFiles.pathOf(pack.path, e.id)?.let { e to it } }
        if (locals.isEmpty() || platforms.isEmpty()) return emptyList()
        val scratch = Files.createTempDirectory("visualpakku-resync")
        try {
            val bySha = HashMap<String, Pair<String, Path>>()
            for ((entry, file) in locals) {
                val folder = file.parent.name // mods, resourcepacks, shaderpacks, datapacks
                val target = scratch.resolve(folder).createDirectories().resolve(file.name)
                Files.copy(file, target)
                bySha[Hashing.sha1(target)] = entry.id to file
            }
            val scratchLock = LockFile().apply {
                setTarget(lock.getProjectProvider().get()?.serialName ?: "modrinth")
                setMcVersions(lock.getMcVersions())
                setLoaders(lock.getLoadersWithVersions().toMap())
            }
            val detected = PakkuSession.withPack(scratch) {
                detectProjects(onError = {}, lockFile = scratchLock, configFile = null, platforms = platforms, manualOverrides = emptySet())
            }
            return detected.mapNotNull { project ->
                val sha = project.files.firstNotNullOfOrNull { f -> f.hashes?.get("sha1")?.takeIf { it in bySha } } ?: return@mapNotNull null
                val (localId, file) = bySha.getValue(sha)
                // already in the pack as a platform project? then the local copy is just a duplicate, not a new source
                if (lock.getProject(project) != null) return@mapNotNull null
                val key = "resync:$localId"
                found[key] = project
                ResyncFinding.LocalFileOnPlatform(key, PakkuMapper.preferredName(project), localId, file.name,
                    project.slug.keys.mapNotNull(PakkuMapper::platformOf).toSet())
            }
        } finally {
            scratch.toFile().deleteRecursively()
        }
    }

    /** Projects missing one of the pack's platforms: look them up there by slug, keep only matching names. */
    private suspend fun otherPlatforms(lock: LockFile, platforms: List<teksturepako.pakku.api.platforms.Platform>): List<ResyncFinding> {
        if (platforms.size < 2 && lock.getAllProjects().none { !it.redistributable }) return emptyList()
        val targets = (platforms + listOfNotNull(teksturepako.pakku.api.platforms.Modrinth.takeIf { m -> lock.getAllProjects().any { !it.redistributable } && m !in platforms }))
        val out = mutableListOf<ResyncFinding>()
        for (project in lock.getAllProjects()) {
            for (platform in targets) {
                if (platform.serialName in project.slug) continue
                // blocked CurseForge projects are worth a Modrinth source even in single-platform packs
                if (platform !in platforms && project.redistributable) continue
                val slug = project.slug.values.firstOrNull() ?: continue
                val other = runCatching {
                    PakkuSession.withPack(Path.of(".")) {
                        platform.requestProjectWithFiles(lock.getMcVersions(), lock.getLoaders(), slug, projectType = project.type).get()
                    }
                }.getOrNull() ?: continue
                if (!sameProject(project, other) || other.files.isEmpty()) continue
                val key = "resync:${project.pakkuId}:${platform.serialName}"
                found[key] = other
                out += ResyncFinding.AlsoOnPlatform(key, PakkuMapper.preferredName(project), project.pakkuId ?: continue,
                    PakkuMapper.platformOf(platform.serialName) ?: continue, PakkuMapper.preferredName(other))
            }
        }
        return out
    }

    /** Same slug alone isn't enough (different mods can share one); the names have to match too. */
    private fun sameProject(a: Project, b: Project): Boolean {
        fun norm(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val an = a.name.values.map(::norm).toSet(); val bn = b.name.values.map(::norm).toSet()
        return an.any { x -> bn.any { y -> x == y || (x.length > 4 && y.length > 4 && (x.contains(y) || y.contains(x))) } }
    }

    /** Applies one finding to [pack] (normally the changeset sandbox). */
    suspend fun apply(pack: PackId, key: String): Outcome<String> = try {
        val project = found[key] ?: return Outcome.Failure(CoreError.Stale(tr("Run the resync again.", "Bitte den Resync erneut starten.")))
        PakkuSession.withPack(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
            if (key.endsWith(":modrinth") || key.endsWith(":curseforge")) {
                val pakkuId = key.removePrefix("resync:").substringBeforeLast(':')
                val existing = lock.getAllProjects().firstOrNull { it.pakkuId == pakkuId }
                    ?: return@withPack Outcome.Failure(CoreError.Stale(tr("The project is no longer in the pack.", "Das Projekt ist nicht mehr im Pack.")))
                val merged = (existing + project).getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
                lock.update(merged)
            } else {
                val localId = key.removePrefix("resync:")
                lock.add(project)
                lock.linkProjectToDependents(project)
                LocalFiles.pathOf(pack.path, localId)?.deleteIfExists()
            }
            lock.write()?.let { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
            Outcome.Ok(tr("linked", "verknüpft"))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }
}
