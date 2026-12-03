package dev.visualpakku.core.studio.snbt

/*
 * SNBT as FTB Library writes it (FTB Quests' files): compounds and lists, newline- or comma-separated,
 * bare or quoted keys, typed numbers (1b, 2s, 3L, 0.5f, 1.5d), quoted strings, # and // comments.
 *
 * Every node remembers where it is in the text ([start] until [end]). Edits are made as text patches
 * at those places, so everything not edited stays exactly as it was: comments, order, inline item
 * compounds, the author's formatting. Only new nodes are written, in FTB's canonical style ([SnbtWriter]).
 */

sealed class SNode {
    abstract val start: Int
    abstract val end: Int
}

data class SEntry(val key: String, val keyStart: Int, val value: SNode)

data class SCompound(val entries: List<SEntry>, override val start: Int, override val end: Int) : SNode() {
    operator fun get(key: String): SNode? = entries.firstOrNull { it.key == key }?.value
    fun string(key: String): String? = (get(key) as? SString)?.value
    fun number(key: String): Double? = (get(key) as? SNumber)?.value
    fun compound(key: String): SCompound? = get(key) as? SCompound
    fun list(key: String): SList? = get(key) as? SList
    fun bool(key: String): Boolean? = (get(key) as? SBool)?.value
}

data class SList(val items: List<SNode>, val prefix: String?, override val start: Int, override val end: Int) : SNode()
data class SString(val value: String, override val start: Int, override val end: Int) : SNode()
/** [raw] as written, e.g. "1.5d"; [suffix] the type letter, lower-cased, or null for a plain int / double. */
data class SNumber(val value: Double, val raw: String, val suffix: Char?, override val start: Int, override val end: Int) : SNode()
data class SBool(val value: Boolean, override val start: Int, override val end: Int) : SNode()
/** A bare word that isn't a number or boolean (e.g. null). */
data class SWord(val word: String, override val start: Int, override val end: Int) : SNode()

class SnbtException(message: String) : Exception(message)

object Snbt {
    fun parse(text: String): SNode = Parser(text).run { val v = value(); skip(); v }

    /** [text] with each patch (start, end, replacement) applied; patches must not overlap. */
    fun patch(text: String, patches: List<Triple<Int, Int, String>>): String {
        val sb = StringBuilder(text)
        for ((s, e, r) in patches.sortedByDescending { it.first }) sb.replace(s, e, r)
        return sb.toString()
    }

    private class Parser(val t: String) {
        var p = 0

        fun skip() {
            while (p < t.length) {
                val c = t[p]
                when {
                    c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == ',' -> p++
                    c == '#' || t.startsWith("//", p) -> { while (p < t.length && t[p] != '\n') p++ }
                    else -> return
                }
            }
        }

        fun value(): SNode {
            skip()
            if (p >= t.length) throw SnbtException("Unexpected end at $p")
            return when (t[p]) {
                '{' -> compound()
                '[' -> list()
                '"', '\'' -> string().let { (v, s) -> SString(v, s, p) }
                else -> word()
            }
        }

        fun compound(): SCompound {
            val s = p; p++
            val entries = mutableListOf<SEntry>()
            while (true) {
                skip()
                if (p >= t.length) throw SnbtException("Unclosed { at $s")
                if (t[p] == '}') { p++; return SCompound(entries, s, p) }
                val ks = p
                val key = if (t[p] == '"' || t[p] == '\'') string().first else bare()
                skip()
                if (p >= t.length || t[p] != ':') throw SnbtException("Expected : after key \"$key\" at $p")
                p++
                entries += SEntry(key, ks, value())
            }
        }

        fun list(): SList {
            val s = p; p++
            var prefix: String? = null
            // typed arrays: [I; 1, 2], [L; …], [B; …]
            if (p + 1 < t.length && t[p + 1] == ';' && t[p] in "ILB") { prefix = t[p].toString(); p += 2 }
            val items = mutableListOf<SNode>()
            while (true) {
                skip()
                if (p >= t.length) throw SnbtException("Unclosed [ at $s")
                if (t[p] == ']') { p++; return SList(items, prefix, s, p) }
                items += value()
            }
        }

        fun string(): Pair<String, Int> {
            val s = p
            val q = t[p++]
            val sb = StringBuilder()
            while (true) {
                if (p >= t.length) throw SnbtException("Unclosed string at $s")
                val c = t[p++]
                when {
                    c == '\\' && p < t.length -> {
                        when (val e = t[p++]) {
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'u' -> { sb.append(t.substring(p, p + 4).toInt(16).toChar()); p += 4 }
                            else -> sb.append(e)
                        }
                    }
                    c == q -> return sb.toString() to s
                    else -> sb.append(c)
                }
            }
        }

        private fun isBare(c: Char) = c.isLetterOrDigit() || c in "._-+∞"

        fun bare(): String {
            val s = p
            while (p < t.length && isBare(t[p])) p++
            if (p == s) throw SnbtException("Unexpected '${t[p]}' at $p")
            return t.substring(s, p)
        }

        fun word(): SNode {
            val s = p
            val w = bare()
            return when {
                w == "true" -> SBool(true, s, p)
                w == "false" -> SBool(false, s, p)
                NUMBER.matches(w) -> {
                    val last = w.last()
                    val suffix = last.lowercaseChar().takeIf { it in "bslfd" && !last.isDigit() }
                    SNumber((if (suffix != null) w.dropLast(1) else w).toDouble(), w, suffix, s, p)
                }
                else -> SWord(w, s, p)
            }
        }

        companion object {
            val NUMBER = Regex("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?[bBsSlLfFdD]?")
        }
    }
}

/** New nodes in FTB Library's canonical style: tabs, one entry per line, no commas, keys sorted, strings quoted. */
object SnbtWriter {
    sealed interface V
    data class Str(val v: String) : V
    data class Num(val raw: String) : V
    data class Bool(val v: Boolean) : V
    data class Obj(val entries: Map<String, V>) : V
    data class Arr(val items: List<V>) : V

    fun write(v: V, indent: Int): String = when (v) {
        is Str -> quote(v.v)
        is Num -> v.raw
        is Bool -> v.v.toString()
        is Obj -> if (v.entries.isEmpty()) "{ }" else buildString {
            append("{\n")
            v.entries.toSortedMap().forEach { (k, x) -> append("\t".repeat(indent + 1)).append(key(k)).append(": ").append(write(x, indent + 1)).append("\n") }
            append("\t".repeat(indent)).append("}")
        }
        is Arr -> when {
            v.items.isEmpty() -> "[ ]"
            v.items.size == 1 && v.items[0] !is Obj -> "[${write(v.items[0], indent)}]"
            // a list of one compound: [{ … }] like FTB writes tasks and rewards
            v.items.size == 1 -> "[" + write(v.items[0], indent) + "]"
            else -> buildString {
                append("[\n")
                v.items.forEach { append("\t".repeat(indent + 1)).append(write(it, indent + 1)).append("\n") }
                append("\t".repeat(indent)).append("]")
            }
        }
    }

    fun key(k: String) = if (k.isNotEmpty() && k.all { it.isLetterOrDigit() || it in "._-+∞" }) k else quote(k)

    fun quote(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
}
