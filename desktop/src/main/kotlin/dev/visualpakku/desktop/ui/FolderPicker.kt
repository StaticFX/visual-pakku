package dev.visualpakku.desktop.ui

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.Path
import javax.swing.JFileChooser
import javax.swing.UIManager

/** Native-ish folder chooser. Must be called on the UI thread; blocks until the dialog closes. */
object FolderPicker {
    private val isMac = System.getProperty("os.name").lowercase().contains("mac")

    fun pick(title: String, parent: Frame? = null, initial: Path? = null): Path? =
        if (isMac) pickMac(title, parent, initial) else pickSwing(title, initial)

    private fun pickMac(title: String, parent: Frame?, initial: Path?): Path? {
        System.setProperty("apple.awt.fileDialogForDirectories", "true")
        try {
            val dialog = FileDialog(parent, title, FileDialog.LOAD)
            initial?.let { dialog.directory = it.toString() }
            dialog.isVisible = true
            val dir = dialog.directory ?: return null
            val file = dialog.file ?: return null
            return File(dir, file).toPath()
        } finally {
            System.setProperty("apple.awt.fileDialogForDirectories", "false")
        }
    }

    /** Picks a single file, optionally restricted to [extensions] (without dot). */
    fun pickFile(title: String, parent: Frame? = null, extensions: Set<String> = emptySet()): Path? {
        val dialog = FileDialog(parent, title, FileDialog.LOAD)
        if (extensions.isNotEmpty()) {
            dialog.setFilenameFilter { _, name -> extensions.any { name.lowercase().endsWith(".$it") } }
            if (!isMac) dialog.file = extensions.joinToString(";") { "*.$it" } // Windows ignores FilenameFilter
        }
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(dir, file).toPath()
    }

    private fun pickSwing(title: String, initial: Path?): Path? {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        val chooser = JFileChooser(initial?.toFile()).apply {
            dialogTitle = title
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isAcceptAllFileFilterUsed = false
        }
        return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.toPath() else null
    }
}
