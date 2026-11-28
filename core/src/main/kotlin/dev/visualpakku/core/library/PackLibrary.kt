package dev.visualpakku.core.library

import dev.visualpakku.core.model.PackId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.moveTo
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** The list of pack folders the user has opened, persisted as `packs.json` in the app data dir. */
class PackLibrary(private val dataDir: Path) {
    @Serializable
    private data class Stored(val packs: List<String> = emptyList(), val lastOpened: Map<String, Long> = emptyMap())

    data class Entry(val id: PackId, val lastOpened: Long?)

    private val file get() = dataDir.resolve("packs.json")
    private val mutex = Mutex()
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    suspend fun list(): List<PackId> = mutex.withLock { read().packs.map(::PackId) }

    /** All packs, most recently opened first. */
    suspend fun entries(): List<Entry> = mutex.withLock {
        val s = read()
        s.packs.map { Entry(PackId(it), s.lastOpened[it]) }.sortedByDescending { it.lastOpened ?: 0L }
    }

    /** Remembers that [id] was just opened. */
    suspend fun touch(id: PackId, now: Long = System.currentTimeMillis()) = mutex.withLock {
        val s = read()
        if (id.value in s.packs) write(s.copy(lastOpened = s.lastOpened + (id.value to now)))
    }

    /** Adds [id] if not present. Returns the updated list. */
    suspend fun add(id: PackId): List<PackId> = mutate { if (id.value in it) it else it + id.value }

    suspend fun remove(id: PackId): List<PackId> = mutate { it - id.value }

    private suspend fun mutate(change: (List<String>) -> List<String>): List<PackId> = mutex.withLock {
        val s = read()
        val updated = change(s.packs)
        write(s.copy(packs = updated, lastOpened = s.lastOpened.filterKeys { it in updated }))
        updated.map(::PackId)
    }

    private suspend fun read(): Stored = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext Stored()
        runCatching { json.decodeFromString<Stored>(file.readText()) }.getOrDefault(Stored())
    }

    private suspend fun write(stored: Stored) = withContext(Dispatchers.IO) {
        dataDir.createDirectories()
        // Write atomically so a crash never leaves a truncated library file.
        val tmp = dataDir.resolve("packs.json.tmp")
        tmp.writeText(json.encodeToString(stored))
        tmp.moveTo(file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
