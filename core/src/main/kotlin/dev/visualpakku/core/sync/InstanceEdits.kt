package dev.visualpakku.core.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.io.path.createDirectories
import kotlin.io.path.exists

/**
 * Changing files in an instance by hand (from the instance check): removing never deletes, it moves
 * the files into `<instance>/.visualpakku/backup/<time>-removed/`, like a sync's backups, so it can be undone.
 */
object InstanceEdits {
    data class Removal(val backupDir: Path, val relPaths: List<String>)

    suspend fun remove(gameDir: Path, relPaths: List<String>): Removal = withContext(Dispatchers.IO) {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))
        val backup = gameDir.resolve(".visualpakku/backup/$stamp-removed")
        val moved = relPaths.filter { rel ->
            val from = safe(gameDir, rel) ?: return@filter false
            if (!from.exists()) return@filter false
            val to = backup.resolve(rel)
            to.parent.createDirectories()
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
            true
        }
        Removal(backup, moved)
    }

    /** Puts removed files back where they were (skips files that exist again meanwhile). */
    suspend fun restore(gameDir: Path, removal: Removal): Int = withContext(Dispatchers.IO) {
        removal.relPaths.count { rel ->
            val from = removal.backupDir.resolve(rel)
            val to = safe(gameDir, rel) ?: return@count false
            if (!from.exists() || to.exists()) return@count false
            to.parent.createDirectories()
            Files.move(from, to)
            true
        }
    }

    /** "mods/x.jar.disabled" -> "mods/x.jar", as launchers do when a mod is switched back on. */
    suspend fun enable(gameDir: Path, relPath: String): Boolean = withContext(Dispatchers.IO) {
        val disabled = safe(gameDir, "$relPath.disabled") ?: return@withContext false
        val enabled = safe(gameDir, relPath) ?: return@withContext false
        if (!disabled.exists() || enabled.exists()) return@withContext false
        Files.move(disabled, enabled)
        true
    }

    /** Only paths inside the instance's content folders. */
    private fun safe(gameDir: Path, rel: String): Path? {
        val p = gameDir.resolve(rel).normalize()
        return p.takeIf { it.startsWith(gameDir.normalize()) && rel.substringBefore('/') in setOf("mods", "resourcepacks", "shaderpacks") }
    }
}
