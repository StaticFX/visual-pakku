package dev.visualpakku.desktop

import java.io.OutputStream
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.LocalDateTime
import kotlin.io.path.createDirectories
import kotlin.io.path.exists

/**
 * Everything the app prints (stdout, stderr, uncaught exceptions) also goes to
 * `<data dir>/logs/visual-pakku.log`. Packaged apps have no console, so this is where problems show up.
 * The previous runs are kept as `visual-pakku.1.log` … `visual-pakku.3.log`.
 */
object AppLog {
    var dir: Path? = null
        private set
    var file: Path? = null
        private set

    fun install(dataDir: Path) {
        runCatching {
            val logs = dataDir.resolve("logs").createDirectories()
            val current = logs.resolve("visual-pakku.log")
            for (i in KEEP downTo 1) {
                val from = if (i == 1) current else logs.resolve("visual-pakku.${i - 1}.log")
                if (from.exists()) Files.move(from, logs.resolve("visual-pakku.$i.log"), StandardCopyOption.REPLACE_EXISTING)
            }
            val out = Files.newOutputStream(current, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
            System.setOut(PrintStream(Tee(System.out, out), true, Charsets.UTF_8))
            System.setErr(PrintStream(Tee(System.err, out), true, Charsets.UTF_8))
            dir = logs
            file = current
        }
        println(
            "Visual Pakku ${dev.visualpakku.core.update.AppVersion.current} started ${LocalDateTime.now()} · " +
                "${System.getProperty("os.name")} ${System.getProperty("os.version")} ${System.getProperty("os.arch")} · " +
                "Java ${System.getProperty("java.version")} (${System.getProperty("java.vendor")})",
        )
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            System.err.println("Uncaught exception in thread ${thread.name}:")
            e.printStackTrace()
        }
    }

    private const val KEEP = 3

    /** Writes to the console and the log file; a broken file never breaks the console. */
    private class Tee(private val console: OutputStream, private val file: OutputStream) : OutputStream() {
        @Volatile private var fileOk = true
        override fun write(b: Int) { console.write(b); if (fileOk) runCatching { file.write(b) }.onFailure { fileOk = false } }
        override fun write(b: ByteArray, off: Int, len: Int) { console.write(b, off, len); if (fileOk) runCatching { file.write(b, off, len) }.onFailure { fileOk = false } }
        override fun flush() { console.flush(); if (fileOk) runCatching { file.flush() }.onFailure { fileOk = false } }
    }
}
