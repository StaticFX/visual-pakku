package dev.visualpakku.core.curseforge

import dev.visualpakku.core.sync.Hashing
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/** A file the author only allows to download on curseforge.com. */
data class BlockedFile(
    val projectName: String,
    val fileName: String,
    val pageUrl: String,
    val sha1: String?,
    val size: Long,
)

/**
 * Files downloaded by hand in the browser (like Prism Launcher does for blocked CurseForge mods):
 * the user opens the download pages, Visual Pakku finds the files in the Downloads folder,
 * verifies them and keeps a copy, so each file has to be downloaded only once.
 */
class ManualDownloads(
    private val cacheDir: Path,
    /** Where the browser saves downloads: the folder set in Settings, else ~/Downloads. */
    private val downloadDirs: () -> List<Path> = ::defaultDownloadDirs,
) {
    /** The folders looked in for downloads right now (empty when none exists). */
    fun watchedDirs(): List<Path> = downloadDirs()

    /** The verified copy of [file], if it was collected before. */
    fun cached(file: BlockedFile): Path? =
        cacheDir.resolve(key(file)).resolve(file.fileName).takeIf { it.isRegularFile() && matches(it, file) }

    /**
     * Looks for [files] in [dirs] (browsers may append " (1)" etc.), verifies them and copies them
     * into the cache. Returns the files that are available now.
     */
    fun collect(files: List<BlockedFile>, dirs: List<Path> = downloadDirs()): Set<BlockedFile> {
        val found = mutableSetOf<BlockedFile>()
        val candidates = dirs.filter { it.isDirectory() }.flatMap { d -> runCatching { d.listDirectoryEntries() }.getOrDefault(emptyList()) }
            .filter { it.isRegularFile() }
        for (f in files) {
            if (cached(f) != null) { found += f; continue }
            val match = candidates.firstOrNull { c -> sameName(c.name, f.fileName) && matches(c, f) } ?: continue
            val target = cacheDir.resolve(key(f)).also { it.createDirectories() }.resolve(f.fileName)
            Files.copy(match, target, StandardCopyOption.REPLACE_EXISTING)
            found += f
        }
        return found
    }

    /**
     * Keeps [file] (a blocked CurseForge mod the user already has) as if it had been downloaded by
     * hand, so linking it to its CurseForge project doesn't mean downloading it again.
     */
    fun keep(file: Path) {
        val f = BlockedFile("", file.name, "", Hashing.sha1(file), file.fileSize())
        if (cached(f) != null) return
        val target = cacheDir.resolve(key(f)).also { it.createDirectories() }.resolve(file.name)
        Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING)
    }

    /** Cache folder per file: its sha1, or (without one) the file name, which already identifies a CurseForge file version. */
    private fun key(f: BlockedFile) = f.sha1?.lowercase() ?: ("name-" + f.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_"))

    private fun matches(p: Path, f: BlockedFile): Boolean = when {
        f.sha1 != null -> Hashing.sha1(p).equals(f.sha1, ignoreCase = true)
        f.size > 0 -> p.fileSize() == f.size
        else -> true
    }

    companion object {
        /**
         * The file a "download by hand" project needs: its name and checksum to recognise it in the
         * Downloads folder, and where to get it (the direct download when the ids are known, else
         * its download page, else the project's files).
         */
        fun forProject(p: dev.visualpakku.core.model.ProjectEntry): BlockedFile? {
            val fileName = p.fileName ?: return null
            val projectId = p.platformIds[dev.visualpakku.core.model.Platform.CURSEFORGE]
            val fileId = p.fileIds[dev.visualpakku.core.model.Platform.CURSEFORGE]
            val slug = p.slugs[dev.visualpakku.core.model.Platform.CURSEFORGE]
            val url = when {
                projectId != null && fileId != null -> CurseForgeCdn.directDownload(projectId, fileId)
                slug != null && fileId != null -> CurseForgeCdn.downloadPage(slug, fileId)
                slug != null -> "https://www.curseforge.com/minecraft/${CurseForgeBrowse.classSlug(p.kind)}/$slug/files"
                else -> return null
            }
            return BlockedFile(p.name, fileName, url, p.fileSha1, 0)
        }

        /** "mod.jar", "mod (1).jar", "mod(2).jar" … all count as the same download. */
        fun sameName(candidate: String, expected: String): Boolean {
            if (candidate == expected) return true
            val ext = expected.substringAfterLast('.', "")
            val base = expected.removeSuffix(".$ext")
            return Regex("^" + Regex.escape(base) + """\s?\(\d+\)""" + (if (ext.isEmpty()) "" else Regex.escape(".$ext")) + "$").matches(candidate)
        }

        fun defaultDownloadDirs(): List<Path> {
            val home = System.getProperty("user.home") ?: return emptyList()
            return listOf(Path.of(home, "Downloads")).filter { it.exists() }
        }

        /** The folder the user chose in Settings ([custom]) if it still exists, else the default one. */
        fun downloadDirs(custom: String?): List<Path> =
            custom?.let { runCatching { Path.of(it) }.getOrNull() }?.takeIf { it.isDirectory() }?.let { listOf(it) }
                ?: defaultDownloadDirs()
    }
}
