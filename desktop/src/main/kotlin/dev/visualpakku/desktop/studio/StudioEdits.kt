package dev.visualpakku.desktop.studio

import dev.visualpakku.core.local.SafePaths
import java.nio.file.LinkOption
import androidx.compose.runtime.mutableStateListOf
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.pakku.PakkuOverrides
import java.nio.file.Files
import java.nio.file.Path

/** One edit written into a Studio project, with what the files said before (for undo). */
class StudioEdit(val label: String, val at: Long, val before: Map<String, String?>)

/**
 * In Studio, module edits go straight into the project's files (it's a working copy under git,
 * nothing reaches players before a release). Each edit can be undone, newest first.
 */
class StudioEdits(private val dir: Path) {
    /** Newest last. */
    val history = mutableStateListOf<StudioEdit>()

    /** Writes [change]'s files and pakku.json entries; remembers the previous contents. */
    fun apply(change: Change.EditFiles) {
        val touched = change.files.keys + if (change.overrides.isNotEmpty() || change.dropOverrides.isNotEmpty()) setOf("pakku.json") else emptySet()
        val before = touched.associateWith { read(it) }
        for ((rel, text) in change.files) write(rel, text)
        change.dropOverrides.forEach { PakkuOverrides.remove(dir, it) }
        change.overrides.forEach { (entry, scope) -> PakkuOverrides.ensure(dir, entry, scope) }
        // nothing actually changed (e.g. the same value again): no undo step
        if (touched.any { read(it) != before[it] }) {
            // edits of the same thing in a row are one step (typing a value is one edit, not one per key)
            val last = history.lastOrNull()
            if (last != null && last.label == change.label && System.currentTimeMillis() - last.at < 4000 && last.before.keys.containsAll(before.keys))
                history[history.lastIndex] = StudioEdit(change.label, System.currentTimeMillis(), last.before)
            else history += StudioEdit(change.label, System.currentTimeMillis(), before)
            if (history.size > 50) history.removeAt(0)
        }
    }

    /** Puts the files of the newest edit back as they were; returns its label. */
    fun undo(): String? {
        val e = history.removeLastOrNull() ?: return null
        e.before.forEach { (rel, text) -> write(rel, text) }
        return e.label
    }

    /** Inside the project for real: a cloned project can contain links that lead anywhere. */
    private fun target(rel: String): Path? = SafePaths.inside(dir, rel)?.takeIf { !SafePaths.touchesGit(rel) }
    private fun read(rel: String): String? = target(rel)?.takeIf { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }?.let { Files.readString(it) }
    private fun write(rel: String, text: String?) {
        val f = target(rel) ?: return
        if (text == null) Files.deleteIfExists(f) else SafePaths.writeAtomically(f, text)
    }
}
