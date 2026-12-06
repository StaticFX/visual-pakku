package dev.visualpakku.core.debug

import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile

/** The game's log and crash reports in an instance's game folder. */
object GameLogs {
    enum class Level { ERROR, WARN, INFO, OTHER }

    data class Line(val text: String, val level: Level)

    data class CrashReport(val file: Path, val name: String, val modifiedMillis: Long)

    fun latestLog(gameDir: Path): Path = gameDir.resolve("logs/latest.log")

    /** The crash reports, newest first (JVM crash logs, hs_err_pid*.log, included). */
    fun crashReports(gameDir: Path): List<CrashReport> {
        val dir = gameDir.resolve("crash-reports")
        val reports = if (dir.isDirectory()) Files.list(dir).use { s -> s.toList() }.filter { it.isRegularFile() && it.fileName.toString().endsWith(".txt") } else emptyList()
        val jvm = runCatching { Files.list(gameDir).use { s -> s.toList() } }.getOrDefault(emptyList())
            .filter { it.fileName.toString().startsWith("hs_err_pid") && it.fileName.toString().endsWith(".log") }
        return (reports + jvm).mapNotNull { p ->
            runCatching { CrashReport(p, p.fileName.toString(), Files.getLastModifiedTime(p).toMillis()) }.getOrNull()
        }.sortedByDescending { it.modifiedMillis }
    }

    /** The last [maxBytes] of [file] as lines (the first, cut-off line dropped). Empty when there's no file. */
    fun tail(file: Path, maxBytes: Long = 768 * 1024): List<Line> {
        if (!file.isRegularFile()) return emptyList()
        return RandomAccessFile(file.toFile(), "r").use { f ->
            val start = (f.length() - maxBytes).coerceAtLeast(0)
            f.seek(start)
            val bytes = ByteArray((f.length() - start).toInt())
            f.readFully(bytes)
            String(bytes, Charsets.UTF_8).lines().let { if (start > 0) it.drop(1) else it }.dropLastWhile { it.isEmpty() }
        }.map { Line(it, levelOf(it)) }.withStackLevels()
    }

    /** "[12:00:01] [main/ERROR]: …" or "[05Dec2026 …] [main/WARN] [x/]: …" */
    fun levelOf(line: String): Level {
        val m = Regex("""^\[[^\]]*] \[[^\]]*/(ERROR|FATAL|WARN|INFO|DEBUG|TRACE)]""").find(line) ?: return Level.OTHER
        return when (m.groupValues[1]) { "ERROR", "FATAL" -> Level.ERROR; "WARN" -> Level.WARN; else -> Level.INFO }
    }

    /** Lines without a level of their own (a stack trace) take the level of the line they belong to. */
    private fun List<Line>.withStackLevels(): List<Line> {
        var last = Level.INFO
        return map { l -> if (l.level == Level.OTHER) l.copy(level = last) else { last = l.level; l } }
    }
}
