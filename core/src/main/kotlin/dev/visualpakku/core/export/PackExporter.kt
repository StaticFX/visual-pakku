package dev.visualpakku.core.export

import dev.visualpakku.core.local.SafePaths
import dev.visualpakku.core.i18n.tr

import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.pakku.PakkuSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.joinAll
import teksturepako.pakku.api.actions.errors.ErrorSeverity
import teksturepako.pakku.api.actions.export.export
import teksturepako.pakku.api.actions.export.profiles.curseForgeProfile
import teksturepako.pakku.api.actions.export.profiles.modrinthProfile
import teksturepako.pakku.api.actions.export.profiles.serverPackProfile
import teksturepako.pakku.api.data.ConfigFile
import teksturepako.pakku.api.data.LockFile
import teksturepako.pakku.api.platforms.CurseForge
import teksturepako.pakku.api.platforms.Modrinth
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.copyTo
import kotlin.io.path.createDirectories
import kotlin.io.path.name
import dev.visualpakku.core.CoreLog
import dev.visualpakku.core.curseforge.CurseForgeCdn
import dev.visualpakku.core.model.PackTarget
import java.util.concurrent.atomic.AtomicInteger
import teksturepako.pakku.api.actions.export.ExportDeps
import teksturepako.pakku.api.actions.export.resolveExportContentFromRemote
import teksturepako.pakku.api.overrides.OverrideType

enum class ExportFormat {
    MODRINTH, CURSEFORGE, SERVER_PACK;

    val displayName: String
        get() = when (this) {
            MODRINTH -> ".mrpack"
            CURSEFORGE -> "CurseForge .zip"
            SERVER_PACK -> tr("Server pack", "Server-Pack")
        }

    val description: String
        get() = when (this) {
            MODRINTH -> tr(
                "For the Modrinth App, Prism and other launchers.",
                "Für die Modrinth App, Prism und andere Launcher.",
            )
            CURSEFORGE -> tr(
                "For the CurseForge app. Only for packs that target CurseForge.",
                "Für die CurseForge-App. Nur für Packs mit CurseForge als Plattform.",
            )
            SERVER_PACK -> tr(
                "Zip with all server mods and server configs. Client-only mods, resource packs and shaders are left out.",
                "Zip mit allen Server-Mods und Server-Configs. Client-only-Mods, Resource Packs und Shader fehlen.",
            )
        }
}

data class ExportResult(val file: Path, val warnings: List<String>)

/**
 * Where an export stands, for a live progress bar. [total] is the number of files that have to be
 * downloaded for this format (an estimate from the lock file; it grows if more turn up), [current]
 * the file being fetched.
 */
data class ExportProgress(val phase: Phase, val done: Int = 0, val total: Int = 0, val current: String? = null) {
    enum class Phase { READING, DOWNLOADING, PACKING, COPYING }

    /** 0..1 across the whole export: reading a sliver, downloading most of it, then packing and copying. */
    val fraction: Float get() = when (phase) {
        Phase.READING -> 0.03f
        Phase.DOWNLOADING -> 0.05f + 0.8f * (if (total > 0) done.toFloat() / total else 0f).coerceIn(0f, 1f)
        Phase.PACKING -> 0.88f
        Phase.COPYING -> 0.97f
    }
}

/** Runs Pakku's export profiles and copies the result to the chosen folder. */
class PackExporter {

    fun availableFormats(target: PackTarget?): Set<ExportFormat> = buildSet {
        if (target != PackTarget.CURSEFORGE) add(ExportFormat.MODRINTH)
        if (target != PackTarget.MODRINTH) add(ExportFormat.CURSEFORGE)
        add(ExportFormat.SERVER_PACK)
    }

    suspend fun export(pack: PackId, format: ExportFormat, targetDir: Path, onProgress: (ExportProgress) -> Unit = {}): Outcome<ExportResult> = try {
        onProgress(ExportProgress(ExportProgress.Phase.READING))
        PakkuSession.withPack(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@withPack fail(it.rawMessage) }
            val config = ConfigFile.readToResult().getOrElse { return@withPack fail(it.rawMessage) }
            // Pakku names the file after these (build/<profile>/<name>-<version>.zip): from a shared pack
            // they could hold `../` and put the zip anywhere
            val fileStem = listOf(config.getName(), config.getVersion()).filter { it.isNotBlank() }.joinToString("-")
            if (fileStem.isNotEmpty() && (!SafePaths.isPlainRelative(fileStem) || '/' in fileStem || '\\' in fileStem)) return@withPack fail(tr(
                "The pack's name or version contains / or \\, which a file name can't have. Change it in the pack info, then export again.",
                "Name oder Version des Packs enthalten / oder \\, was ein Dateiname nicht haben kann. Ändere das in den Pack-Infos und exportiere erneut."))
            // the export is written into build/: a link there would send it somewhere else
            if (listOf("modrinth", "curseforge", "serverpack").any { SafePaths.inside(pack.path, "build/$it/x") == null })
                return@withPack fail(tr("The pack's build folder is a link. Remove it and export again.", "Der build-Ordner des Packs ist ein Link. Entferne ihn und exportiere erneut."))
            val (migratedConfig, migratedLock, _) = config.migrateIfNeeded(lock)
            val platforms = migratedLock.getPlatforms().getOrElse { return@withPack fail(it.rawMessage) }

            val profile = when (format) {
                ExportFormat.MODRINTH -> modrinthProfile().takeIf { Modrinth in platforms }
                ExportFormat.CURSEFORGE -> curseForgeProfile().takeIf { CurseForge in platforms }
                ExportFormat.SERVER_PACK -> serverPackProfile()
            } ?: return@withPack fail(tr("${format.displayName} does not match this pack's platform.", "${format.displayName} passt nicht zur Plattform dieses Packs."))

            // how many files this format has to download: the server pack takes every non-client mod's file,
            // the platform formats only what isn't on that platform (it goes in as an override)
            val projects = migratedLock.getAllProjects()
            var total = when (format) {
                ExportFormat.SERVER_PACK -> projects.count {
                    OverrideType.fromProject(it) in setOf(
                        OverrideType.OVERRIDE, OverrideType.SERVER_OVERRIDE)
                }
                ExportFormat.MODRINTH -> projects.count { it.getFilesForProvider(Modrinth).isEmpty() && it.redistributable }
                ExportFormat.CURSEFORGE -> projects.count { it.getFilesForProvider(CurseForge).isEmpty() && it.redistributable }
            }
            val done = AtomicInteger(0)
            onProgress(ExportProgress(if (total > 0) ExportProgress.Phase.DOWNLOADING else ExportProgress.Phase.PACKING, 0, total))

            val warnings = mutableListOf<String>()
            var fatal: String? = null
            var produced: Path? = null
            export(
                profiles = listOf(profile),
                onError = { _, error ->
                    if (error.severity == ErrorSeverity.FATAL) fatal = error.rawMessage else warnings += error.rawMessage
                },
                onSuccess = { _, path, _ -> produced = path },
                lockFile = migratedLock,
                configFile = migratedConfig,
                platforms = platforms,
                // CurseForge's edge CDN needs a key since July 2026; the mirror doesn't.
                deps = ExportDeps(resolveContent = { file ->
                    synchronized(done) { if (done.get() >= total) total = done.get() + 1 }
                    onProgress(ExportProgress(ExportProgress.Phase.DOWNLOADING, done.get(), total, file.fileName))
                    resolveExportContentFromRemote(
                        file.copy(url = file.url?.let(CurseForgeCdn::mirror)),
                    ).also {
                        val n = done.incrementAndGet()
                        // the last download in: what's left is packing the zip
                        onProgress(if (n >= total) ExportProgress(ExportProgress.Phase.PACKING, n, total)
                            else ExportProgress(ExportProgress.Phase.DOWNLOADING, n, total, file.fileName))
                    }
                }),
            ).joinAll()

            fatal?.let { return@withPack fail(it) }
            val file = produced ?: return@withPack fail(tr("The export did not produce a file.", "Export hat keine Datei erzeugt."))
            onProgress(ExportProgress(ExportProgress.Phase.COPYING, done.get(), total, file.name))
            targetDir.createDirectories()
            val target = targetDir.resolve(file.name)
            file.copyTo(target, StandardCopyOption.REPLACE_EXISTING)
            Outcome.Ok(ExportResult(target, warnings.distinct()))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { CoreLog.caught(e)
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }

    private fun fail(message: String) = Outcome.Failure(CoreError.Pakku(message))
}
