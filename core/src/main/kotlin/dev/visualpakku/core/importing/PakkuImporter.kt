package dev.visualpakku.core.importing

import dev.visualpakku.core.i18n.S

import dev.visualpakku.core.i18n.tr

import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.PlannedProject
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.pakku.PakkuMapper
import dev.visualpakku.core.pakku.PakkuSession
import dev.visualpakku.core.sync.Hashing
import kotlinx.coroutines.CancellationException
import teksturepako.pakku.api.actions.import.importModpackModel
import teksturepako.pakku.api.actions.sync.detectProjects
import teksturepako.pakku.api.data.ConfigFile
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.models.ModpackModel
import teksturepako.pakku.api.models.cf.CfModpackModel
import teksturepako.pakku.api.models.mr.MrModpackModel
import teksturepako.pakku.api.platforms.CurseForge
import teksturepako.pakku.api.platforms.Modrinth
import teksturepako.pakku.api.platforms.Platform
import teksturepako.pakku.api.projects.Project
import teksturepako.pakku.api.projects.ProjectFile
import teksturepako.pakku.api.projects.ProjectSide
import teksturepako.pakku.api.projects.ProjectType
import teksturepako.pakku.api.data.generatePakkuId
import kotlinx.datetime.Instant
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.outputStream
import kotlin.io.path.walk
import dev.visualpakku.core.CoreLog
import dev.visualpakku.core.curseforge.BlockedFile
import dev.visualpakku.core.curseforge.CurseForgeCdn
import dev.visualpakku.core.curseforge.CurseForgeWeb
import dev.visualpakku.core.curseforge.ManualDownloads
import dev.visualpakku.core.net.HttpJson
import java.nio.file.Files
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Creates new packs from an existing launcher instance (projects detected by file hash, like
 * `pakku sync`) or from a .mrpack / CurseForge .zip (like `pakku import`). Two steps: analyze, then import.
 */
class PakkuImporter(
    /** Files downloaded in the browser (CurseForge-only files of keyless imports). */
    private val manual: ManualDownloads? = null,
    private val hasCurseForgeKey: () -> Boolean,
) {

    private sealed interface Extra {
        /** Instance import: copy unknown files and chosen folders from the game dir. */
        data class FromInstance(
            val gameDir: Path,
            val localFiles: List<Path>,
            /** Keyless CurseForge import: downloaded files only CurseForge has, and the temp dir to clean up. */
            val curseForgeOnly: Map<Path, BlockedFile> = emptyMap(),
            /**
             * The same files as CurseForge projects, kept in the pack whether or not the user has
             * downloaded them yet: a file still missing then shows up in Problems as a download to do.
             */
            val curseForgeProjects: Map<Path, Project> = emptyMap(),
            val tempDir: Path? = null,
        ) : Extra
        /** File import: extract overrides from the archive. */
        data class FromArchive(val archive: Path, val overridesDir: String) : Extra
    }

    private class Pending(val lock: LockFile, val projects: Set<Project>, val version: String, val extra: Extra)

    private val pending = ConcurrentHashMap<String, Pending>()

    // -- ANALYZE: LAUNCHER INSTANCE --

    suspend fun analyzeInstance(instance: GameInstance, target: PackTarget): Outcome<ImportPreview> = guarded(instance.gameDir) {
        if (target.needsCurseForgeKey && !hasCurseForgeKey()) return@guarded fail(S.curseForgeNeeds)
        val warnings = mutableListOf<String>()
        val mc = instance.mcVersion ?: return@guarded fail(S.instancesMinecraft)
        if (instance.loader == null) warnings += S.noMod

        val lock = LockFile().apply {
            setTarget(target.serialName)
            setMcVersions(listOf(mc))
            instance.loader?.let { setLoaders(mapOf(it to (instance.loaderVersion ?: ""))) }
        }
        val platforms = platformsFor(target)

        // Pakku scans mods/, resourcepacks/, shaderpacks/, datapacks/ relative to the working path.
        val detected = detectProjects(
            onError = { warnings += it.rawMessage },
            lockFile = lock, configFile = null, platforms = platforms, manualOverrides = emptySet(),
        )

        val knownHashes = detected.flatMap { p -> p.files.mapNotNull { it.hashes?.get("sha1") } }.toSet()
        val candidates = listOf("mods", "resourcepacks", "shaderpacks").flatMap { dir ->
            val d = instance.gameDir.resolve(dir)
            if (!d.isDirectory()) emptyList()
            else d.listDirectoryEntries().filter { it.isRegularFile() && it.extension in setOf("jar", "zip") }
        }
        val unknown = candidates.filter { Hashing.sha1(it) !in knownHashes }
        val disabled = instance.gameDir.resolve("mods").takeIf { it.isDirectory() }
            ?.listDirectoryEntries()?.count { it.name.endsWith(".disabled") } ?: 0
        if (disabled > 0) warnings += S.turnedOff(disabled)

        val folders = FOLDER_CANDIDATES.mapNotNull { name ->
            val d = instance.gameDir.resolve(name)
            if (!d.isDirectory()) null
            else ImportFolder(name, d.walk().count { it.isRegularFile() }, selectedByDefault = name in DEFAULT_FOLDERS)
        }

        val token = UUID.randomUUID().toString()
        pending[token] = Pending(lock, detected, "1.0.0", Extra.FromInstance(instance.gameDir, unknown))
        Outcome.Ok(
            ImportPreview(
                token = token, sourceLabel = "${instance.launcher.displayName}: ${instance.name}",
                suggestedName = instance.name, version = "1.0.0", mcVersion = mc,
                loader = instance.loader?.let { Loader(it, instance.loaderVersion ?: "") }, target = target,
                recognized = detected.map { planned(it, platforms) }.sortedBy { it.name.lowercase() },
                localFiles = unknown.map { "${it.parent.name}/${it.name}" }.sorted(),
                folders = folders, overrideFiles = 0, warnings = warnings.distinct(),
            )
        )
    }

    // -- ANALYZE: .MRPACK / CURSEFORGE ZIP --

    suspend fun analyzeFile(file: Path): Outcome<ImportPreview> {
        // CurseForge .zip without a key: resolved outside the Pakku session (the instance analysis takes it itself).
        if (!hasCurseForgeKey()) readCurseForgeManifest(file)?.let { return analyzeCurseForgeWithoutKey(file, it) }
        return analyzeArchive(file)
    }

    private suspend fun analyzeArchive(file: Path): Outcome<ImportPreview> = guarded(file.parent) {
        val model: ModpackModel = importModpackModel(file).getOrElse {
            return@guarded fail(S.notMrpack(it.rawMessage))
        }
        if (model is CfModpackModel && !hasCurseForgeKey()) {
            return@guarded fail(S.curseForgeModpacks)
        }
        val lock = model.toLockFile().apply { setLoaders(normalizeLoaders(getLoadersWithVersions().toMap())) }
        val platforms = lock.getPlatforms().getOrElse { return@guarded fail(it.rawMessage) }
        val projects = model.toSetOfProjects(lock, platforms).getOrElse { return@guarded fail(it.rawMessage) }
            .filter { it.hasFiles() }.toSet()

        val (name, version, expected, overridesDir) = when (model) {
            is MrModpackModel -> Quad(model.name, model.versionId, model.files.size, "overrides")
            is CfModpackModel -> Quad(model.name, model.version, model.files.size, model.overrides)
            else -> Quad(file.nameWithoutExtension, "", projects.size, "overrides")
        }
        val warnings = buildList {
            if (projects.size < expected) add(S.filesWere(expected - projects.size, expected))
        }
        val overrideFiles = ZipFile(file.toFile()).use { zip ->
            zip.entries().toList().count { !it.isDirectory && OVERRIDE_PREFIXES(overridesDir).any { p -> it.name.startsWith(p) } }
        }

        val loader = lock.getLoadersWithVersions().firstOrNull()?.let { (n, v) -> Loader(n, v) }
        val target = PackTarget.entries.firstOrNull { it.serialName == lock.getProjectProvider().getOrElse { null }?.serialName } ?: PackTarget.MODRINTH
        val token = UUID.randomUUID().toString()
        pending[token] = Pending(lock, projects, version, Extra.FromArchive(file, overridesDir))
        Outcome.Ok(
            ImportPreview(
                token = token, sourceLabel = file.name, suggestedName = name.ifBlank { file.nameWithoutExtension },
                version = version, mcVersion = lock.getFirstMcVersion(), loader = loader, target = target,
                recognized = projects.map { planned(it, platforms) }.sortedBy { it.name.lowercase() },
                localFiles = emptyList(), folders = emptyList(), overrideFiles = overrideFiles, warnings = warnings,
            )
        )
    }

    // -- IMPORT --

    suspend fun import(request: ImportRequest): Outcome<PackId> {
        val p = pending[request.token] ?: return Outcome.Failure(CoreError.Stale(S.previewOutdated))
        val dir = request.parentDir.resolve(request.folderName).toAbsolutePath().normalize()
        if (dir.exists() && dir.listDirectoryEntries().isNotEmpty()) {
            return Outcome.Failure(CoreError.Io(S.folderNot(dir)))
        }
        return guarded(dir) {
            dir.createDirectories()
            val config = ConfigFile().apply {
                setName(request.name.trim())
                setVersion(p.version.ifBlank { "1.0.0" })
            }

            val overrides = linkedSetOf<String>()
            when (val extra = p.extra) {
                is Extra.FromInstance -> {
                    for (folder in request.includeFolders) {
                        val src = extra.gameDir.resolve(folder)
                        if (!src.isDirectory()) continue
                        src.toFile().copyRecursively(dir.resolve(folder).toFile(), overwrite = true)
                        overrides += folder
                    }
                    for (src in extra.localFiles) {
                        // Only-on-CurseForge files are CurseForge projects in the pack. Their file goes to the
                        // download cache: the automatic download if the user chose it, else what they got in
                        // the browser (already cached). A file not downloaded yet stays a download to do.
                        if (src in extra.curseForgeOnly) {
                            if (request.curseForgeAutomatic) runCatching { manual?.keep(src) }.onFailure { CoreLog.caught(it) }
                            continue
                        }
                        val f = src
                        val kind = when (src.parent.name) {
                            "resourcepacks" -> ProjectKind.RESOURCE_PACK
                            "shaderpacks" -> ProjectKind.SHADER
                            else -> ProjectKind.MOD
                        }
                        val target = LocalFiles.targetPath(dir, kind, Side.BOTH, f.name) ?: continue
                        target.parent.createDirectories()
                        f.copyTo(target, overwrite = true)
                    }
                }
                is Extra.FromArchive -> {
                    val targets = extractOverrides(extra, dir)
                    overrides += dev.visualpakku.core.base.ModpackArchive.topLevelFolders(targets.keys)
                    // from a public modpack: remember it and what this version contained, to update from it later
                    request.base?.let { b ->
                        dev.visualpakku.core.base.BaseStore.write(dir, dev.visualpakku.core.base.BaseModpack(
                            platform = if (b.platform == dev.visualpakku.core.model.Platform.CURSEFORGE) "curseforge" else "modrinth",
                            projectId = b.projectId, slug = b.slug, name = b.name, iconUrl = b.iconUrl,
                            versionId = b.versionId, versionNumber = b.versionNumber,
                            mcVersions = p.lock.getMcVersions().toList(), loaders = p.lock.getLoadersWithVersions().toMap(),
                            projects = p.projects.map(dev.visualpakku.core.base.ModpackArchive::baseProject),
                            files = dev.visualpakku.core.base.ModpackArchive.hashes(extra.archive, targets),
                        ))
                    }
                }
            }
            // Same default as `pakku init`: configs are part of the pack.
            config.addOverrides(overrides.ifEmpty { setOf("config") })

            val lock = p.lock
            val cfProjects = (p.extra as? Extra.FromInstance)?.curseForgeProjects?.values.orEmpty()
            // CurseForge projects next to Modrinth ones: the pack targets both, so exports to either list them
            if (cfProjects.isNotEmpty() && lock.getProjectProvider().getOrElse { null }?.serialName == "modrinth") lock.setTarget("multiplatform")
            (p.projects + cfProjects).forEach { lock.add(it) }
            (p.projects + cfProjects).forEach { lock.linkProjectToDependents(it) }
            lock.write()?.let { return@guarded fail(it.rawMessage) }
            config.write()?.let { return@guarded fail(it.rawMessage) }
            pending.remove(request.token)
            cleanup(p)
            Outcome.Ok(PackId.of(dir))
        }
    }

    fun discard(token: String) { pending.remove(token)?.let(::cleanup) }

    private fun cleanup(p: Pending) {
        ((p.extra as? Extra.FromInstance)?.tempDir)?.let { runCatching { it.toFile().deleteRecursively() } }
    }

    // -- ANALYZE: CURSEFORGE .ZIP WITHOUT A KEY --

    @Serializable
    private data class CfManifest(
        val minecraft: Mc, val name: String = "", val version: String = "", val files: List<F> = emptyList(), val overrides: String = "overrides",
    ) {
        @Serializable data class Mc(val version: String, val modLoaders: List<L> = emptyList())
        @Serializable data class L(val id: String, val primary: Boolean = false)
        @Serializable data class F(val projectID: Long, val fileID: Long, val required: Boolean = true)
    }

    private val lenientJson = Json { ignoreUnknownKeys = true }

    /**
     * A file only CurseForge has, as a CurseForge project of the pack. Marked as not shared with
     * other apps (keyless, it can't be asked whether the author allows that), so it's downloaded in
     * the browser or taken from the download cache, never fetched behind the author's back.
     */
    private fun curseForgeProject(projectId: Long, fileId: Long, info: CurseForgeWeb.FileInfo,
                                  page: CurseForgeWeb.ProjectInfo?, sha1: String, size: Long): Project {
        val tags = info.gameVersions.map { it.lowercase() }
        val loaderNames = setOf("forge", "neoforge", "fabric", "quilt")
        return Project(
            pakkuId = generatePakkuId(),
            type = if (info.fileName.endsWith(".jar")) ProjectType.MOD else ProjectType.RESOURCE_PACK,
            side = when {
                "client" in tags && "server" !in tags -> ProjectSide.CLIENT
                "server" in tags && "client" !in tags -> ProjectSide.SERVER
                else -> ProjectSide.BOTH
            },
            slug = mutableMapOf("curseforge" to (page?.slug ?: projectId.toString())),
            name = mutableMapOf("curseforge" to (page?.title?.ifBlank { null } ?: info.displayName.ifBlank { info.fileName.substringBeforeLast('.') })),
            id = mutableMapOf("curseforge" to projectId.toString()),
            redistributable = false,
            files = mutableSetOf(ProjectFile(
                type = "curseforge", fileName = info.fileName,
                mcVersions = info.gameVersions.filter { it.firstOrNull()?.isDigit() == true }.toMutableList(),
                loaders = tags.filter { it in loaderNames }.toMutableList(),
                releaseType = info.releaseTypeName, url = CurseForgeCdn.fileUrl(fileId, info.fileName),
                id = fileId.toString(), parentId = projectId.toString(),
                hashes = mutableMapOf("sha1" to sha1), size = size.toInt(),
                datePublished = info.dateCreated?.let { runCatching { Instant.parse(it) }.getOrNull() } ?: Instant.DISTANT_PAST,
            )),
        )
    }

    private fun readCurseForgeManifest(file: Path): CfManifest? = runCatching {
        ZipFile(file.toFile()).use { zip ->
            val entry = zip.getEntry("manifest.json") ?: return null
            lenientJson.decodeFromString<CfManifest>(zip.getInputStream(entry).bufferedReader().readText())
        }
    }.getOrNull()

    /**
     * Without a key the official API is closed, so the pack is rebuilt like a launcher instance:
     * overrides are unpacked and the listed files downloaded (curseforge.com file details + CDN mirror),
     * then the usual instance analysis matches them against Modrinth by hash. Whatever only CurseForge
     * has is offered separately; the user decides whether to take the automatic download.
     */
    private suspend fun analyzeCurseForgeWithoutKey(file: Path, manifest: CfManifest): Outcome<ImportPreview> {
        val tmp = createTempDirectory("visualpakku-cf-import")
        val warnings = mutableListOf<String>()
        try {
            withContext(Dispatchers.IO) {
                ZipFile(file.toFile()).use { zip ->
                    for (entry in zip.entries()) {
                        if (entry.isDirectory) continue
                        val rel = listOf("${manifest.overrides}/", "client-overrides/").firstOrNull { entry.name.startsWith(it) }
                            ?.let { entry.name.removePrefix(it) } ?: continue
                        val target = dev.visualpakku.core.local.SafePaths.inside(tmp, rel) ?: continue // zip-slip protection
                        target.parent.createDirectories()
                        zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                    }
                }
            }
            val downloaded = ConcurrentHashMap<Path, BlockedFile>()
            val projects = ConcurrentHashMap<Path, Project>()
            val limiter = Semaphore(6)
            coroutineScope {
                manifest.files.map { f ->
                    async {
                        limiter.withPermit {
                            try {
                                val info = CurseForgeWeb.file(f.projectID, f.fileID)
                                // the name comes from curseforge.com: one plain file name, or it could point anywhere
                                require(dev.visualpakku.core.local.SafePaths.isSingleName(info.fileName)) { S.invalidFile(info.fileName) }
                                val dir = tmp.resolve(if (info.fileName.endsWith(".jar")) "mods" else "resourcepacks").createDirectories()
                                val target = dir.resolve(info.fileName)
                                HttpJson.download(CurseForgeCdn.fileUrl(f.fileID, info.fileName), target)
                                // the manifest only knows the id: page, slug and title come from cfwidget
                                val project = CurseForgeWeb.project(f.projectID)
                                val sha1 = Hashing.sha1(target)
                                downloaded[target] = BlockedFile(
                                    project?.title?.ifBlank { null } ?: info.fileName.removeSuffix(".jar"), info.fileName,
                                    // else the file's download on curseforge.com (it goes straight to the file)
                                    project?.page ?: CurseForgeCdn.directDownload(f.projectID.toString(), f.fileID.toString()),
                                    sha1, Files.size(target),
                                )
                                projects[target] = curseForgeProject(f.projectID, f.fileID, info, project, sha1, Files.size(target))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Throwable) { CoreLog.caught(e)
                                synchronized(warnings) { warnings += S.curseForgeFile(f.fileID, e.message) }
                            }
                        }
                    }
                }.awaitAll()
            }
            val loader = manifest.minecraft.modLoaders.firstOrNull { it.primary } ?: manifest.minecraft.modLoaders.firstOrNull()
            val instance = GameInstance(
                LauncherKind.FOLDER, manifest.name.ifBlank { file.nameWithoutExtension }, tmp, tmp, manifest.minecraft.version,
                loader?.id?.substringBefore('-'), loader?.id?.substringAfter('-', ""),
            )
            val preview = when (val r = analyzeInstance(instance, PackTarget.MODRINTH)) {
                is Outcome.Ok -> r.value
                is Outcome.Failure -> { tmp.toFile().deleteRecursively(); return r }
            }
            val p = pending.getValue(preview.token)
            val extra = p.extra as Extra.FromInstance
            val cfOnly = extra.localFiles.filter { downloaded.containsKey(it) }.associateWith { downloaded.getValue(it) }
            pending[preview.token] = Pending(p.lock, p.projects, manifest.version.ifBlank { "1.0.0" },
                extra.copy(curseForgeOnly = cfOnly, curseForgeProjects = cfOnly.keys.mapNotNull { k -> projects[k]?.let { k to it } }.toMap(), tempDir = tmp))
            return Outcome.Ok(preview.copy(
                sourceLabel = file.name, suggestedName = manifest.name.ifBlank { file.nameWithoutExtension },
                version = manifest.version.ifBlank { "1.0.0" },
                localFiles = preview.localFiles.filter { lf -> cfOnly.keys.none { "${it.parent.name}/${it.name}" == lf } },
                curseForgeOnly = cfOnly.values.sortedBy { it.fileName.lowercase() },
                // Everything a modpack ships in its overrides belongs to it.
                folders = preview.folders.map { it.copy(selectedByDefault = true) },
                warnings = (preview.warnings + warnings).distinct(),
            ))
        } catch (e: CancellationException) {
            tmp.toFile().deleteRecursively(); throw e
        } catch (e: Throwable) { CoreLog.caught(e)
            tmp.toFile().deleteRecursively()
            return fail(e.message ?: e.toString())
        }
    }

    /**
     * Archive overrides → pack (see [dev.visualpakku.core.base.ModpackArchive.overrideTargets]).
     * Returns pack-relative path → zip entry of every file written.
     */
    private fun extractOverrides(extra: Extra.FromArchive, packDir: Path): Map<String, String> {
        val targets = ZipFile(extra.archive.toFile()).use { dev.visualpakku.core.base.ModpackArchive.overrideTargets(it, extra.overridesDir) }
        ZipFile(extra.archive.toFile()).use { zip ->
            for ((rel, entryName) in targets) {
                val target = dev.visualpakku.core.local.SafePaths.inside(packDir, rel) ?: continue
                dev.visualpakku.core.local.SafePaths.writeAtomically(target, zip.getInputStream(zip.getEntry(entryName)).use { it.readBytes() })
            }
        }
        return targets
    }

    private fun planned(project: Project, platforms: List<Platform>) = PlannedProject(
        name = PakkuMapper.preferredName(project),
        fileName = project.getLatestFile(platforms)?.fileName,
        side = PakkuMapper.sideOf(project.side),
        platforms = project.slug.keys.mapNotNull(PakkuMapper::platformOf).toSet(),
        platformIds = project.id.mapNotNull { (k, v) -> PakkuMapper.platformOf(k)?.let { it to v } }.toMap(),
    )

    private fun platformsFor(target: PackTarget): List<Platform> = when (target) {
        PackTarget.MODRINTH -> listOf(Modrinth)
        PackTarget.CURSEFORGE -> listOf(CurseForge)
        PackTarget.MULTIPLATFORM -> listOf(Modrinth, CurseForge)
    }

    private fun fail(message: String) = Outcome.Failure(CoreError.Pakku(message))

    private suspend fun <T> guarded(dir: Path, block: suspend () -> Outcome<T>): Outcome<T> = try {
        PakkuSession.withPack(dir) { block() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { CoreLog.caught(e)
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }

    private data class Quad(val name: String, val version: String, val expected: Int, val overridesDir: String)

    companion object {
        /** Folders worth taking over from an instance. */
        val FOLDER_CANDIDATES = listOf("config", "defaultconfigs", "kubejs", "scripts", "global_packs", "openloader")
        private val DEFAULT_FOLDERS = setOf("config", "defaultconfigs", "kubejs", "scripts")

        private fun OVERRIDE_PREFIXES(overridesDir: String) = listOf("$overridesDir/", "client-overrides/", "server-overrides/")

        /** .mrpack uses "fabric-loader"/"quilt-loader"; Pakku and the platform APIs expect "fabric"/"quilt". */
        internal fun normalizeLoaders(loaders: Map<String, String>): Map<String, String> =
            loaders.mapKeys { (k, _) -> k.lowercase().removeSuffix("-loader") }
    }
}
