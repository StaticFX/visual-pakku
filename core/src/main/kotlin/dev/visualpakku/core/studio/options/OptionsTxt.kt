package dev.visualpakku.core.studio.options

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Minecraft's options.txt as lines `name:value`, in their order. Unknown lines stay exactly as they
 * were, so writing it back changes only what was edited. The `version:` line (the data version)
 * must never be dropped: without it the game replaces the whole file with its defaults.
 */
class OptionsTxt private constructor(private val lines: MutableList<String>, private val trailingNewline: Boolean) {
    /** name → value, in file order (the first if a name repeats). */
    val values: Map<String, String> get() = lines.mapNotNull(::split).distinctBy { it.first }.toMap()

    operator fun get(name: String): String? = lines.firstNotNullOfOrNull { l -> split(l)?.takeIf { it.first == name }?.second }

    /** Sets [name] to [value] in place, or adds it at the end. */
    operator fun set(name: String, value: String) {
        val i = lines.indexOfFirst { split(it)?.first == name }
        if (i >= 0) lines[i] = "$name:$value" else lines += "$name:$value"
    }

    fun remove(name: String) { lines.removeAll { split(it)?.first == name } }

    /** Keybinds: action (e.g. "key.jump") → key (e.g. "key.keyboard.space"), modifiers dropped. */
    val keybinds: Map<String, String> get() = values.filterKeys { it.startsWith("key_") }.map { (k, v) -> k.removePrefix("key_") to v.substringBefore(':') }.toMap()

    fun setKeybind(action: String, key: String) {
        val old = get("key_$action")
        // keep a Forge/NeoForge modifier (":SHIFT") that was written after the key
        val modifier = old?.substringAfter(':', "")?.takeIf { it.isNotEmpty() }
        set("key_$action", if (modifier != null) "$key:$modifier" else key)
    }

    /** The enabled resource packs in order ("vanilla", "file/My Pack.zip", …). */
    var resourcePacks: List<String>
        get() = get("resourcePacks")?.let { runCatching { (Json.parseToJsonElement(it) as JsonArray).map { e -> e.jsonPrimitive.content } }.getOrNull() }.orEmpty()
        set(value) { set("resourcePacks", JsonArray(value.map(::JsonPrimitive)).toString()) }

    val version: String? get() = get("version")

    fun text(): String = lines.joinToString("\n") + if (trailingNewline) "\n" else ""

    fun copy() = OptionsTxt(lines.toMutableList(), trailingNewline)

    /** A copy with only the keybinds, or only everything else (Default Options keeps them in two files). */
    fun onlyKeybinds() = OptionsTxt(lines.filter { split(it)?.first?.startsWith("key_") == true }.toMutableList(), true)
    fun withoutKeybinds() = OptionsTxt(lines.filterNot { split(it)?.first?.startsWith("key_") == true }.toMutableList(), trailingNewline)

    companion object {
        fun parse(text: String): OptionsTxt {
            val trailing = text.endsWith("\n")
            val body = if (trailing) text.dropLast(1) else text
            return OptionsTxt(if (body.isEmpty()) mutableListOf() else body.split("\n").map { it.removeSuffix("\r") }.toMutableList(), trailing || text.isEmpty())
        }

        private fun split(line: String): Pair<String, String>? {
            val i = line.indexOf(':')
            if (i <= 0) return null
            return line.substring(0, i) to line.substring(i + 1)
        }
    }
}

/** Two or more actions on the same key. A "possible" conflict: mods may use keys only in some screens. */
data class KeyConflict(val key: String, val actions: List<String>)

object Keybinds {
    const val UNBOUND = "key.keyboard.unknown"

    fun conflicts(binds: Map<String, String>): List<KeyConflict> =
        binds.filterValues { it != UNBOUND && it.isNotBlank() }.entries.groupBy({ it.value }, { it.key })
            .filterValues { it.size > 1 }.map { (k, a) -> KeyConflict(k, a.sorted()) }.sortedBy { it.key }

    /** "key.keyboard.left.shift" → "Left Shift", "key.mouse.left" → "Left Click". */
    fun keyLabel(key: String): String = when {
        key == UNBOUND -> "—"
        key.startsWith("key.mouse.") -> when (val b = key.removePrefix("key.mouse.")) {
            "left" -> "Left Click"; "right" -> "Right Click"; "middle" -> "Middle Click"; else -> "Mouse $b"
        }
        key.startsWith("key.keyboard.") -> key.removePrefix("key.keyboard.").split('.').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        else -> key
    }

    /** "key.jump" → "Jump", "key.mymod.open_menu" → "Mymod: Open Menu". */
    fun actionLabel(action: String): String {
        val parts = action.removePrefix("key.").split('.')
        val name = parts.last().replace('_', ' ').split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        return if (parts.size > 1) parts.dropLast(1).joinToString(".").replaceFirstChar(Char::uppercase) + ": " + name else name
    }
}
