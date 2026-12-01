package dev.visualpakku.core.pakku

import com.github.michaelbull.result.getOrElse
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.map
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import teksturepako.pakku.api.data.ConfigFile
import teksturepako.pakku.api.data.LockFile
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory

/**
 * Reads packs via Pakku's path-explicit readers (`readToResultFrom`), which do not depend on the
 * global working path. Reads therefore don't need [PakkuSession] and never block behind a running
 * write or download. Anything that writes must go through [PakkuSession.withPack].
 */
class PakkuPackRepository : PackRepository {

    override suspend fun identify(dir: Path): Outcome<PackId> = withContext(Dispatchers.IO) {
        val normalized = dir.toAbsolutePath().normalize()
        when {
            !normalized.isDirectory() -> Outcome.Failure(CoreError.Io("\"$normalized\" ist kein Ordner."))
            !normalized.resolve(LockFile.FILE_NAME).exists() -> Outcome.Failure(CoreError.NotAPack(normalized))
            else -> Outcome.Ok(PackId.of(normalized))
        }
    }

    override suspend fun loadSummary(id: PackId): Outcome<PackSummary> =
        read(id).map { (lock, config) -> PakkuMapper.summary(id, lock, config) }

    // mapping 300 projects isn't free: off the caller's (often the UI) thread like the reading
    override suspend fun loadDetails(id: PackId): Outcome<PackDetails> = withContext(Dispatchers.Default) {
        read(id).map { (lock, config) -> PakkuMapper.details(id, lock, config) }
    }

    private suspend fun read(id: PackId): Outcome<Pair<LockFile, ConfigFile?>> = withContext(Dispatchers.IO) {
        val dir = id.path
        val lockPath = dir.resolve(LockFile.FILE_NAME)
        if (!lockPath.exists()) return@withContext Outcome.Failure(CoreError.NotAPack(dir))

        val configPath = dir.resolve(ConfigFile.FILE_NAME)
        val config = if (configPath.exists()) {
            val result = ConfigFile.readToResultFrom(configPath)
            result.getOrElse {
                return@withContext Outcome.Failure(CoreError.InvalidPack(dir, "pakku.json: ${it.rawMessage}"))
            }
        } else null

        val lockResult = LockFile.readToResultFrom(lockPath, inheritConfig = true)
        val lock = lockResult.getOrElse {
            return@withContext Outcome.Failure(CoreError.InvalidPack(dir, "pakku-lock.json: ${it.rawMessage}"))
        }
        Outcome.Ok(lock to config)
    }
}
