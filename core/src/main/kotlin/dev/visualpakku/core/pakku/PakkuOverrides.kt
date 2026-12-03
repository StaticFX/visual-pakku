package dev.visualpakku.core.pakku

import java.nio.file.Files
import java.nio.file.Path

/** Which of pakku.json's override lists a folder belongs to. */
@kotlinx.serialization.Serializable
enum class OverrideScope(val key: String) {
    @kotlinx.serialization.SerialName("common") COMMON("overrides"),
    @kotlinx.serialization.SerialName("client") CLIENT("client_overrides"),
    @kotlinx.serialization.SerialName("server") SERVER("server_overrides"),
}

/**
 * Makes sure pakku.json lists a folder (or file) among its overrides, so exports and instance syncs
 * carry it. Edits the text in place, only adding the entry, so the rest of the file (order,
 * indentation, other keys) stays exactly as it was and the review shows a one-line change.
 */
object PakkuOverrides {
    fun ensure(packDir: Path, entry: String, scope: OverrideScope = OverrideScope.COMMON) {
        val f = packDir.resolve("pakku.json")
        if (!Files.exists(f)) return
        val text = Files.readString(f)
        val updated = withEntry(text, entry, scope) ?: return
        Files.writeString(f, updated)
    }

    /** Takes [entry] off every override list (a file the pack no longer has). */
    fun remove(packDir: Path, entry: String) {
        val f = packDir.resolve("pakku.json")
        if (!Files.exists(f)) return
        withoutEntry(Files.readString(f), entry)?.let { Files.writeString(f, it) }
    }

    /** The text without [entry] in any list; null when it isn't listed. Removes just that line (and its comma). */
    fun withoutEntry(text: String, entry: String): String? {
        val quoted = Regex.escape(kotlinx.serialization.json.JsonPrimitive(entry).toString())
        // the entry with the comma before it (not the first in the list), or with the one after it
        val before = Regex(",\\s*$quoted(?=\\s*[,\\]])")
        val after = Regex("$quoted\\s*,\\s*")
        val alone = Regex("\\s*$quoted\\s*(?=\\])")
        return when {
            before.containsMatchIn(text) -> before.replaceFirst(text, "")
            after.containsMatchIn(text) -> after.replaceFirst(text, "")
            alone.containsMatchIn(text) -> alone.replaceFirst(text, "")
            else -> null
        }
    }

    /** The text with [entry] added to [scope]'s list, or null when it's already there (or the text can't be read). */
    fun withEntry(text: String, entry: String, scope: OverrideScope): String? {
        val root = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject }.getOrNull() ?: return null
        val list = (root[scope.key] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
        if (list != null && entry in list) return null
        val quoted = kotlinx.serialization.json.JsonPrimitive(entry).toString()
        val indent = Regex("\n([ \t]+)\"").find(text)?.groupValues?.get(1) ?: "    "
        if (list != null) {
            // the list exists: add the entry before its closing bracket
            val open = Regex("\"${Regex.escape(scope.key)}\"\\s*:\\s*\\[").find(text) ?: return null
            val close = text.indexOf(']', open.range.last)
            if (close < 0) return null
            val inside = text.substring(open.range.last + 1, close)
            return if (inside.isBlank()) text.substring(0, open.range.last + 1) + "\n$indent$indent$quoted\n$indent" + text.substring(close)
            else {
                val lastItemEnd = open.range.last + 1 + inside.trimEnd().length
                text.substring(0, lastItemEnd) + ",\n$indent$indent$quoted" + text.substring(lastItemEnd)
            }
        }
        // no such list yet: a new key at the end of the object
        val end = text.trimEnd().lastIndexOf('}')
        if (end < 0) return null
        val body = text.substring(0, end).trimEnd()
        val comma = if (body.endsWith("{")) "" else ","
        return body + "$comma\n$indent\"${scope.key}\": [\n$indent$indent$quoted\n$indent]\n" + text.substring(end)
    }
}
