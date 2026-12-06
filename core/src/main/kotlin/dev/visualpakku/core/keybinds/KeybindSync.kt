package dev.visualpakku.core.keybinds

import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.local.SafePaths
import dev.visualpakku.core.studio.options.Keybinds
import dev.visualpakku.core.studio.options.OptionsTxt
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import kotlin.io.path.createDirectories

/**
 * The user's keybinds in a launcher instance's options.txt. Only `key_*` lines change; everything else
 * in the file stays exactly as it was.
 *
 * Values are options.txt values: a key ("key.keyboard.g", "key.mouse.4"), on Forge/NeoForge optionally
 * followed by a modifier ("key.keyboard.g:SHIFT"). A modifier is only written where the instance's own
 * line already carries one, or on Forge/NeoForge: vanilla and Fabric would read "key:SHIFT" as an
 * unknown key and leave the action unbound.
 *
 * Binds for actions the instance doesn't have (a mod it doesn't use) are written too: when that mod
 * is added later, it starts with the user's key. The game drops such lines when it saves its options,
 * which does no harm.
 */
object KeybindSync {
    const val OPTIONS = "options.txt"

    data class Change(val action: String, val from: String?, val to: String)

    data class Report(
        /** Actions the instance has whose key changed. */
        val changed: List<Change> = emptyList(),
        /** Binds for actions the instance doesn't have (yet). */
        val added: List<String> = emptyList(),
        /** Already set as wanted. */
        val unchanged: Int = 0,
        /** Keys that now do two things, among the actions the instance has, where one of them was set here. */
        val conflicts: List<dev.visualpakku.core.studio.options.KeyConflict> = emptyList(),
        /** Why nothing was written. */
        val skipped: String? = null,
    ) {
        val wrote: Boolean get() = skipped == null && (changed.isNotEmpty() || added.isNotEmpty())
    }

    /** The result of merging: the new file text (null when nothing needs writing) and what it does. */
    data class Merge(val text: String?, val report: Report)

    /** "key.keyboard.g:SHIFT" -> ("key.keyboard.g", "SHIFT"); "NONE" counts as no modifier. */
    fun split(value: String): Pair<String, String?> {
        val key = value.substringBefore(':')
        val mod = value.substringAfter(':', "").takeIf { it.isNotEmpty() && !it.equals("NONE", ignoreCase = true) }
        return key to mod
    }

    /** Options from before Minecraft 1.13 store keys as numbers (key_key.jump:57). */
    private fun isLegacy(options: OptionsTxt) = options.values.any { (k, v) -> k.startsWith("key_") && v.substringBefore(':').trim().toIntOrNull() != null }

    private fun modifierLoader(loader: String?) = loader?.lowercase() in setOf("forge", "neoforge")

    /** What to write for [value] when the instance's line is [old]. */
    internal fun valueFor(value: String, old: String?, loader: String?): String {
        val (key, mod) = split(value)
        return when {
            // the instance writes modifiers itself: keep that format
            old != null && old.contains(':') -> "$key:${mod ?: "NONE"}"
            old == null && mod != null && modifierLoader(loader) -> "$key:$mod"
            else -> key
        }
    }

    /** Merges [binds] into the options.txt text [current] (null: there's no file yet). */
    fun merge(current: String?, binds: Map<String, String>, loader: String?): Merge {
        if (binds.isEmpty()) return Merge(null, Report())
        if (current == null) return Merge(null, Report(skipped = tr(
            "The instance has no options.txt yet. Start the game from it once, then apply again.",
            "Die Instanz hat noch keine options.txt. Starte das Spiel einmal daraus, dann erneut anwenden.")))
        val options = OptionsTxt.parse(current)
        if (isLegacy(options)) return Merge(null, Report(skipped = tr(
            "This instance uses a Minecraft version before 1.13, which stores keys differently. Its keys weren't changed.",
            "Diese Instanz nutzt eine Minecraft-Version vor 1.13, die Tasten anders speichert. Ihre Tasten wurden nicht geändert.")))
        val had = options.keybinds.keys
        val changed = mutableListOf<Change>()
        val added = mutableListOf<String>()
        var unchanged = 0
        for ((action, value) in binds.toSortedMap()) {
            if (action.isBlank() || action.contains('\n') || value.isBlank() || value.contains('\n')) continue
            val old = options["key_$action"]
            val next = valueFor(value, old, loader)
            when {
                old == next -> unchanged++
                old == null -> { options["key_$action"] = next; added += action }
                else -> { options["key_$action"] = next; changed += Change(action, old, next) }
            }
        }
        val conflicts = Keybinds.conflicts(options.keybinds.filterKeys { it in had }).filter { c -> c.actions.any { it in binds } }
        val text = if (changed.isEmpty() && added.isEmpty()) null else options.text()
        return Merge(text, Report(changed, added, unchanged, conflicts))
    }

    /** The keybinds of an instance (raw values, with modifiers), or null without options.txt or in the old number format. */
    fun read(gameDir: Path): Map<String, String>? {
        val file = SafePaths.inside(gameDir, OPTIONS)?.takeIf { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) } ?: return null
        val options = runCatching { OptionsTxt.parse(Files.readString(file)) }.getOrNull() ?: return null
        if (isLegacy(options)) return null
        return options.values.filterKeys { it.startsWith("key_") }.mapKeys { it.key.removePrefix("key_") }
    }

    private fun currentText(gameDir: Path): String? {
        val file = SafePaths.require(gameDir, OPTIONS)
        return if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) Files.readString(file) else null
    }

    /** What [apply] would do, without writing anything. */
    fun preview(gameDir: Path, binds: Map<String, String>, loader: String?): Report = merge(currentText(gameDir), binds, loader).report

    /**
     * Writes [binds] into [gameDir]'s options.txt. The old file is copied to [backupDir] first, unless
     * a copy is already there (several changes into one backup folder keep the oldest). The caller
     * makes sure the game isn't running (it rewrites options.txt when it closes).
     */
    fun apply(gameDir: Path, binds: Map<String, String>, loader: String?, backupDir: Path): Report {
        if (binds.isEmpty()) return Report()
        val file = SafePaths.require(gameDir, OPTIONS)
        val merge = merge(currentText(gameDir), binds, loader)
        val text = merge.text ?: return merge.report
        val backup = SafePaths.require(backupDir, OPTIONS)
        if (!Files.exists(backup, LinkOption.NOFOLLOW_LINKS)) {
            backup.parent.createDirectories()
            Files.copy(file, backup, LinkOption.NOFOLLOW_LINKS)
        }
        SafePaths.writeAtomically(file, text)
        return merge.report
    }
}
