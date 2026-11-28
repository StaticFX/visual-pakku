package dev.visualpakku.core.export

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
                "For the Modrinth App, Prism and other launchers. Contains download links and client/server per file.",
                "Für die Modrinth App, Prism und andere Launcher. Enthält Download-Links und pro Datei client/server.",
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

/** Runs Pakku's export profiles and copies the result to the chosen folder. */
class PackExporter {

    fun availableFormats(target: dev.visualpakku.core.model.PackTarget?): Set<ExportFormat> = buildSet {
        if (target != dev.visualpakku.core.model.PackTarget.CURSEFORGE) add(ExportFormat.MODRINTH)
        if (target != dev.visualpakku.core.model.PackTarget.MODRINTH) add(ExportFormat.CURSEFORGE)
        add(ExportFormat.SERVER_PACK)
    }

    suspend fun export(pack: PackId, format: ExportFormat, targetDir: Path): Outcome<ExportResult> = try {
        PakkuSession.withPack(pack.path) {
            val lock = LockFile.readToResult().getOrElse { return@withPack fail(it.rawMessage) }
            val config = ConfigFile.readToResult().getOrElse { return@withPack fail(it.rawMessage) }
            val (migratedConfig, migratedLock, _) = config.migrateIfNeeded(lock)
            val platforms = migratedLock.getPlatforms().getOrElse { return@withPack fail(it.rawMessage) }

            val profile = when (format) {
                ExportFormat.MODRINTH -> modrinthProfile().takeIf { Modrinth in platforms }
                ExportFormat.CURSEFORGE -> curseForgeProfile().takeIf { CurseForge in platforms }
                ExportFormat.SERVER_PACK -> serverPackProfile()
            } ?: return@withPack fail(tr("${format.displayName} does not match this pack's platform.", "${format.displayName} passt nicht zur Plattform dieses Packs."))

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
                deps = teksturepako.pakku.api.actions.export.ExportDeps(resolveContent = { file ->
                    teksturepako.pakku.api.actions.export.resolveExportContentFromRemote(
                        file.copy(url = file.url?.let(dev.visualpakku.core.curseforge.CurseForgeCdn::mirror)),
                    )
                }),
            ).joinAll()

            fatal?.let { return@withPack fail(it) }
            val file = produced ?: return@withPack fail(tr("The export did not produce a file.", "Export hat keine Datei erzeugt."))
            targetDir.createDirectories()
            val target = targetDir.resolve(file.name)
            file.copyTo(target, StandardCopyOption.REPLACE_EXISTING)
            Outcome.Ok(ExportResult(target, warnings.distinct()))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) { dev.visualpakku.core.CoreLog.caught(e)
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }

    private fun fail(message: String) = Outcome.Failure(CoreError.Pakku(message))
}
