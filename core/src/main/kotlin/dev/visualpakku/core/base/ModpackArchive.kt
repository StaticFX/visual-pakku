package dev.visualpakku.core.base

import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.local.LocalFiles
import dev.visualpakku.core.local.SafePaths
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.pakku.PakkuMapper
import dev.visualpakku.core.pakku.PakkuSession
import dev.visualpakku.core.sync.Hashing.hex
import teksturepako.pakku.api.actions.import.importModpackModel
import teksturepako.pakku.api.models.cf.CfModpackModel
import teksturepako.pakku.api.models.mr.MrModpackModel
import teksturepako.pakku.api.projects.Project
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile

/** What a modpack version contains, read from its .mrpack / CurseForge .zip. */
class ModpackContents(
    val name: String,
    val version: String,
    val mcVersions: List<String>,
    val loaders: Map<String, String>,
    /** Pakku projects with the exact files the modpack pins. */
    val projects: List<Project>,
    /** Pack-relative path → zip entry name, for every file the modpack ships besides its projects. */
    val files: Map<String, String>,
    /** Pack-relative path → sha1 of the shipped file. */
    val fileHashes: Map<String, String>,
    /** How many listed files weren't found on the platform. */
    val missing: Int,
)

object ModpackArchive {
    /**
     * Where each override of an archive goes in a pack: `overrides/mods|resourcepacks|shaderpacks/…`
     * become local files (`.pakku/overrides/…`), everything else under `overrides/` lands in the
     * pack root; `client-overrides/` and `server-overrides/` go to Pakku's side-specific folders.
     * Returns pack-relative path (with `/`) → zip entry name.
     */
    fun overrideTargets(zip: ZipFile, overridesDir: String): Map<String, String> = buildMap {
        for (entry in zip.entries()) {
            if (entry.isDirectory) continue
            val (side, rel) = when {
                entry.name.startsWith("$overridesDir/") -> Side.BOTH to entry.name.removePrefix("$overridesDir/")
                entry.name.startsWith("client-overrides/") -> Side.CLIENT to entry.name.removePrefix("client-overrides/")
                entry.name.startsWith("server-overrides/") -> Side.SERVER to entry.name.removePrefix("server-overrides/")
                else -> continue
            }
            // zip-slip, absolute and drive paths, and the pack's git folder (its config can run commands)
            if (!SafePaths.isPlainRelative(rel) || SafePaths.touchesGit(rel)) continue
            val first = rel.substringBefore('/')
            val target = if (side == Side.BOTH && first !in setOf("mods", "resourcepacks", "shaderpacks")) rel
                else ".pakku/${LocalFiles.sideFolder(side)}/$rel"
            if (target in RESERVED) continue // the pack's own definition isn't the modpack's to replace
            put(target, entry.name)
        }
    }

    /** Top-level pack folders among [targets] (to list as overrides in pakku.json). */
    fun topLevelFolders(targets: Collection<String>): Set<String> =
        targets.filter { !it.startsWith(".pakku/") }.map { it.substringBefore('/') }.toSet()

    fun sha1Of(zip: ZipFile, entryName: String): String {
        val md = MessageDigest.getInstance("SHA-1")
        zip.getInputStream(zip.getEntry(entryName)).use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().hex()
    }

    /** sha1 of every target, read from the archive. */
    fun hashes(archive: Path, targets: Map<String, String>): Map<String, String> =
        ZipFile(archive.toFile()).use { zip -> targets.mapValues { (_, entry) -> sha1Of(zip, entry) } }

    /** Pack-root files an archive's overrides never replace. */
    private val RESERVED = setOf("pakku.json", "pakku-lock.json", BaseStore.FILE_NAME)

    /**
     * Writes the file at [target] (pack-relative) from the archive into [packDir]: only inside the
     * pack for real (no symbolic link on the way), never into its git folder.
     */
    fun extract(archive: Path, entryName: String, packDir: Path, target: String) {
        require(!SafePaths.touchesGit(target) && target !in RESERVED) { "Not allowed in the pack: $target" }
        val dst = SafePaths.inside(packDir, target) ?: throw IllegalArgumentException("Not inside the pack: $target")
        val bytes = ZipFile(archive.toFile()).use { zip -> zip.getInputStream(zip.getEntry(entryName)).use { it.readBytes() } }
        SafePaths.writeAtomically(dst, bytes)
    }

    /**
     * Reads the archive: its projects (looked up on the platforms, like `pakku import`) and the files
     * it ships. CurseForge modpacks need the API key for the lookup.
     */
    suspend fun read(archive: Path, hasCurseForgeKey: Boolean): Outcome<ModpackContents> = try {
        val workDir = Files.createTempDirectory("visual-pakku-base")
        try {
            PakkuSession.withPack(workDir) {
                val model = importModpackModel(archive).getOrElse {
                    return@withPack Outcome.Failure(CoreError.Pakku(tr("Not a modpack file: ${it.rawMessage}", "Keine Modpack-Datei: ${it.rawMessage}")))
                }
                if (model is CfModpackModel && !hasCurseForgeKey) return@withPack Outcome.Failure(CoreError.Pakku(
                    tr("Updating a CurseForge modpack needs a CurseForge API key (Settings).", "Ein CurseForge-Modpack zu aktualisieren braucht einen CurseForge-API-Key (Einstellungen).")))
                val lock = model.toLockFile()
                val loaders = lock.getLoadersWithVersions().toMap().mapKeys { (k, _) -> k.lowercase().removeSuffix("-loader") }
                lock.setLoaders(loaders)
                val platforms = lock.getPlatforms().getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
                val projects = model.toSetOfProjects(lock, platforms).getOrElse { return@withPack Outcome.Failure(CoreError.Pakku(it.rawMessage)) }
                    .filter { it.hasFiles() }
                val (name, version, expected, overridesDir) = when (model) {
                    is MrModpackModel -> listOf(model.name, model.versionId, model.files.size.toString(), "overrides")
                    is CfModpackModel -> listOf(model.name, model.version, model.files.size.toString(), model.overrides)
                    else -> listOf(archive.fileName.toString(), "", projects.size.toString(), "overrides")
                }
                val targets = ZipFile(archive.toFile()).use { overrideTargets(it, overridesDir) }
                Outcome.Ok(ModpackContents(
                    name, version, lock.getMcVersions().toList(), loaders, projects, targets, hashes(archive, targets),
                    missing = (expected.toIntOrNull() ?: 0) - projects.size,
                ))
            }
        } finally {
            runCatching { workDir.toFile().deleteRecursively() }
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }

    /** The snapshot entry of a Pakku project. */
    fun baseProject(p: Project) = BaseProject(
        name = PakkuMapper.preferredName(p),
        ids = p.id.toMap(),
        fileIds = p.files.groupBy { it.type }.mapNotNull { (type, files) -> files.maxByOrNull { it.datePublished }?.let { type to it.id } }.toMap(),
        fileName = p.files.maxByOrNull { it.datePublished }?.fileName,
    )
}
