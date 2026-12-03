package dev.visualpakku.core.studio.ftbquests

import dev.visualpakku.core.studio.snbt.*

data class QuestTask(val id: String, val type: String, val item: String?, val count: Long?)
data class QuestReward(val id: String, val type: String, val item: String?, val count: Long?)

data class Quest(
    val id: String,
    val chapterId: String,
    val x: Double,
    val y: Double,
    val title: String?,
    val subtitle: String?,
    val dependencies: List<String>,
    val tasks: List<QuestTask>,
    val rewards: List<QuestReward>,
    val shape: String?,
    val size: Double?,
    val icon: String?,
    val optional: Boolean,
) {
    /** What to show when the quest has no title: its first item task. */
    val label: String get() = title?.takeIf { it.isNotBlank() }?.let(::stripFormatting) ?: tasks.firstOrNull()?.item ?: id
}

data class Chapter(val id: String, val file: String, val filename: String, val title: String?, val order: Int, val group: String?, val icon: String?, val quests: List<Quest>) {
    val label: String get() = title?.takeIf { it.isNotBlank() }?.let(::stripFormatting)?.trim() ?: filename
}

/** "&aOverworld" → "Overworld" (Minecraft's &-colour codes). */
fun stripFormatting(s: String) = s.replace(Regex("[&§][0-9a-fk-orA-FK-OR]"), "")

/**
 * An FTB Quests book (`config/ftbquests/quests`), read from the pack's files. Titles live either in
 * `lang/en_us.snbt` (1.21) or on the objects themselves (1.20); edits keep to the layout the pack has.
 */
class QuestBook private constructor(
    /** Pack-relative path → text, for every file read. */
    val files: Map<String, String>,
    val chapters: List<Chapter>,
    /** Pack-relative path of the lang file the titles are in, or null when they're inline. */
    val langFile: String?,
    private val lang: Map<String, String>,
) {
    val quests: List<Quest> get() = chapters.flatMap { it.quests }
    fun quest(id: String) = quests.firstOrNull { it.id == id }
    val allIds: Set<String> get() = quests.flatMap { q -> listOf(q.id) + q.tasks.map { it.id } + q.rewards.map { it.id } }.toSet() + chapters.map { it.id }

    companion object {
        const val DIR = "config/ftbquests/quests"

        /**
         * Reads the book from [list] (every pack-relative path under [DIR]) and [read] (a file's text).
         * Null when the pack has no quest book.
         */
        fun read(list: List<String>, read: (String) -> String?): QuestBook? {
            val files = list.filter { it.startsWith("$DIR/") && it.endsWith(".snbt") }.mapNotNull { p -> read(p)?.let { p to it } }.toMap()
            if (files.isEmpty()) return null
            val langFile = files.keys.firstOrNull { it == "$DIR/lang/en_us.snbt" } ?: files.keys.firstOrNull { it.startsWith("$DIR/lang/") }
            val lang = langFile?.let { f -> (runCatching { Snbt.parse(files.getValue(f)) }.getOrNull() as? SCompound)?.entries?.mapNotNull { e ->
                when (val v = e.value) { is SString -> e.key to v.value; is SList -> e.key to v.items.filterIsInstance<SString>().joinToString("\n") { it.value }; else -> null }
            }?.toMap() }.orEmpty()
            val chapters = files.filterKeys { it.startsWith("$DIR/chapters/") }.mapNotNull { (path, text) ->
                val root = runCatching { Snbt.parse(text) }.getOrNull() as? SCompound ?: return@mapNotNull null
                val id = root.string("id") ?: return@mapNotNull null
                Chapter(
                    id = id, file = path, filename = root.string("filename") ?: path.substringAfterLast('/').removeSuffix(".snbt"),
                    title = lang["chapter.$id.title"] ?: root.string("title"), order = root.number("order_index")?.toInt() ?: 0,
                    group = root.string("group")?.takeIf { it.isNotBlank() }, icon = itemOf(root["icon"]),
                    quests = root.list("quests")?.items.orEmpty().filterIsInstance<SCompound>().mapNotNull { q -> quest(q, id, lang) },
                )
            }.sortedWith(compareBy({ it.order }, { it.label }))
            return QuestBook(files, chapters, langFile, lang)
        }

        private fun quest(q: SCompound, chapter: String, lang: Map<String, String>): Quest? {
            val id = q.string("id") ?: return null
            return Quest(
                id = id, chapterId = chapter, x = q.number("x") ?: 0.0, y = q.number("y") ?: 0.0,
                title = lang["quest.$id.title"] ?: q.string("title"),
                subtitle = lang["quest.$id.quest_subtitle"] ?: q.string("subtitle"),
                dependencies = q.list("dependencies")?.items.orEmpty().filterIsInstance<SString>().map { it.value },
                tasks = q.list("tasks")?.items.orEmpty().filterIsInstance<SCompound>().map { t ->
                    QuestTask(t.string("id") ?: "", t.string("type")?.substringAfter(':') ?: "?", itemOf(t["item"]), countOf(t["item"], t)) },
                rewards = q.list("rewards")?.items.orEmpty().filterIsInstance<SCompound>().map { r ->
                    QuestReward(r.string("id") ?: "", r.string("type")?.substringAfter(':') ?: "?", itemOf(r["item"]), countOf(r["item"], r)) },
                shape = q.string("shape"), size = q.number("size"), icon = itemOf(q["icon"]), optional = q.bool("optional") == true,
            )
        }

        /** An item is a plain id string or a compound with "id" (and count, components…). */
        fun itemOf(n: SNode?): String? = when (n) { is SString -> n.value.substringBefore('{').trim(); is SCompound -> n.string("id"); else -> null }
        private fun countOf(item: SNode?, owner: SCompound): Long? = ((item as? SCompound)?.number("count") ?: owner.number("count"))?.toLong()

        /** A new object id like FTB's: 16 upper-case hex digits, not zero, not taken. */
        fun newId(taken: Set<String>, random: java.util.Random = java.util.Random()): String {
            while (true) {
                val id = "%016X".format(random.nextLong())
                if (id != "0000000000000000" && id !in taken) return id
            }
        }
    }

    // -- edits: each returns the changed files (pack-relative path → new text) --

    private fun root(path: String) = Snbt.parse(files.getValue(path)) as SCompound
    private fun chapterFile(questId: String) = chapters.first { c -> c.quests.any { it.id == questId } }.file
    private fun questNode(root: SCompound, id: String) = root.list("quests")!!.items.filterIsInstance<SCompound>().first { it.string("id") == id }

    /** The quest at a new place on its chapter's grid. */
    fun move(questId: String, x: Double, y: Double): Map<String, String> {
        val path = chapterFile(questId)
        val text = files.getValue(path)
        val q = questNode(root(path), questId)
        val edits = mutableListOf<Triple<Int, Int, String>>()
        var out = text
        for ((k, v) in listOf("x" to x, "y" to y)) {
            val node = q[k]
            if (node != null) edits += Triple(node.start, node.end, num(v))
        }
        out = Snbt.patch(out, edits)
        // a missing coordinate is added (rare: FTB always writes both)
        for ((k, v) in listOf("x" to x, "y" to y)) if (q[k] == null) out = Edits.putEntry(out, questNode(Snbt.parse(out) as SCompound, questId), k, num(v))
        return mapOf(path to out)
    }

    /** Title and subtitle, in the lang file when the book has one, else on the quest. */
    fun setText(questId: String, title: String, subtitle: String): Map<String, String> {
        if (langFile != null) {
            var text = files.getValue(langFile)
            for ((key, value) in listOf("quest.$questId.title" to title, "quest.$questId.quest_subtitle" to subtitle)) {
                text = Edits.setOrRemove(text, Snbt.parse(text) as SCompound, key, value.takeIf { it.isNotEmpty() }?.let(SnbtWriter::quote))
            }
            return mapOf(langFile to text)
        }
        val path = chapterFile(questId)
        var text = files.getValue(path)
        for ((key, value) in listOf("title" to title, "subtitle" to subtitle)) {
            text = Edits.setOrRemove(text, questNode(Snbt.parse(text) as SCompound, questId), key, value.takeIf { it.isNotEmpty() }?.let(SnbtWriter::quote))
        }
        return mapOf(path to text)
    }

    /** [questId] needs [dependency] done first (or no longer, when [add] is false). */
    fun setDependency(questId: String, dependency: String, add: Boolean): Map<String, String> {
        val path = chapterFile(questId)
        val text = files.getValue(path)
        val q = questNode(root(path), questId)
        val current = q.list("dependencies")?.items.orEmpty().filterIsInstance<SString>().map { it.value }
        val next = if (add) (current + dependency).distinct() else current - dependency
        if (next == current) return emptyMap()
        val indent = Edits.indentOf(text, q.entries.first().keyStart)
        val written = next.takeIf { it.isNotEmpty() }?.let { SnbtWriter.write(SnbtWriter.Arr(it.map(SnbtWriter::Str)), indent) }
        return mapOf(path to Edits.setOrRemove(text, q, "dependencies", written))
    }

    /** A new quest on [chapterId] at (x, y): an item task (and an item reward if given), titled in the book's layout. */
    fun addQuest(chapterId: String, x: Double, y: Double, title: String, taskItem: String, count: Long = 1, rewardItem: String? = null,
                 random: java.util.Random = java.util.Random()): Pair<String, Map<String, String>> {
        val chapter = chapters.first { it.id == chapterId }
        val taken = allIds.toMutableSet()
        val id = newId(taken, random).also { taken += it }
        val taskId = newId(taken, random).also { taken += it }
        val entries = linkedMapOf<String, SnbtWriter.V>(
            "id" to SnbtWriter.Str(id), "x" to SnbtWriter.Num(num(x)), "y" to SnbtWriter.Num(num(y)),
            "tasks" to SnbtWriter.Arr(listOf(SnbtWriter.Obj(mapOf("id" to SnbtWriter.Str(taskId), "type" to SnbtWriter.Str("item"),
                "item" to SnbtWriter.Obj(mapOf("id" to SnbtWriter.Str(taskItem), "count" to SnbtWriter.Num(count.toString()))))))),
        )
        rewardItem?.let { entries["rewards"] = SnbtWriter.Arr(listOf(SnbtWriter.Obj(mapOf("id" to SnbtWriter.Str(newId(taken, random)), "type" to SnbtWriter.Str("item"),
            "item" to SnbtWriter.Obj(mapOf("id" to SnbtWriter.Str(it), "count" to SnbtWriter.Num("1"))))))) }
        if (langFile == null && title.isNotEmpty()) entries["title"] = SnbtWriter.Str(title)
        val chapterText = Edits.appendToList(files.getValue(chapter.file), root(chapter.file), "quests", SnbtWriter.Obj(entries))
        val out = mutableMapOf(chapter.file to chapterText)
        if (langFile != null && title.isNotEmpty()) {
            val lt = files.getValue(langFile)
            out[langFile] = Edits.setOrRemove(lt, Snbt.parse(lt) as SCompound, "quest.$id.title", SnbtWriter.quote(title))
        }
        return id to out
    }

    /** The quest gone: from its chapter, from other quests' dependencies, and its texts from the lang file. */
    fun deleteQuest(questId: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val path = chapterFile(questId)
        var text = files.getValue(path)
        text = Edits.removeItem(text, questNode(Snbt.parse(text) as SCompound, questId))
        // dependencies on it, in every chapter
        for (c in chapters) {
            var t = if (c.file == path) text else files.getValue(c.file)
            var changed = c.file == path
            for (q in c.quests.filter { questId in it.dependencies && it.id != questId }) {
                val node = questNode(Snbt.parse(t) as SCompound, q.id)
                val rest = q.dependencies - questId
                val indent = Edits.indentOf(t, node.entries.first().keyStart)
                t = Edits.setOrRemove(t, node, "dependencies", rest.takeIf { it.isNotEmpty() }?.let { SnbtWriter.write(SnbtWriter.Arr(it.map(SnbtWriter::Str)), indent) })
                changed = true
            }
            if (changed) out[c.file] = t
        }
        langFile?.let { lf ->
            var t = files.getValue(lf)
            for (key in (Snbt.parse(t) as SCompound).entries.map { it.key }.filter { it.startsWith("quest.$questId.") }) {
                t = Edits.setOrRemove(t, Snbt.parse(t) as SCompound, key, null)
            }
            if (t != files.getValue(lf)) out[lf] = t
        }
        return out
    }

    /** "1.5d": doubles as FTB writes them. */
    private fun num(v: Double): String = (if (v == Math.floor(v) && !v.isInfinite()) "%.1f".format(java.util.Locale.ROOT, v) else v.toString()) + "d"
}

/** Text edits on canonical (one entry per line) SNBT. */
internal object Edits {
    fun lineStart(text: String, at: Int): Int = text.lastIndexOf('\n', at - 1) + 1
    private fun lineEnd(text: String, at: Int): Int = text.indexOf('\n', at).let { if (it < 0) text.length else it + 1 }

    /** How many tabs the line of [at] is indented. */
    fun indentOf(text: String, at: Int): Int = text.substring(lineStart(text, at), at).count { it == '\t' }

    /**
     * [compound]'s [key] set to [written] (already written value text), inserted at its place in
     * the sorted keys when it's new; [written] null removes the entry (its whole line).
     */
    fun setOrRemove(text: String, compound: SCompound, key: String, written: String?): String {
        val existing = compound.entries.firstOrNull { it.key == key }
        return when {
            existing != null && written != null -> Snbt.patch(text, listOf(Triple(existing.value.start, existing.value.end, written)))
            existing != null -> text.removeRange(lineStart(text, existing.keyStart), lineEnd(text, existing.value.end))
            written != null -> putEntry(text, compound, key, written)
            else -> text
        }
    }

    /** A new entry line in a multi-line compound, before the first key that sorts after it. */
    fun putEntry(text: String, compound: SCompound, key: String, written: String): String {
        val first = compound.entries.firstOrNull()
        val indent = if (first != null) text.substring(lineStart(text, first.keyStart), first.keyStart)
            else "\t".repeat(indentOf(text, compound.start) + 1)
        val line = "$indent${SnbtWriter.key(key)}: $written\n"
        val next = compound.entries.firstOrNull { it.key > key }
        val at = next?.let { lineStart(text, it.keyStart) } ?: lineStart(text, compound.end - 1)
        if (compound.entries.isEmpty()) {
            // "{ }" → a block with the entry
            val outer = "\t".repeat(indentOf(text, compound.start))
            return text.replaceRange(compound.start, compound.end, "{\n$line$outer}")
        }
        return text.substring(0, at) + line + text.substring(at)
    }

    /** [item] appended to [compound]'s list [key] (the list written multi-line, like FTB's quests list). */
    fun appendToList(text: String, compound: SCompound, key: String, item: SnbtWriter.V): String {
        val list = compound.list(key)
        if (list == null) {
            // no such list yet: a new entry holding just this item
            val indent = compound.entries.firstOrNull()?.let { indentOf(text, it.keyStart) } ?: (indentOf(text, compound.start) + 1)
            return putEntry(text, compound, key, "[\n" + "\t".repeat(indent + 1) + SnbtWriter.write(item, indent + 1) + "\n" + "\t".repeat(indent) + "]")
        }
        val indent = indentOf(text, compound.entries.first { it.key == key }.keyStart)
        val written = SnbtWriter.write(item, indent + 1)
        if (list.items.isEmpty()) return text.replaceRange(list.start, list.end, "[\n" + "\t".repeat(indent + 1) + written + "\n" + "\t".repeat(indent) + "]")
        val last = list.items.last()
        return text.substring(0, last.end) + "\n" + "\t".repeat(indent + 1) + written + text.substring(last.end)
    }

    /** [item] taken out of its list, with its line(s). */
    fun removeItem(text: String, item: SNode): String = text.removeRange(lineStart(text, item.start), lineEnd(text, item.end))
}
