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
    private data class Stored(val packs: List<String> = emptyList())

    private val file get() = dataDir.resolve("packs.json")
    private val mutex = Mutex()
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    suspend fun list(): List<PackId> = mutex.withLock { read().map(::PackId) }

    /** Adds [id] if not present. Returns the updated list. */
    suspend fun add(id: PackId): List<PackId> = mutate { if (id.value in it) it else it + id.value }

    suspend fun remove(id: PackId): List<PackId> = mutate { it - id.value }

    private suspend fun mutate(change: (List<String>) -> List<String>): List<PackId> = mutex.withLock {
        val updated = change(read())
        write(updated)
        updated.map(::PackId)
    }

    private suspend fun read(): List<String> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext emptyList()
        runCatching { json.decodeFromString<Stored>(file.readText()).packs }.getOrDefault(emptyList())
    }

    private suspend fun write(packs: List<String>) = withContext(Dispatchers.IO) {
        dataDir.createDirectories()
        // Write atomically so a crash never leaves a truncated library file.
        val tmp = dataDir.resolve("packs.json.tmp")
        tmp.writeText(json.encodeToString(Stored(packs)))
        tmp.moveTo(file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
