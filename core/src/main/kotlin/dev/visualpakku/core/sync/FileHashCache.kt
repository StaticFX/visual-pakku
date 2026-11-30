package dev.visualpakku.core.sync

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * SHA-1s of files, remembered across starts by path, size and modification time (the way git's
 * index avoids re-reading unchanged files). A file that changed gets hashed again. A file modified
 * in the last two seconds isn't remembered: it could still change within the same timestamp.
 * Saved to [file] a moment after new hashes come in, and when the app quits.
 */
class FileHashCache(private val file: Path) {
    private data class Entry(val size: Long, val mtime: Long, val sha1: String)

    private val map = ConcurrentHashMap<String, Entry>()
    private val loaded = AtomicBoolean(false)
    private val savePending = AtomicBoolean(false)

    init {
        Runtime.getRuntime().addShutdownHook(Thread { runCatching { save() } })
    }

    /** [path]'s SHA-1: remembered if the file is unchanged, else [compute]d and remembered. */
    fun sha1(path: Path, compute: (Path) -> String): String {
        load()
        val key = path.toAbsolutePath().normalize().toString()
        val attrs = Files.readAttributes(path, BasicFileAttributes::class.java)
        val size = attrs.size(); val mtime = attrs.lastModifiedTime().toMillis()
        map[key]?.let { if (it.size == size && it.mtime == mtime) return it.sha1 }
        val hash = compute(path)
        if (System.currentTimeMillis() - mtime > 2_000) { map[key] = Entry(size, mtime, hash); scheduleSave() }
        return hash
    }

    /** Forgets everything (Settings → Storage → Clear). */
    fun clear() { map.clear(); runCatching { Files.deleteIfExists(file) } }

    private fun load() {
        if (!loaded.compareAndSet(false, true)) return
        runCatching {
            if (!Files.exists(file)) return
            Files.readAllLines(file).forEach { line ->
                val p = line.split('\t', limit = 4)
                if (p.size == 4) p[1].toLongOrNull()?.let { size -> p[2].toLongOrNull()?.let { mtime -> map[p[3]] = Entry(size, mtime, p[0]) } }
            }
        }
    }

    private fun scheduleSave() {
        if (!savePending.compareAndSet(false, true)) return
        Thread {
            Thread.sleep(2_000)
            runCatching { save() }
        }.apply { isDaemon = true; name = "hash-cache-save" }.start()
    }

    @Synchronized private fun save() {
        savePending.set(false)
        if (map.isEmpty()) return
        Files.createDirectories(file.parent)
        val tmp = file.resolveSibling(file.fileName.toString() + ".tmp")
        Files.newBufferedWriter(tmp).use { w -> map.forEach { (path, e) -> if ('\n' !in path) w.write("${e.sha1}\t${e.size}\t${e.mtime}\t$path\n") } }
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    companion object {
        /** The app's cache; null in tests and tools (then every file is hashed). */
        @Volatile var shared: FileHashCache? = null
    }
}
