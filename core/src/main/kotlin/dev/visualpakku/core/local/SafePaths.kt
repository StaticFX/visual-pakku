package dev.visualpakku.core.local

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Paths that come from content someone else wrote (a pack, a modpack archive, an instance's state,
 * a platform API) must land inside the folder they belong to. Checking the text alone
 * (`normalize()` + `startsWith`) isn't enough: a pack cloned with git can contain symbolic links, and
 * Windows accepts drive-absolute forms Unix treats as relative. Every such path goes through here.
 */
object SafePaths {
    private val DRIVE = Regex("^[A-Za-z]:")

    /**
     * A plain relative path: not blank, not absolute on any OS (`/x`, `\x`, `C:x`, `\\server`), no
     * `..` segment, no NUL. Checked on the text, so it means the same on every OS.
     */
    fun isPlainRelative(rel: String): Boolean {
        if (rel.isBlank() || '\u0000' in rel) return false
        if (rel.startsWith('/') || rel.startsWith('\\') || DRIVE.containsMatchIn(rel)) return false
        return rel.split('/', '\\').none { it == ".." }
    }

    /** One file name: plain relative and a single segment (no `/`, `\` or `:`), not `.` or `..`. */
    fun isSingleName(name: String): Boolean =
        isPlainRelative(name) && '/' !in name && '\\' !in name && ':' !in name && name != "."

    /**
     * `.git` (any case, with Windows' trailing dots/spaces, its 8.3 alias `git~1`, or an NTFS stream
     * suffix): the repository's control folder. Writing there can make git run commands.
     */
    fun isGitSegment(segment: String): Boolean {
        val s = segment.substringBefore(':').trimEnd('.', ' ')
        return s.equals(".git", ignoreCase = true) || s.equals("git~1", ignoreCase = true)
    }

    /** [rel] would write into a `.git` folder (at any depth) or replace `.gitmodules`. */
    fun touchesGit(rel: String): Boolean = rel.split('/', '\\').let { segs ->
        segs.any(::isGitSegment) || segs.firstOrNull()?.trimEnd('.', ' ').equals(".gitmodules", ignoreCase = true)
    }

    /**
     * [root]`/`[rel] if it really is inside [root]: [rel] is [isPlainRelative], and no existing part
     * of the path below [root] (the file itself included) is a symbolic link, and the nearest existing
     * folder resolves inside [root] (catches Windows junctions). Null otherwise. [root] itself may be a
     * link (the user put the pack there).
     */
    fun inside(root: Path, rel: String): Path? {
        if (!isPlainRelative(rel)) return null
        val base = root.toAbsolutePath().normalize()
        val target = base.resolve(rel).normalize()
        if (!target.startsWith(base) || target == base) return null
        var p = base
        for (part in base.relativize(target)) {
            p = p.resolve(part)
            if (Files.isSymbolicLink(p)) return null
        }
        val existing = generateSequence(target.parent) { it.parent }.firstOrNull { Files.exists(it, LinkOption.NOFOLLOW_LINKS) }
        if (existing != null && existing.startsWith(base)) {
            val realBase = runCatching { base.toRealPath() }.getOrNull() ?: return null
            val real = runCatching { existing.toRealPath() }.getOrNull() ?: return null
            if (!real.startsWith(realBase)) return null
        }
        return target
    }

    /** [inside], or an [IllegalArgumentException] naming [rel]. */
    fun require(root: Path, rel: String): Path =
        inside(root, rel) ?: throw IllegalArgumentException("Not inside the folder: $rel")

    /**
     * Writes [bytes] to [target] without following a link: into a new, uniquely named file next to it,
     * then moved over [target] (a link there is replaced, not written through). The caller checks the
     * folder ([inside]).
     */
    fun writeAtomically(target: Path, bytes: ByteArray) {
        val dir = target.parent
        Files.createDirectories(dir)
        val tmp = Files.createTempFile(dir, ".${target.fileName}", ".tmp")
        try {
            Files.write(tmp, bytes)
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    fun writeAtomically(target: Path, text: String) = writeAtomically(target, text.toByteArray(StandardCharsets.UTF_8))

    /** Copies [src] over [target] the same way as [writeAtomically]. */
    fun copyAtomically(src: Path, target: Path) {
        val dir = target.parent
        Files.createDirectories(dir)
        val tmp = Files.createTempFile(dir, ".${target.fileName}", ".tmp")
        try {
            Files.copy(src, tmp, StandardCopyOption.REPLACE_EXISTING)
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(tmp)
        }
    }
}
