package dev.visualpakku.core.pakku

import dev.visualpakku.core.i18n.tr

import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackEditor
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.NewPackRequest
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.RemovalPlan
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.plan.RemovalPlanner
import teksturepako.pakku.api.actions.update.updateMultipleProjectsWithFiles
import teksturepako.pakku.api.data.ConfigFile
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectSide
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.moveTo
import kotlin.io.path.name

class PakkuPackEditor(private val repository: PackRepository) : PackEditor {

    /** Results of the last update check per pack, applied by [applyUpdates]. */
    private val pendingUpdates = ConcurrentHashMap<PackId, Map<String, Project>>()

    // -- PACK --

    override suspend fun createPack(request: NewPackRequest): Outcome<PackId> {
        val dir = request.directory.toAbsolutePath().normalize()
        if (dir.resolve(LockFile.FILE_NAME).exists()) return Outcome.Failure(CoreError.AlreadyExists(dir))
        if (dir.exists() && dir.listDirectoryEntries().isNotEmpty()) {
            return Outcome.Failure(CoreError.Io(tr("The folder \"$dir\" is not empty.", "Der Ordner \"$dir\" ist nicht leer.")))
        }

        return guarded(dir) {
            dir.createDirectories()
            val config = ConfigFile().apply {
                setName(request.name.trim())
                setVersion(request.version.trim().ifEmpty { "0.1.0" })
                setAuthor(request.author.trim())
                addOverride("config")
            }
            val lock = LockFile().apply {
                setTarget(request.target.serialName)
                setMcVersions(listOf(request.mcVersion))
                setLoaders(mapOf(request.loader.name.lowercase() to request.loader.version))
            }
            lock.write()?.let { return@guarded fail(it.rawMessage) }
            config.write()?.let { return@guarded fail(it.rawMessage) }
            Outcome.Ok(PackId.of(dir))
        }
    }

    override suspend fun updatePackInfo(pack: PackId, name: String, version: String, author: String): Outcome<Unit> =
        guarded(pack.path) {
            val config = ConfigFile.readOrNew().getOrElse { return@guarded fail(it.rawMessage) }
            config.setName(name.trim())
            config.setVersion(version.trim())
            config.setAuthor(author.trim())
            config.write()?.let { return@guarded fail(it.rawMessage) }
            Outcome.Ok(Unit)
        }

    // -- SIDE --

    override suspend fun setSide(pack: PackId, projectId: String, side: Side): Outcome<Unit> {
        LocalFiles.pathOf(pack.path, projectId)?.let { return moveLocalFile(pack, projectId, it, side) }

        return guarded(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }
            val config = ConfigFile.readOrNew().getOrElse { return@guarded fail(it.rawMessage) }
            val project = lock.getProjectByPakkuId(projectId)
                ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))

            // Reuse an existing pakku.json entry for this project (it may be keyed by name, slug or id).
            val key = config.projects.keys.firstOrNull { it in project }
                ?: project.slug.values.firstOrNull()
                ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))

            config.setProjectConfig(key, lock) { this.side = side.toPakku() }
                ?.let { return@guarded fail(it.rawMessage) }
            config.write()?.let { return@guarded fail(it.rawMessage) }
            Outcome.Ok(Unit)
        }
    }

    private suspend fun moveLocalFile(pack: PackId, projectId: String, current: Path, side: Side): Outcome<Unit> =
        guarded(pack.path) {
            if (!current.isRegularFile()) return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
            val kind = LocalFiles.scan(pack.path).firstOrNull { it.id == projectId }?.kind
                ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
            val target = LocalFiles.targetPath(pack.path, kind, side, current.name)!!
            if (target == current) return@guarded Outcome.Ok(Unit)
            if (target.exists()) return@guarded Outcome.Failure(CoreError.AlreadyExists(target))
            target.parent.createDirectories()
            current.moveTo(target)
            Outcome.Ok(Unit)
        }

    // -- PINNING --

    override suspend fun setPinned(pack: PackId, projectId: String, pinned: Boolean): Outcome<Unit> = guarded(pack.path) {
        val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }
        val config = ConfigFile.readOrNew().getOrElse { return@guarded fail(it.rawMessage) }
        val project = lock.getProjectByPakkuId(projectId) ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
        val key = config.projects.keys.firstOrNull { it in project } ?: project.slug.values.firstOrNull()
            ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
        config.setProjectConfig(key, lock) {
            updateStrategy = if (pinned) teksturepako.pakku.api.projects.UpdateStrategy.NONE else null
        }?.let { return@guarded fail(it.rawMessage) }
        config.write()?.let { return@guarded fail(it.rawMessage) }
        pendingUpdates[pack] = pendingUpdates[pack].orEmpty() - projectId
        Outcome.Ok(Unit)
    }

    // -- REMOVAL --

    override suspend fun planRemoval(pack: PackId, projectId: String): Outcome<RemovalPlan> =
        when (val details = repository.loadDetails(pack)) {
            is Outcome.Failure -> details
            is Outcome.Ok -> RemovalPlanner.plan(details.value, projectId)
                ?.let { Outcome.Ok(it) }
                ?: Outcome.Failure(CoreError.ProjectNotFound(projectId))
        }

    override suspend fun remove(pack: PackId, projectIds: Set<String>): Outcome<Unit> = guarded(pack.path) {
        val (local, managed) = projectIds.partition { it.startsWith(LocalFiles.ID_PREFIX) }

        for (id in local) LocalFiles.pathOf(pack.path, id)?.deleteIfExists()

        if (managed.isNotEmpty()) {
            val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }
            for (id in managed) {
                lock.removeProjectByPakkuId(id) ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(id))
                lock.removePakkuLinkFromAllProjects(id)
            }
            lock.write()?.let { return@guarded fail(it.rawMessage) }
        }
        pendingUpdates.remove(pack)
        Outcome.Ok(Unit)
    }

    // -- UPDATES --

    override suspend fun checkUpdates(pack: PackId, onWarning: suspend (String) -> Unit): Outcome<List<AvailableUpdate>> =
        guarded(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }
            val platforms = lock.getPlatforms().getOrElse { return@guarded fail(it.rawMessage) }
            val current = lock.getAllProjects()

            val updated = updateMultipleProjectsWithFiles(
                onError = { onWarning(it.rawMessage) },
                mcVersions = lock.getMcVersions(),
                loaders = lock.getLoaders(),
                projects = current.toMutableSet(),
                configFile = ConfigFile.readOrNull(),
                platforms = platforms,
                numberOfFiles = 1,
            )

            val byId = updated.mapNotNull { p -> p.pakkuId?.let { it to p } }.toMap()
            pendingUpdates[pack] = byId

            Outcome.Ok(byId.map { (id, newProject) ->
                val old = current.firstOrNull { it.pakkuId == id }
                val newFile = newProject.getLatestFile(platforms)
                AvailableUpdate(
                    projectId = id,
                    name = PakkuMapper.preferredName(newProject),
                    currentFile = old?.getLatestFile(platforms)?.fileName,
                    newFile = newFile?.fileName,
                    releaseType = newFile?.releaseType?.takeIf { it.isNotBlank() },
                    published = newFile?.datePublished?.toString(),
                    newFileIds = newProject.files.groupBy { it.type }.mapNotNull { (type, files) ->
                        val latest = files.maxByOrNull { it.datePublished } ?: return@mapNotNull null
                        PakkuMapper.platformOf(type)?.let { it to latest.id }
                    }.toMap(),
                )
            }.filter { it.currentFile != it.newFile }.sortedBy { it.name })
        }

    override suspend fun applyUpdates(pack: PackId, projectIds: Set<String>): Outcome<Int> = guarded(pack.path) {
        val pending = pendingUpdates[pack]
            ?: return@guarded Outcome.Failure(CoreError.Stale(tr("Please check for updates first.", "Bitte zuerst nach Updates suchen.")))
        val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }

        var count = 0
        for (id in projectIds) {
            val project = pending[id] ?: continue
            if (lock.update(project) == true) count++
        }
        lock.write()?.let { return@guarded fail(it.rawMessage) }
        pendingUpdates[pack] = pending - projectIds
        Outcome.Ok(count)
    }

    // -- LOCAL FILES --

    override suspend fun addLocalFile(pack: PackId, file: Path, kind: ProjectKind, side: Side): Outcome<Unit> =
        guarded(pack.path) {
            if (!file.isRegularFile()) return@guarded Outcome.Failure(CoreError.Io(tr("\"$file\" is not a file.", "\"$file\" ist keine Datei.")))
            val target = LocalFiles.targetPath(pack.path, kind, side, file.name)
                ?: return@guarded Outcome.Failure(CoreError.Io(tr("This type can't be added as a local file.", "Dieser Typ kann nicht lokal hinzugefügt werden.")))
            // The same file in two side folders would end up twice in client exports.
            Side.entries.map { LocalFiles.targetPath(pack.path, kind, it, file.name)!! }.firstOrNull { it.exists() }
                ?.let { return@guarded Outcome.Failure(CoreError.AlreadyExists(it)) }
            target.parent.createDirectories()
            file.copyTo(target)
            Outcome.Ok(Unit)
        }

    // -- HELPERS --

    private fun fail(message: String): Outcome.Failure = Outcome.Failure(CoreError.Pakku(message))

    /** Runs [block] with Pakku pointed at [dir], turning unexpected exceptions into failures. */
    private suspend fun <T> guarded(dir: Path, block: suspend () -> Outcome<T>): Outcome<T> =
        try {
            PakkuSession.withPack(dir) { block() }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: java.io.IOException) {
            Outcome.Failure(CoreError.Io(e.message ?: e.toString()))
        } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
            Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
        }

    // -- THE PROJECT IN PAKKU'S FILES --

    override suspend fun projectInPakku(pack: PackId, projectId: String): Outcome<dev.visualpakku.core.model.ProjectInPakku> = guarded(pack.path) {
        val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }
        val config = ConfigFile.readOrNew().getOrElse { return@guarded fail(it.rawMessage) }
        val project = lock.getProjectByPakkuId(projectId) ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
        val key = config.projects.keys.firstOrNull { it in project }
        val pc = key?.let { config.projects[it] }
        val pakkuJson = teksturepako.pakku.api.data.json
        Outcome.Ok(dev.visualpakku.core.model.ProjectInPakku(
            settings = dev.visualpakku.core.model.ProjectSettings(
                side = (pc?.side ?: project.side)?.let { fromPakku(it) },
                pinned = (pc?.updateStrategy ?: project.updateStrategy) == teksturepako.pakku.api.projects.UpdateStrategy.NONE,
                export = pc?.export,
                redistributable = pc?.redistributable,
                subpath = pc?.subpath,
                aliases = pc?.aliases.orEmpty(),
            ),
            configKey = key,
            configJson = pc?.let { pakkuJson.encodeToString(ConfigFile.ProjectConfig.serializer(), it) },
            lockJson = pakkuJson.encodeToString(teksturepako.pakku.api.projects.Project.serializer(), project),
        ))
    }

    override suspend fun setProjectSettings(pack: PackId, projectId: String, settings: dev.visualpakku.core.model.ProjectSettings): Outcome<Unit> = guarded(pack.path) {
        val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }
        val config = ConfigFile.readOrNew().getOrElse { return@guarded fail(it.rawMessage) }
        val project = lock.getProjectByPakkuId(projectId) ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
        val key = config.projects.keys.firstOrNull { it in project } ?: project.slug.values.firstOrNull()
            ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
        config.setProjectConfig(key, lock) {
            // the side is its own change (SetSide); only touched when given, and only written
            // when it differs from the lockfile (or was already set here)
            if (settings.side != null) side = settings.side.toPakku().takeIf { it != project.side || side != null }
            updateStrategy = if (settings.pinned) teksturepako.pakku.api.projects.UpdateStrategy.NONE else null
            export = settings.export
            redistributable = settings.redistributable
            subpath = settings.subpath?.trim()?.takeIf { it.isNotEmpty() }
            aliases = settings.aliases.map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet().takeIf { it.isNotEmpty() }
        }?.let { return@guarded fail(it.rawMessage) }
        config.write()?.let { return@guarded fail(it.rawMessage) }
        if (settings.pinned) pendingUpdates[pack] = pendingUpdates[pack].orEmpty() - projectId
        Outcome.Ok(Unit)
    }

    override fun checkProjectConfigJson(json: String): String? =
        if (json.isBlank()) null
        else runCatching { teksturepako.pakku.api.data.json.decodeFromString(ConfigFile.ProjectConfig.serializer(), json); null }
            .getOrElse { it.message?.lineSequence()?.firstOrNull() ?: it.toString() }

    override suspend fun setProjectConfigJson(pack: PackId, projectId: String, json: String): Outcome<Unit> = guarded(pack.path) {
        val parsed = if (json.isBlank()) null else runCatching { teksturepako.pakku.api.data.json.decodeFromString(ConfigFile.ProjectConfig.serializer(), json) }
            .getOrElse { return@guarded Outcome.Failure(CoreError.Pakku(tr("That's not a valid pakku.json entry: ", "Das ist kein gültiger pakku.json-Eintrag: ") + (it.message ?: ""))) }
        val lock = LockFile.readToResult().getOrElse { return@guarded fail(it.rawMessage) }
        val config = ConfigFile.readOrNew().getOrElse { return@guarded fail(it.rawMessage) }
        val project = lock.getProjectByPakkuId(projectId) ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
        val key = config.projects.keys.firstOrNull { it in project } ?: project.slug.values.firstOrNull()
            ?: return@guarded Outcome.Failure(CoreError.ProjectNotFound(projectId))
        if (parsed == null || parsed == ConfigFile.ProjectConfig()) config.projects.remove(key) else config.projects[key] = parsed
        config.write()?.let { return@guarded fail(it.rawMessage) }
        Outcome.Ok(Unit)
    }

    private fun fromPakku(side: ProjectSide): Side = when (side) {
        ProjectSide.CLIENT -> Side.CLIENT
        ProjectSide.SERVER -> Side.SERVER
        ProjectSide.BOTH -> Side.BOTH
    }

    private fun Side.toPakku(): ProjectSide = when (this) {
        Side.CLIENT -> ProjectSide.CLIENT
        Side.SERVER -> ProjectSide.SERVER
        Side.BOTH -> ProjectSide.BOTH
    }
}
