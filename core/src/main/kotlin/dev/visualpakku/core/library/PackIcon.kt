package dev.visualpakku.core.library

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteIfExists
import kotlin.io.path.isRegularFile

/**
 * A pack's own picture, stored inside the pack (`.visualpakku/icon.png`) so it travels with git.
 * Pakku doesn't export that folder, so it never ends up in modpack files.
 */
object PackIcon {
    const val RELATIVE = ".visualpakku/icon.png"
    private val allowed = setOf("png", "jpg", "jpeg", "gif", "webp")

    fun of(packDir: Path): Path? = packDir.resolve(RELATIVE).takeIf { it.isRegularFile() }

    fun isSupported(file: Path) = file.fileName.toString().substringAfterLast('.', "").lowercase() in allowed

    /** Copies [image] into the pack. The original format is kept; the name stays icon.png for a stable path. */
    fun set(packDir: Path, image: Path): Path {
        require(isSupported(image)) { "Unsupported image: $image" }
        val target = packDir.resolve(RELATIVE)
        target.parent.createDirectories()
        Files.copy(image, target, StandardCopyOption.REPLACE_EXISTING)
        return target
    }

    fun remove(packDir: Path) { packDir.resolve(RELATIVE).deleteIfExists() }
}
