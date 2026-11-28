package dev.modmanager.core.pakku

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import teksturepako.pakku.api.data.workingPath
import java.nio.file.Path

/**
 * Pakku resolves pakku.json, pakku-lock.json, caches and export output relative to the global
 * top-level `workingPath` variable. This object is the single choke point for touching it:
 * every Pakku operation that may read or write pack files must run inside [withPack].
 *
 * Operations are serialized. Running two packs' operations concurrently would corrupt each
 * other's paths, so a global mutex is the only safe option with Pakku's current design.
 */
internal object PakkuSession {
    private val mutex = Mutex()

    suspend fun <T> withPack(dir: Path, block: suspend () -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            val previous = workingPath
            workingPath = dir.toAbsolutePath().normalize().toString()
            try {
                block()
            } finally {
                workingPath = previous
            }
        }
    }
}
