package dev.visualpakku.core.base

import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.i18n.trn
import dev.visualpakku.core.importing.ModpackBrowser
import dev.visualpakku.core.importing.ModpackVersion
import dev.visualpakku.core.local.SafePaths
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.pakku.PakkuSession
import dev.visualpakku.core.sync.Hashing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import teksturepako.pakku.api.data.ConfigFile
import teksturepako.pakku.api.data.LockFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isRegularFile

/** A prepared modpack update: the downloaded version and the merge against the pack. */
data class BaseUpdate(val version: ModpackVersion, val archive: Path, val plan: BasePlan, val warnings: List<String>)

/**
 * Keeps a pack up to date with the modpack it's based on: finds newer versions, prepares the
 * three-way merge ([BaseMerge]) and, in the review's copy of the pack, applies the items the user
 * chose. The new version then becomes the base, also for the items the user declined (so they
 * aren't offered again).
 */
class BaseUpdater(
    private val browser: ModpackBrowser,
    private val repository: PackRepository,
    /** Downloaded modpack versions, kept until the update is applied. */
    private val cacheDir: Path,
    private val hasCurseForgeKey: () -> Boolean,
) {
    fun read(pack: PackId): BaseModpack? = BaseStore.read(pack.path)

    /** Versions newer than the base, newest first. Stable releases only, unless the base itself isn't one. */
    suspend fun newerVersions(base: BaseModpack): Outcome<List<ModpackVersion>> =
        when (val r = browser.versions(base.platformEnum, base.projectId)) {
            is Outcome.Failure -> r
            is Outcome.Ok -> {
                val all = r.value
                val index = all.indexOfFirst { it.id == base.versionId }
                val newer = if (index < 0) all.take(1).filter { it.versionNumber != base.versionNumber } else all.take(index)
                val currentType = all.getOrNull(index)?.releaseType ?: "release"
                Outcome.Ok(newer.filter { currentType != "release" || it.releaseType == "release" })
            }
        }

    /** Downloads [version] and works out what it changes for the pack. */
    suspend fun prepare(pack: PackId, version: ModpackVersion, onProgress: suspend (Long, Long) -> Unit = { _, _ -> }): Outcome<BaseUpdate> {
        val base = read(pack) ?: return Outcome.Failure(CoreError.Stale(tr("This pack isn't based on a modpack.", "Dieses Pack basiert auf keinem Modpack.")))
        val archive = when (val d = browser.download(version, cacheDir.resolve(base.projectId), onProgress)) {
            is Outcome.Failure -> return d
            is Outcome.Ok -> d.value
        }
        val contents = when (val c = ModpackArchive.read(archive, hasCurseForgeKey())) {
            is Outcome.Failure -> return c
            is Outcome.Ok -> c.value
        }
        val details = when (val d = repository.loadDetails(pack)) {
            is Outcome.Failure -> return d
            is Outcome.Ok -> d.value
        }
        val plan = withContext(Dispatchers.IO) { BaseMerge.plan(base, sideOf(contents, version), details) { hashIn(pack.path, it) } }
        val warnings = buildList {
            if (contents.missing > 0) add(trn(contents.missing, "1 file of the new version wasn't found on the platform and is left out.",
                "${contents.missing} files of the new version weren't found on the platform and are left out.",
                "1 Datei der neuen Version wurde auf der Plattform nicht gefunden und fehlt.",
                "${contents.missing} Dateien der neuen Version wurden auf der Plattform nicht gefunden und fehlen."))
        }
        return Outcome.Ok(BaseUpdate(version, archive, plan, warnings))
    }

    /**
     * Applies [accepted] items of the update in [archive] to [pack] (the review's copy) and makes the
     * new version the base. Returns a short summary for the progress log.
     */
    suspend fun applyTo(pack: PackId, archive: Path, versionId: String, versionNumber: String, accepted: Set<String>): Outcome<String> {
        val base = read(pack) ?: return Outcome.Failure(CoreError.Stale(tr("This pack isn't based on a modpack.", "Dieses Pack basiert auf keinem Modpack.")))
        if (!archive.isRegularFile()) return Outcome.Failure(CoreError.Stale(tr("The downloaded modpack is gone. Prepare the update again.", "Das geladene Modpack ist weg. Bereite das Update erneut vor.")))
        val contents = when (val c = ModpackArchive.read(archive, hasCurseForgeKey())) {
            is Outcome.Failure -> return c
            is Outcome.Ok -> c.value
        }
        val byKey = contents.projects.associateBy { ModpackArchive.baseProject(it).key }
        var projects = 0
        var files = 0
        val result: Outcome<Unit> = PakkuSession.withPack(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
            for (key in accepted) when {
                key.startsWith("project:") -> {
                    val k = key.removePrefix("project:")
                    val incoming = byKey[k]
                    val existing = lock.getAllProjects().firstOrNull { p -> ModpackArchive.baseProject(p).key == k }
                        ?: incoming?.let { lock.getProject(it) }
                    when {
                        incoming == null && existing != null -> {
                            existing.pakkuId?.let { id -> lock.removeProjectByPakkuId(id); lock.removePakkuLinkFromAllProjects(id) }
                        }
                        incoming != null && existing != null -> {
                            // the modpack's file, the user's identity and settings
                            incoming.pakkuId = existing.pakkuId
                            incoming.pakkuLinks.addAll(existing.pakkuLinks)
                            existing.side?.let { incoming.side = it }
                            incoming.updateStrategy = existing.updateStrategy
                            lock.update(incoming)
                        }
                        incoming != null -> { lock.add(incoming); lock.linkProjectToDependents(incoming) }
                    }
                    projects++
                }
                key.startsWith("loader:") -> contents.loaders[key.removePrefix("loader:")]?.let { lock.setLoader(key.removePrefix("loader:"), it) }
                key == "minecraft" -> if (contents.mcVersions.isNotEmpty()) lock.setMcVersions(contents.mcVersions)
            }
            lock.write()?.let { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }

            // files: written from the archive, or removed
            val newFolders = mutableSetOf<String>()
            for (key in accepted.filter { it.startsWith("file:") }) {
                val path = key.removePrefix("file:")
                val entry = contents.files[path]
                withContext(Dispatchers.IO) {
                    if (entry != null) { ModpackArchive.extract(archive, entry, pack.path, path); newFolders += ModpackArchive.topLevelFolders(listOf(path)) }
                    else Files.deleteIfExists(SafePaths.require(pack.path, path))
                }
                files++
            }
            if (newFolders.isNotEmpty()) {
                val config = ConfigFile.readToResult().getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
                val known = config.getAllOverrides().mapNotNull { it.getOrElse { null } }.toSet()
                (newFolders - known).takeIf { it.isNotEmpty() }?.let { config.addOverrides(it) }
                config.write()?.let { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
            }
            Outcome.Ok(Unit)
        }
        if (result is Outcome.Failure) return result

        // the new version is the base from now on
        withContext(Dispatchers.IO) {
            BaseStore.write(pack.path, base.copy(
                versionId = versionId, versionNumber = versionNumber,
                mcVersions = contents.mcVersions, loaders = contents.loaders,
                projects = contents.projects.map(ModpackArchive::baseProject), files = contents.fileHashes,
            ))
        }
        return Outcome.Ok(listOfNotNull(
            projects.takeIf { it > 0 }?.let { trn(it, "1 mod", "$it mods", "1 Mod", "$it Mods") },
            files.takeIf { it > 0 }?.let { trn(it, "1 file", "$it files", "1 Datei", "$it Dateien") },
        ).joinToString(", ").ifEmpty { tr("new base version", "neue Basis-Version") })
    }

    /**
     * Links an existing pack to a public modpack: [version] becomes its base, and from then on the
     * modpack's updates are offered. A pack that already differs from that version counts as
     * customized (it isn't locked); one that matches it exactly starts locked, like an import.
     */
    suspend fun link(pack: PackId, source: dev.visualpakku.core.importing.BaseSource, version: ModpackVersion,
                     onProgress: suspend (Long, Long) -> Unit = { _, _ -> }): Outcome<BaseModpack> {
        val archive = when (val d = browser.download(version, cacheDir.resolve(source.projectId), onProgress)) {
            is Outcome.Failure -> return d
            is Outcome.Ok -> d.value
        }
        val contents = when (val c = ModpackArchive.read(archive, hasCurseForgeKey())) {
            is Outcome.Failure -> return c
            is Outcome.Ok -> c.value
        }
        val details = when (val d = repository.loadDetails(pack)) {
            is Outcome.Failure -> return d
            is Outcome.Ok -> d.value
        }
        val base = BaseModpack(
            platform = if (source.platform == dev.visualpakku.core.model.Platform.CURSEFORGE) "curseforge" else "modrinth",
            projectId = source.projectId, slug = source.slug, name = source.name, iconUrl = source.iconUrl,
            versionId = version.id, versionNumber = version.versionNumber,
            mcVersions = contents.mcVersions, loaders = contents.loaders,
            projects = contents.projects.map(ModpackArchive::baseProject), files = contents.fileHashes,
        )
        val linked = withContext(Dispatchers.IO) {
            base.copy(customized = !BaseStore.drift(base, details).isEmpty).also { BaseStore.write(pack.path, it) }
        }
        return Outcome.Ok(linked)
    }

    /** The files an update touches (pack-relative), for the review to track: the accepted files and the base record. */
    fun touchedFiles(accepted: Set<String>): Set<String> =
        accepted.filter { it.startsWith("file:") }.map { it.removePrefix("file:") }
            .filter { SafePaths.isPlainRelative(it) && !SafePaths.touchesGit(it) }.toSet() + BaseStore.FILE_NAME

    private fun hashIn(root: Path, rel: String): String? = SafePaths.inside(root, rel)?.takeIf { it.isRegularFile() }?.let(Hashing::sha1)

    companion object {
        fun sideOf(c: ModpackContents, v: ModpackVersion) = BaseSide(
            v.versionNumber, c.mcVersions, c.loaders, c.projects.map(ModpackArchive::baseProject), c.fileHashes,
        )
    }
}
