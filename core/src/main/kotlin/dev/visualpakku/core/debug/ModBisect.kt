package dev.visualpakku.core.debug

import dev.visualpakku.core.debug.ModSwitches.InstalledMod
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

/**
 * Finding the mod that breaks the game by halving: switch half of the suspects off, start the game,
 * say whether the problem is still there, repeat. 10 suspects take about 4 starts, 100 about 7.
 *
 * Suspects are grouped into blocks that are only switched together: a mod and every mod that can't start
 * without it. So a round never breaks the game with a missing dependency, which would spoil the answer.
 * Mods that are cleared go back on; at the end everything returns to how it was.
 */
@Serializable
data class ModBisect(
    /** Blocks of mod files that go off and on together. */
    val blocks: List<List<String>>,
    /** Display names by file, for showing the result without reading the jars. */
    val names: Map<String, String> = emptyMap(),
    /** The blocks that may still hold the culprit (indices into [blocks]). */
    val candidates: List<Int>,
    /** The blocks switched off in this round. */
    val off: List<Int>,
    /** Known for sure that the culprit is among [candidates] (the problem went away once with some off). */
    val sure: Boolean = false,
    /** Last round: only the one remaining block off, to make sure the problem is in the suspects at all. */
    val confirming: Boolean = false,
    /** How often this narrowing was skipped ("can't tell"); each skip picks a different half. */
    val skips: Int = 0,
    val round: Int = 1,
    val result: Verdict? = null,
    /** Earlier steps, for "undo the last answer". */
    val previous: List<Step> = emptyList(),
) {
    @Serializable
    data class Step(val candidates: List<Int>, val off: List<Int>, val sure: Boolean, val confirming: Boolean, val skips: Int, val round: Int)

    enum class Answer {
        /** The problem is still there with this round's mods off. */
        BROKEN,
        /** The game works with this round's mods off. */
        WORKS,
        /** Couldn't tell (crashed for another reason, didn't test): try a different half. */
        SKIP,
    }

    @Serializable
    sealed interface Verdict {
        /** The culprit: this block (usually one mod; more when they need each other). */
        @Serializable data class Found(val block: Int) : Verdict
        /** The problem stays with every suspect off: it's somewhere else. */
        @Serializable data object NotInSuspects : Verdict
        /** Too many skips to narrow further: one of these blocks. */
        @Serializable data class Unclear(val blocks: List<Int>) : Verdict
    }

    /** Every file the search may switch. */
    val files: List<String> get() = blocks.flatten()

    /** The files that are off in this round; once done, the culprit's (so the game can be tried without it). */
    val offFiles: Set<String> get() = when (val r = result) {
        null -> off.flatMap { blocks[it] }.toSet()
        is Verdict.Found -> blocks[r.block].toSet()
        is Verdict.Unclear -> r.blocks.flatMap { blocks[it] }.toSet()
        Verdict.NotInSuspects -> emptySet()
    }

    /** Files that are still suspected. */
    val suspectFiles: Set<String> get() = candidates.flatMap { blocks[it] }.toSet()

    /** About how many more game starts it takes, counting this one. */
    val startsLeft: Int get() = when {
        result != null -> 0
        confirming -> 1
        else -> log2Ceil(candidates.size) + if (sure) 0 else 1
    }

    fun nameOf(file: String) = names[file] ?: file.removeSuffix(".jar")

    fun answer(a: Answer): ModBisect {
        if (result != null) return this
        val step = Step(candidates, off, sure, confirming, skips, round)
        val next = when (a) {
            Answer.WORKS -> if (confirming) copy(result = Verdict.Found(candidates.single())) else narrow(off, sure = true, skips = 0)
            Answer.BROKEN -> if (confirming) copy(result = Verdict.NotInSuspects) else narrow(candidates - off.toSet(), sure, skips = 0)
            Answer.SKIP -> if (confirming) copy(result = Verdict.Unclear(candidates)) else narrow(candidates, sure, skips = skips + 1)
        }
        return next.copy(previous = previous + step, round = if (next.result == null) round + 1 else round)
    }

    /** Goes back to before the last answer. */
    fun undo(): ModBisect {
        val s = previous.lastOrNull() ?: return this
        return copy(candidates = s.candidates, off = s.off, sure = s.sure, confirming = s.confirming, skips = s.skips, round = s.round,
            result = null, previous = previous.dropLast(1))
    }

    private fun narrow(c: List<Int>, sure: Boolean, skips: Int): ModBisect = when {
        c.isEmpty() -> copy(candidates = c, off = emptyList(), result = Verdict.NotInSuspects)
        c.size == 1 && sure -> copy(candidates = c, off = emptyList(), sure = true, result = Verdict.Found(c.single()))
        c.size == 1 -> copy(candidates = c, off = c, sure = false, confirming = true, skips = 0)
        skips >= c.size -> copy(candidates = c, off = emptyList(), result = Verdict.Unclear(c))
        else -> copy(candidates = c, off = split(c, skips), sure = sure, confirming = false, skips = skips)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; classDiscriminator = "kind" }

        private fun log2Ceil(n: Int): Int { var k = 0; while ((1 shl k) < n) k++; return k }

        /** Half of [c] to switch off; a skip moves the window so the next try differs. */
        internal fun split(c: List<Int>, skips: Int): List<Int> {
            val half = (c.size / 2).coerceAtLeast(1)
            val start = (skips * maxOf(1, half / 2 + 1)) % c.size
            return (0 until half).map { c[(start + it) % c.size] }.sorted()
        }

        /**
         * Groups [suspects] (files of mods that are on) into blocks: each with the mods that can't start without it,
         * blocks that share a mod merged. Mods outside the suspects can end up in a block (they need a suspect).
         */
        fun blocks(mods: List<InstalledMod>, suspects: Collection<String>): List<List<String>> {
            val on = mods.filter { it.on }
            val groups = suspects.filter { s -> on.any { it.file == s } }.distinct()
                .map { s -> (setOf(s) + ModSwitches.dependents(on, setOf(s)).map { it.file }).toMutableSet() }.toMutableList()
            var merged = true
            while (merged) {
                merged = false
                loop@ for (i in groups.indices) for (j in i + 1 until groups.size) if (groups[i].any { it in groups[j] }) {
                    groups[i] += groups[j]; groups.removeAt(j); merged = true; break@loop
                }
            }
            val order = mods.map { it.file }
            return groups.map { g -> g.sortedBy { order.indexOf(it) } }.sortedBy { order.indexOf(it.first()) }
        }

        /** A new search over [suspects]; null when there's nothing to search. */
        fun start(mods: List<InstalledMod>, suspects: Collection<String>): ModBisect? {
            val b = blocks(mods, suspects)
            if (b.isEmpty()) return null
            val all = b.indices.toList()
            val names = mods.filter { m -> b.any { m.file in it } }.associate { it.file to it.name }
            return if (all.size == 1) ModBisect(b, names, all, all, confirming = true)
            else ModBisect(b, names, all, split(all, 0))
        }

        private fun file(gameDir: Path) = gameDir.resolve(".visualpakku/bisect.json")

        fun load(gameDir: Path): ModBisect? = runCatching {
            file(gameDir).takeIf { it.exists() }?.let { json.decodeFromString<ModBisect>(it.readText()) }
        }.getOrNull()

        fun save(gameDir: Path, b: ModBisect?) {
            val f = file(gameDir)
            if (b == null) { Files.deleteIfExists(f); return }
            Files.createDirectories(f.parent)
            Files.writeString(f, json.encodeToString(b))
        }

        /** Renames the jars so exactly this round's blocks are off and the rest of the search is on. */
        fun apply(gameDir: Path, b: ModBisect): ModSwitches.Result {
            val off = b.offFiles
            val a = ModSwitches.set(gameDir, b.files.filter { it in off }, on = false)
            val c = ModSwitches.set(gameDir, b.files.filter { it !in off }, on = true)
            return ModSwitches.Result(a.switched + c.switched, a.failed + c.failed)
        }

        /** Ends the search: everything back on, except [keepOff] (e.g. the culprit). */
        fun finish(gameDir: Path, b: ModBisect, keepOff: Collection<String> = emptyList()): ModSwitches.Result {
            val off = keepOff.toSet()
            val a = ModSwitches.set(gameDir, b.files.filter { it !in off }, on = true)
            val c = ModSwitches.set(gameDir, b.files.filter { it in off }, on = false)
            save(gameDir, null)
            return ModSwitches.Result(a.switched + c.switched, a.failed + c.failed)
        }

        /** Crash reports and JVM crash logs written in the game folder since [sinceMillis]. */
        fun crashesSince(gameDir: Path, sinceMillis: Long): List<Path> {
            val dirs = listOf(gameDir.resolve("crash-reports"), gameDir)
            return dirs.flatMap { d ->
                runCatching { Files.list(d).use { s -> s.toList() } }.getOrDefault(emptyList()).filter { p ->
                    val n = p.fileName.toString()
                    ((d.endsWith("crash-reports") && n.endsWith(".txt")) || (n.startsWith("hs_err_pid") && n.endsWith(".log"))) &&
                        runCatching { Files.getLastModifiedTime(p).toMillis() >= sinceMillis }.getOrDefault(false)
                }
            }
        }
    }
}
