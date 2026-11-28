package dev.visualpakku.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.launchers.LauncherControl
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import org.jetbrains.skia.Image as SkiaImage

/**
 * The real app icons of the installed launchers, as the OS shows them: read from the app bundle's
 * .icns on macOS (its large sizes are plain PNGs), from the executable on Windows. Null if not found.
 */
object LauncherIcons {
    private val cache = ConcurrentHashMap<LauncherKind, Optional>()
    private class Optional(val image: ImageBitmap?)

    fun of(control: LauncherControl, kind: LauncherKind): ImageBitmap? =
        cache.getOrPut(kind) { Optional(runCatching { load(control, kind) }.getOrNull()) }.image

    private fun load(control: LauncherControl, kind: LauncherKind): ImageBitmap? {
        val exe = control.executable(kind) ?: return null
        val os = System.getProperty("os.name").lowercase()
        return when {
            os.contains("mac") -> {
                val resources = exe.parent.parent.resolve("Resources")
                val icns = resources.listDirectoryEntries().filter { it.extension == "icns" }
                    .sortedByDescending { if (it.fileName.toString().startsWith("AppIcon") || it.fileName.toString().contains(kind.displayName.substringBefore(' '), true)) 1 else 0 }
                    .firstOrNull() ?: return null
                largestPng(icns)?.let { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() }
            }
            os.contains("win") -> {
                val icon = javax.swing.filechooser.FileSystemView.getFileSystemView().getSystemIcon(exe.toFile(), 64, 64) ?: return null
                val img = java.awt.image.BufferedImage(icon.iconWidth, icon.iconHeight, java.awt.image.BufferedImage.TYPE_INT_ARGB)
                img.createGraphics().also { icon.paintIcon(null, it, 0, 0); it.dispose() }
                img.toComposeImageBitmap()
            }
            else -> null
        }
    }

    /** The biggest PNG-encoded entry (ic08/ic09/ic10/…) of an .icns file. */
    fun largestPng(icns: Path): ByteArray? {
        if (!icns.isRegularFile()) return null
        val buf = ByteBuffer.wrap(Files.readAllBytes(icns))
        if (buf.remaining() < 8 || buf.int != 0x69636e73) return null // "icns"
        buf.int
        var best: ByteArray? = null
        while (buf.remaining() >= 8) {
            buf.int // type
            val len = buf.int
            if (len < 8 || len - 8 > buf.remaining()) break
            val data = ByteArray(len - 8).also { buf.get(it) }
            val isPng = data.size > 8 && data[0] == 0x89.toByte() && data[1] == 'P'.code.toByte()
            if (isPng && (best == null || data.size > best.size)) best = data
        }
        return best
    }
}
