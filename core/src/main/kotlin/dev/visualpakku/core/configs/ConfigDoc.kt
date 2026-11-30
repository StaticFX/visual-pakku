package dev.visualpakku.core.configs

/** The formats the form editor understands; everything else is edited as text. */
enum class ConfigFormat {
    TOML, JSON, PROPERTIES, CFG, TEXT;

    companion object {
        fun of(fileName: String): ConfigFormat = when (fileName.substringAfterLast('.', "").lowercase()) {
            "toml" -> TOML
            "json", "jsonc", "json5", "mcmeta" -> JSON
            "properties" -> PROPERTIES
            "cfg" -> CFG
            else -> TEXT
        }
    }
}

enum class ValueType { BOOL, INT, FLOAT, STRING, LIST, OTHER }

/**
 * One option of a config file: where it is ([section] path + [key]), its value as written ([raw])
 * and as shown ([display]), and what the file says about it: a [comment], its [default], a range
 * ([min]..[max]) and the [allowed] values. [start]..[end] is where the value sits in the text, so
 * changing it leaves every comment, blank line and the order of the file as they were.
 */
data class ConfigEntry(
    val section: List<String>,
    val key: String,
    val raw: String,
    val type: ValueType,
    val comment: String? = null,
    val default: String? = null,
    val min: Double? = null,
    val max: Double? = null,
    val allowed: List<String>? = null,
    val start: Int,
    val end: Int,
) {
    val id: String get() = (section + key).joinToString("/")
    /** The value as a person reads it: strings without quotes and escapes. */
    val display: String get() = if (type == ValueType.STRING) unquote(raw) else raw
    /** The default differs from the current value (so "reset" means something). */
    val changedFromDefault: Boolean get() = default != null && default.trim().trim('"') != display.trim()

    companion object {
        internal fun unquote(s: String): String {
            val t = s.trim()
            if (t.length < 2 || !(t.startsWith('"') && t.endsWith('"') || t.startsWith('\'') && t.endsWith('\''))) return t
            val body = t.substring(1, t.length - 1)
            if (t.startsWith('\'')) return body
            val sb = StringBuilder(); var i = 0
            while (i < body.length) {
                val c = body[i]
                if (c == '\\' && i + 1 < body.length) {
                    val n = body[i + 1]
                    if (n == 'u' && i + 5 < body.length + 0 && body.substring(i + 2, minOf(i + 6, body.length)).matches(Regex("[0-9a-fA-F]{4}"))) {
                        sb.append(body.substring(i + 2, i + 6).toInt(16).toChar()); i += 6; continue
                    }
                    when (n) { 'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r'); 'b' -> sb.append('\b'); 'f' -> sb.append('\u000c')
                        '/' -> sb.append('/'); '"' -> sb.append('"'); '\'' -> sb.append('\''); '\\' -> sb.append('\\'); else -> { sb.append('\\'); sb.append(n) } }
                    i += 2
                } else { sb.append(c); i++ }
            }
            return sb.toString()
        }
    }
}

/**
 * Reading options out of a config file and changing one value in place. The text stays the source
 * of truth: [set] replaces exactly the characters of that value, then the file is read again.
 */
object ConfigDoc {
    fun parse(format: ConfigFormat, text: String): List<ConfigEntry> = runCatching {
        when (format) {
            ConfigFormat.TOML -> TomlReader(text).read()
            ConfigFormat.JSON -> JsonReader(text).read()
            ConfigFormat.PROPERTIES -> readProperties(text)
            ConfigFormat.CFG -> readCfg(text)
            ConfigFormat.TEXT -> emptyList()
        }
    }.getOrDefault(emptyList())

    /** [text] with [entry]'s value replaced by [value] (as shown: strings without quotes; lists as written). */
    fun set(format: ConfigFormat, text: String, entry: ConfigEntry, value: String): String =
        // the same value again (as shown) leaves the file exactly as it was, escapes and all
        if (value == (if (entry.type == ValueType.STRING) entry.display else entry.raw)) text
        else text.replaceRange(entry.start, entry.end, encode(format, entry, value))

    /** What [value] looks like written into a file of [format] for [entry]'s type. */
    fun encode(format: ConfigFormat, entry: ConfigEntry, value: String): String = when (entry.type) {
        ValueType.STRING -> when (format) {
            ConfigFormat.TOML, ConfigFormat.JSON ->
                if (entry.raw.trim().startsWith('\'')) "'$value'" else "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
            else -> value
        }
        else -> value.trim()
    }

    /** Whether [value] is acceptable for [entry]: a number where one is needed, within the range, one of the allowed values. */
    fun problem(entry: ConfigEntry, value: String): String? {
        val v = value.trim()
        return when (entry.type) {
            ValueType.BOOL -> if (v != "true" && v != "false") "true / false" else null
            ValueType.INT, ValueType.FLOAT -> {
                val n = (if (entry.type == ValueType.INT) v.toLongOrNull()?.toDouble() else v.toDoubleOrNull())
                    ?: return if (entry.type == ValueType.INT) "whole number" else "number"
                when {
                    entry.min != null && n < entry.min -> "≥ ${fmt(entry.min)}"
                    entry.max != null && n > entry.max -> "≤ ${fmt(entry.max)}"
                    else -> null
                }
            }
            else -> entry.allowed?.takeIf { it.isNotEmpty() && value !in it }?.let { "one of: " + it.joinToString(", ") }
        }
    }

    private fun fmt(d: Double) = if (d == Math.floor(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else d.toString()

    internal fun typeOf(raw: String): ValueType {
        val t = raw.trim()
        return when {
            t == "true" || t == "false" -> ValueType.BOOL
            t.startsWith('"') || t.startsWith('\'') -> ValueType.STRING
            t.startsWith('[') -> ValueType.LIST
            t.matches(Regex("[+-]?(0|[1-9][0-9_]*)")) -> ValueType.INT
            t.matches(Regex("[+-]?([0-9_]+\\.[0-9_]*|\\.[0-9]+|[0-9_]+)([eE][+-]?[0-9]+)?")) || t in setOf("inf", "+inf", "-inf", "nan") -> ValueType.FLOAT
            else -> ValueType.OTHER
        }
    }

    /**
     * Turns the comment lines above an option into its description and what they say about it:
     * NeoForge's "Default:", "Range: a ~ b" / "> a" / "< b", "Allowed Values: …"; old Forge's
     * "[range: a ~ b, default: x]" and "[default: x]"; "Min:"/"Max:".
     */
    internal fun describe(lines: List<String>): Hints {
        var default: String? = null; var min: Double? = null; var max: Double? = null; var allowed: List<String>? = null
        val text = mutableListOf<String>()
        for (l in lines.map { it.trim() }) {
            val lower = l.lowercase()
            when {
                lower.startsWith("default:") -> default = l.substringAfter(':').trim()
                lower.startsWith("range:") -> {
                    val r = l.substringAfter(':').trim()
                    when {
                        r.startsWith(">") -> min = r.removePrefix(">").trim().toDoubleOrNull()
                        r.startsWith("<") -> max = r.removePrefix("<").trim().toDoubleOrNull()
                        "~" in r -> { min = r.substringBefore('~').trim().toDoubleOrNull(); max = r.substringAfter('~').trim().toDoubleOrNull() }
                    }
                }
                lower.startsWith("allowed values:") -> allowed = l.substringAfter(':').split(',').map { it.trim() }.filter { it.isNotEmpty() }
                lower.startsWith("min:") -> min = l.substringAfter(':').trim().toDoubleOrNull()
                lower.startsWith("max:") -> max = l.substringAfter(':').trim().toDoubleOrNull()
                Regex("\\[(range: ([^,\\]]+)~([^,\\]]+), )?default: ([^\\]]*)]").containsMatchIn(l) -> {
                    val m = Regex("\\[(range: ([^,\\]]+)~([^,\\]]+), )?default: ([^\\]]*)]").find(l)!!
                    m.groupValues[2].trim().toDoubleOrNull()?.let { min = it }
                    m.groupValues[3].trim().toDoubleOrNull()?.let { max = it }
                    default = m.groupValues[4].trim()
                    l.replace(m.value, "").trim().takeIf { it.isNotEmpty() }?.let(text::add)
                }
                // separators like Create's "#." carry no words: not part of the description
                l.any { it.isLetterOrDigit() } -> text += l
            }
        }
        return Hints(text.joinToString("\n").ifBlank { null }, default, min?.takeIf { it > -1e300 && it != Int.MIN_VALUE.toDouble() && it != Long.MIN_VALUE.toDouble() },
            max?.takeIf { it < 1e300 && it != Int.MAX_VALUE.toDouble() && it != Long.MAX_VALUE.toDouble() }, allowed)
    }

    internal data class Hints(val comment: String?, val default: String?, val min: Double?, val max: Double?, val allowed: List<String>?)

    // -- properties: key=value, comments with # or ! --

    private fun readProperties(text: String): List<ConfigEntry> {
        val out = mutableListOf<ConfigEntry>()
        val pending = mutableListOf<String>()
        var pos = 0
        for (line in text.split('\n')) {
            val lineStart = pos; pos += line.length + 1
            val t = line.trim()
            when {
                t.isEmpty() -> pending.clear()
                t.startsWith('#') || t.startsWith('!') -> pending += t.drop(1)
                else -> {
                    val sep = line.indexOfFirst { it == '=' || it == ':' }.takeIf { it > 0 } ?: continue
                    val key = line.substring(0, sep).trim()
                    var vStart = sep + 1
                    while (vStart < line.length && line[vStart] == ' ') vStart++
                    val vEnd = line.trimEnd('\r', ' ').length.coerceAtLeast(vStart)
                    val raw = line.substring(vStart, vEnd)
                    val h = describe(pending.filterNot { Regex("^\\w{3} \\w{3} \\d+ .*\\d{4}$").matches(it.trim()) })
                    val type = when (typeOf(raw)) { ValueType.BOOL -> ValueType.BOOL; ValueType.INT -> ValueType.INT; ValueType.FLOAT -> ValueType.FLOAT; else -> ValueType.OTHER }
                    out += ConfigEntry(emptyList(), key, raw, if (type == ValueType.OTHER) ValueType.OTHER else type, h.comment, h.default, h.min, h.max, h.allowed,
                        lineStart + vStart, lineStart + vEnd)
                    pending.clear()
                }
            }
        }
        return out
    }

    // -- old Forge .cfg: category { B:"name"=true  I:n=5  S:s=text  S:list < … > } --

    private fun readCfg(text: String): List<ConfigEntry> {
        val out = mutableListOf<ConfigEntry>()
        val sections = ArrayDeque<String>()
        val pending = mutableListOf<String>()
        val lines = text.split('\n')
        var pos = 0
        var i = 0
        while (i < lines.size) {
            val line = lines[i]; val lineStart = pos; pos += line.length + 1; i++
            val t = line.trim()
            when {
                t.isEmpty() -> pending.clear()
                t.startsWith('#') -> pending += t.drop(1)
                t.endsWith("{") -> { sections.addLast(t.removeSuffix("{").trim().trim('"')); pending.clear() }
                t == "}" -> { sections.removeLastOrNull(); pending.clear() }
                Regex("^[BIDS]:").containsMatchIn(t) -> {
                    val kind = t[0]
                    val indent = line.indexOf(t)
                    val rest = t.substring(2)
                    val listStart = Regex("^(\"[^\"]*\"|[^=<]+?)\\s*<\\s*$").find(rest)
                    if (listStart != null) {
                        // S:list < … > over several lines: the lines in between are the value
                        val key = listStart.groupValues[1].trim().trim('"')
                        val vStart = pos
                        var vEnd = pos
                        while (i < lines.size && lines[i].trim() != ">") { pos += lines[i].length + 1; vEnd = pos - 1; i++ }
                        val raw = text.substring(vStart, vEnd.coerceAtLeast(vStart))
                        val h = describe(pending)
                        out += ConfigEntry(sections.toList(), key, raw, ValueType.LIST, h.comment, h.default, h.min, h.max, h.allowed, vStart, vEnd.coerceAtLeast(vStart))
                    } else {
                        val eq = rest.indexOf('=').takeIf { it > 0 } ?: continue
                        val key = rest.substring(0, eq).trim().trim('"')
                        val vStart = lineStart + indent + 2 + eq + 1
                        val vEnd = lineStart + line.trimEnd('\r', ' ').length
                        val raw = text.substring(vStart, vEnd.coerceAtLeast(vStart))
                        val h = describe(pending)
                        val type = when (kind) { 'B' -> ValueType.BOOL; 'I' -> ValueType.INT; 'D' -> ValueType.FLOAT; else -> ValueType.OTHER }
                        out += ConfigEntry(sections.toList(), key, raw, type, h.comment, h.default, h.min, h.max, h.allowed, vStart, vEnd.coerceAtLeast(vStart))
                    }
                    pending.clear()
                }
            }
        }
        return out
    }
}

/** TOML as mods write it: [sections], key = value, # comments above; arrays may span lines. */
private class TomlReader(private val text: String) {
    fun read(): List<ConfigEntry> {
        val out = mutableListOf<ConfigEntry>()
        var section = emptyList<String>()
        val pending = mutableListOf<String>()
        var i = 0
        while (i < text.length) {
            val lineEnd = text.indexOf('\n', i).let { if (it < 0) text.length else it }
            val line = text.substring(i, lineEnd)
            val t = line.trim()
            when {
                t.isEmpty() -> pending.clear()
                t.startsWith('#') -> pending += t.drop(1)
                t.startsWith('[') -> {
                    section = t.trim('[', ']').split('.').map { it.trim().trim('"') }
                    pending.clear()
                }
                else -> {
                    val eq = keyEnd(line)
                    if (eq > 0) {
                        val key = line.substring(0, eq).trim().trim('"', '\'')
                        var vStart = i + eq + 1
                        while (vStart < text.length && (text[vStart] == ' ' || text[vStart] == '\t')) vStart++
                        val vEnd = valueEnd(vStart)
                        val raw = text.substring(vStart, vEnd)
                        val h = ConfigDoc.describe(pending)
                        out += ConfigEntry(section, key, raw, ConfigDoc.typeOf(raw), h.comment, h.default, h.min, h.max, h.allowed, vStart, vEnd)
                        pending.clear()
                        // a value can run over several lines (arrays): continue after it
                        val next = text.indexOf('\n', vEnd).let { if (it < 0) text.length else it }
                        i = next + 1
                        continue
                    }
                }
            }
            i = lineEnd + 1
        }
        return out
    }

    /** Where the `=` after the key is (outside quotes), or -1. */
    private fun keyEnd(line: String): Int {
        var q: Char? = null
        for ((k, c) in line.withIndex()) {
            if (q != null) { if (c == q) q = null; continue }
            when (c) { '"', '\'' -> q = c; '=' -> return k; '#' -> return -1 }
        }
        return -1
    }

    /** The end of the value starting at [start]: through matching brackets and strings, before a trailing comment. */
    private fun valueEnd(start: Int): Int {
        var depth = 0; var q: Char? = null; var k = start; var lastNonSpace = start
        while (k < text.length) {
            val c = text[k]
            if (q != null) {
                if (c == '\\' && q == '"') { k += 2; lastNonSpace = k; continue }
                if (c == q) q = null
                lastNonSpace = k + 1; k++; continue
            }
            when {
                c == '"' || c == '\'' -> q = c
                c == '[' || c == '{' -> depth++
                c == ']' || c == '}' -> depth--
                c == '#' && depth == 0 -> return lastNonSpace
                c == '\n' && depth <= 0 -> return lastNonSpace
                c == '#' && depth > 0 -> { while (k < text.length && text[k] != '\n') k++; continue }
            }
            if (!c.isWhitespace()) lastNonSpace = k + 1
            k++
        }
        return lastNonSpace
    }
}

/**
 * JSON, also with // and /* */ comments (jsonc, json5-ish). Comments right before a key become its
 * description. Arrays of plain values are one option (edited as written); objects nest as sections.
 */
private class JsonReader(private val text: String) {
    private var p = 0
    private val out = mutableListOf<ConfigEntry>()
    private val comments = mutableListOf<String>()

    fun read(): List<ConfigEntry> { skip(); value(emptyList(), null); return out }

    private fun skip() {
        while (p < text.length) {
            val c = text[p]
            when {
                c.isWhitespace() || c == ',' -> p++
                text.startsWith("//", p) || c == '#' -> {
                    val e = text.indexOf('\n', p).let { if (it < 0) text.length else it }
                    comments += text.substring(p, e).trimStart('/', '#').trim(); p = e
                }
                text.startsWith("/*", p) -> {
                    val e = text.indexOf("*/", p + 2).let { if (it < 0) text.length else it + 2 }
                    comments += text.substring(p + 2, (e - 2).coerceAtLeast(p + 2)).lines().map { it.trim().trimStart('*').trim() }.filter { it.isNotEmpty() }
                    p = e
                }
                else -> return
            }
        }
    }

    /** Reads a value at p; leaves of plain values become options under [section] / [key]. */
    private fun value(section: List<String>, key: String?) {
        skip()
        if (p >= text.length) return
        when (text[p]) {
            '{' -> {
                p++
                comments.clear()
                val inner = if (key != null) section + key else section
                while (true) {
                    skip()
                    if (p >= text.length || text[p] == '}') { p++; return }
                    val before = comments.toList(); comments.clear()
                    val k = keyName()
                    skip(); if (p < text.length && (text[p] == ':' || text[p] == '=')) p++
                    comments.clear(); comments += before
                    value(inner, k)
                }
            }
            '[' -> {
                val start = p
                val end = matching(start)
                val body = text.substring(start + 1, (end - 1).coerceAtLeast(start + 1))
                if (key != null && !body.contains('{')) leaf(section, key, start, end, ValueType.LIST)
                else {
                    // objects inside: each one a section key[i]
                    p = start + 1; var idx = 0
                    while (true) {
                        skip()
                        if (p >= text.length || text[p] == ']') { p++; break }
                        value(section, "${key ?: ""}[$idx]"); idx++
                    }
                    return
                }
                p = end
            }
            else -> {
                if (key == null) { p = text.length; return }
                val start = p
                if (text[p] == '"' || text[p] == '\'') { stringEnd(); leaf(section, key, start, p, ValueType.STRING) }
                else {
                    while (p < text.length && text[p] !in ",}]\n" && !text.startsWith("//", p)) p++
                    var e = p; while (e > start && text[e - 1].isWhitespace()) e--
                    val raw = text.substring(start, e)
                    val type = ConfigDoc.typeOf(raw).let { if (it == ValueType.OTHER && raw == "null") ValueType.OTHER else it }
                    leaf(section, key, start, e, type)
                }
            }
        }
    }

    private fun leaf(section: List<String>, key: String, start: Int, end: Int, type: ValueType) {
        val h = ConfigDoc.describe(comments.toList()); comments.clear()
        out += ConfigEntry(section, key, text.substring(start, end), type, h.comment, h.default, h.min, h.max, h.allowed, start, end)
    }

    private fun keyName(): String {
        val start = p
        return if (text[p] == '"' || text[p] == '\'') { stringEnd(); ConfigEntry.unquote(text.substring(start, p)) }
        else { while (p < text.length && text[p] != ':' && !text[p].isWhitespace()) p++; text.substring(start, p) }
    }

    private fun stringEnd() {
        val q = text[p]; p++
        while (p < text.length && text[p] != q) { if (text[p] == '\\') p++; p++ }
        p++
    }

    private fun matching(open: Int): Int {
        var depth = 0; var k = open; var q: Char? = null
        while (k < text.length) {
            val c = text[k]
            if (q != null) { if (c == '\\') k++ else if (c == q) q = null; k++; continue }
            when (c) { '"', '\'' -> q = c; '[', '{' -> depth++; ']', '}' -> { depth--; if (depth == 0) return k + 1 } }
            k++
        }
        return text.length
    }
}
