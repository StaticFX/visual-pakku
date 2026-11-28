package dev.visualpakku.core.importing

import dev.visualpakku.core.i18n.tr

import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.instances.GameInstance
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

/**
 * Creates new packs from an existing launcher instance (projects detected by file hash, like
 * `pakku sync`) or from a .mrpack / CurseForge .zip (like `pakku import`). Two steps: analyze, then import.
 */
class PakkuImporter(private val hasCurseForgeKey: () -> Boolean) {

    private sealed interface Extra {
        /** Instance import: copy unknown files and chosen folders from the game dir. */
        data class FromInstance(val gameDir: Path, val localFiles: List<Path>) : Extra
        /** File import: extract overrides from the archive. */
        data class FromArchive(val archive: Path, val overridesDir: String) : Extra
    }

    private class Pending(val lock: LockFile, val projects: Set<Project>, val version: String, val extra: Extra)

    private val pending = ConcurrentHashMap<String, Pending>()

    // -- ANALYZE: LAUNCHER INSTANCE --

    suspend fun analyzeInstance(instance: GameInstance, target: PackTarget): Outcome<ImportPreview> = guarded(instance.gameDir) {
        if (target.needsCurseForgeKey && !hasCurseForgeKey()) return@guarded fail(tr("CurseForge needs an API key.", "Für CurseForge wird ein API-Key benötigt."))
        val warnings = mutableListOf<String>()
        val mc = instance.mcVersion ?: return@guarded fail(tr("The instance's Minecraft version is unknown.", "Die Minecraft-Version der Instanz ist unbekannt."))
        if (instance.loader == null) warnings += tr("No mod loader detected.", "Kein Mod-Loader erkannt.")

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
        if (disabled > 0) warnings += tr("$disabled disabled mods (.disabled) are not imported.", "$disabled deaktivierte Mods (.disabled) werden nicht übernommen.")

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

    suspend fun analyzeFile(file: Path): Outcome<ImportPreview> = guarded(file.parent) {
        val model: ModpackModel = importModpackModel(file).getOrElse {
            return@guarded fail(tr("Not a .mrpack or CurseForge modpack file: ${it.rawMessage}", "Keine .mrpack- oder CurseForge-Modpack-Datei: ${it.rawMessage}"))
        }
        if (model is CfModpackModel && !hasCurseForgeKey()) {
            return@guarded fail(tr("CurseForge modpacks can only be imported with an API key (Settings).", "CurseForge-Modpacks lassen sich nur mit API-Key importieren (Einstellungen)."))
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
            if (projects.size < expected) add(tr("${expected - projects.size} of $expected files were not found on the platform and are missing from the pack.", "${expected - projects.size} von $expected Dateien wurden auf der Plattform nicht gefunden und fehlen im Pack."))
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
        val p = pending[request.token] ?: return Outcome.Failure(CoreError.Stale(tr("This preview is outdated. Please analyze again.", "Vorschau ist veraltet. Bitte erneut analysieren.")))
        val dir = request.parentDir.resolve(request.folderName).toAbsolutePath().normalize()
        if (dir.exists() && dir.listDirectoryEntries().isNotEmpty()) {
            return Outcome.Failure(CoreError.Io(tr("The folder \"$dir\" is not empty.", "Der Ordner \"$dir\" ist nicht leer.")))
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
                    for (f in extra.localFiles) {
                        val kind = when (f.parent.name) {
                            "resourcepacks" -> ProjectKind.RESOURCE_PACK
                            "shaderpacks" -> ProjectKind.SHADER
                            else -> ProjectKind.MOD
                        }
                        val target = LocalFiles.targetPath(dir, kind, Side.BOTH, f.name) ?: continue
                        target.parent.createDirectories()
                        f.copyTo(target, overwrite = true)
                    }
                }
                is Extra.FromArchive -> overrides += extractOverrides(extra, dir)
            }
            // Same default as `pakku init`: configs are part of the pack.
            config.addOverrides(overrides.ifEmpty { setOf("config") })

            val lock = p.lock
            p.projects.forEach { lock.add(it) }
            p.projects.forEach { lock.linkProjectToDependents(it) }
            lock.write()?.let { return@guarded fail(it.rawMessage) }
            config.write()?.let { return@guarded fail(it.rawMessage) }
            pending.remove(request.token)
            Outcome.Ok(PackId.of(dir))
        }
    }

    fun discard(token: String) { pending.remove(token) }

    /**
     * Archive overrides → pack: `overrides/mods|resourcepacks|shaderpacks/…` become local files,
     * everything else under `overrides/` lands in the pack root (and is listed in pakku.json);
     * `client-overrides/` and `server-overrides/` go to Pakku's side-specific manual override folders.
     * Returns the top-level folder names to register as overrides.
     */
    private fun extractOverrides(extra: Extra.FromArchive, packDir: Path): Set<String> {
        val topLevel = mutableSetOf<String>()
        ZipFile(extra.archive.toFile()).use { zip ->
            for (entry in zip.entries()) {
                if (entry.isDirectory) continue
                val (side, rel) = when {
                    entry.name.startsWith("${extra.overridesDir}/") -> Side.BOTH to entry.name.removePrefix("${extra.overridesDir}/")
                    entry.name.startsWith("client-overrides/") -> Side.CLIENT to entry.name.removePrefix("client-overrides/")
                    entry.name.startsWith("server-overrides/") -> Side.SERVER to entry.name.removePrefix("server-overrides/")
                    else -> continue
                }
                if (rel.isBlank()) continue
                val first = rel.substringBefore('/')
                val target = if (side == Side.BOTH && first !in setOf("mods", "resourcepacks", "shaderpacks")) {
                    topLevel += first
                    packDir.resolve(rel)
                } else {
                    packDir.resolve(".pakku").resolve(LocalFiles.sideFolder(side)).resolve(rel)
                }.normalize()
                // Zip-slip protection
                if (!target.startsWith(packDir)) continue
                target.parent.createDirectories()
                zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
        return topLevel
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
    } catch (e: Exception) {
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
