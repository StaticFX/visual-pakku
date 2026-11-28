package dev.visualpakku.core.pakku

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import teksturepako.pakku.api.data.workingPath
import java.nio.file.Path
import java.util.concurrent.Executors

/**
 * Pakku resolves pakku.json, pakku-lock.json, caches and export output relative to the global
 * top-level `workingPath` variable. This object is the single choke point for touching it:
 * every Pakku operation that may read or write pack files must run inside [withPack].
 *
 * Two constraints come from Pakku's design (it is built for a CLI running in `runBlocking`):
 * - **One pack at a time**: operations are serialized by a mutex because `workingPath` is global.
 * - **One thread**: Pakku code assumes a single-threaded event loop. E.g. the Modrinth/CurseForge
 *   export rules append to a plain MutableList from concurrent coroutines; on a multi-threaded
 *   dispatcher entries get lost (observed: Fabric API missing from an .mrpack, or an empty .mrpack).
 *   So Pakku code runs on a dedicated thread. Blocking file/network work Pakku explicitly moves to
 *   Dispatchers.IO still runs there.
 */
internal object PakkuSession {
    private val mutex = Mutex()
    private val dispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pakku").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    suspend fun <T> withPack(dir: Path, block: suspend () -> T): T = mutex.withLock {
        withContext(dispatcher) {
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
