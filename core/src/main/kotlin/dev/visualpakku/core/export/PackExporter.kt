package dev.visualpakku.core.export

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

enum class ExportFormat(val displayName: String, val description: String) {
    MODRINTH(".mrpack", "Für die Modrinth App, Prism und andere Launcher. Enthält Download-Links und pro Datei client/server."),
    CURSEFORGE("CurseForge .zip", "Für die CurseForge-App. Nur für Packs mit CurseForge als Plattform."),
    SERVER_PACK("Server-Pack", "Zip mit allen Server-Mods und Server-Configs. Client-only-Mods, Resource Packs und Shader fehlen."),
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
            } ?: return@withPack fail("${format.displayName} passt nicht zur Plattform dieses Packs.")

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
            ).joinAll()

            fatal?.let { return@withPack fail(it) }
            val file = produced ?: return@withPack fail("Export hat keine Datei erzeugt.")
            targetDir.createDirectories()
            val target = targetDir.resolve(file.name)
            file.copyTo(target, StandardCopyOption.REPLACE_EXISTING)
            Outcome.Ok(ExportResult(target, warnings.distinct()))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
    }

    private fun fail(message: String) = Outcome.Failure(CoreError.Pakku(message))
}
