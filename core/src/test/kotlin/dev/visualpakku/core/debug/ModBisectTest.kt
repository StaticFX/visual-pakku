package dev.visualpakku.core.debug

import dev.visualpakku.core.debug.ModBisect.Answer
import dev.visualpakku.core.debug.ModBisect.Verdict
import dev.visualpakku.core.debug.ModSwitches.InstalledMod
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModBisectTest {
    private fun mod(file: String, needs: Set<String> = emptySet()) = InstalledMod(file, file.uppercase(), true, setOf(file.removeSuffix(".jar")), needs)
    private fun mods(n: Int) = (1..n).map { mod("m$it.jar") }

    /** Plays the search through with a game that breaks while [culprit] is on. */
    private fun run(b0: ModBisect, broken: (Set<String>) -> Boolean): Pair<ModBisect, Int> {
        var b = b0
        var starts = 0
        while (b.result == null) {
            starts++
            check(starts < 50)
            val on = b.files.toSet() - b.offFiles
            b = b.answer(if (broken(on)) Answer.BROKEN else Answer.WORKS)
        }
        return b to starts
    }

    @Test fun `finds the one broken mod in few starts, wherever it is`() {
        for (n in 1..33) for (i in 1..n) {
            val b0 = assertNotNull(ModBisect.start(mods(n), mods(n).map { it.file }))
            val (b, starts) = run(b0) { on -> "m$i.jar" in on }
            val found = b.result as? Verdict.Found ?: error("n=$n i=$i: ${b.result}")
            assertEquals(listOf("m$i.jar"), b.blocks[found.block], "n=$n i=$i")
            var log = 0; while ((1 shl log) < n) log++
            assertTrue(starts <= log + 1, "n=$n i=$i took $starts starts")
        }
    }

    @Test fun `the problem stays with every suspect off - not in the suspects`() {
        val (b, starts) = run(ModBisect.start(mods(10), mods(10).map { it.file })!!) { true }
        assertEquals(Verdict.NotInSuspects, b.result)
        assertTrue(starts <= 5)
    }

    @Test fun `a mod and what needs it stay together, others' libraries too`() {
        val lib = mod("lib.jar")
        val user = mod("user.jar", setOf("lib"))
        val other = mod("other.jar")
        val all = listOf(lib, user, other)
        assertEquals(listOf(listOf("lib.jar", "user.jar"), listOf("other.jar")), ModBisect.blocks(all, listOf("lib.jar", "other.jar")))
        assertEquals(listOf(listOf("lib.jar", "user.jar"), listOf("other.jar")), ModBisect.blocks(all, listOf("lib.jar", "user.jar", "other.jar")))
        // only mods that are on can be suspects
        assertEquals(listOf(listOf("other.jar")), ModBisect.blocks(listOf(lib.copy(on = false), other), listOf("lib.jar", "other.jar")))
        // with 'user' broken, the search ends on the block, and never runs 'user' without 'lib'
        val (b, _) = run(ModBisect.start(all, listOf("lib.jar", "other.jar"))!!) { on ->
            check(!("user.jar" in on && "lib.jar" !in on)) { "user.jar on without lib.jar" }
            "user.jar" in on
        }
        assertEquals(listOf("lib.jar", "user.jar"), b.blocks[(b.result as Verdict.Found).block])
    }

    @Test fun `skip tries another half, undo takes an answer back`() {
        val b0 = ModBisect.start(mods(8), mods(8).map { it.file })!!
        val skipped = b0.answer(Answer.SKIP)
        assertEquals(b0.candidates, skipped.candidates)
        assertTrue(skipped.off != b0.off, "a skip should switch a different half")
        assertEquals(2, skipped.round)
        val back = skipped.answer(Answer.WORKS).undo()
        assertEquals(skipped.off, back.off)
        assertEquals(skipped.round, back.round)
        assertEquals(b0.off, back.undo().off)
        assertEquals(b0, b0.undo())
        // skipping every time ends with "one of these"
        var b = b0
        repeat(20) { if (b.result == null) b = b.answer(Answer.SKIP) }
        assertTrue(b.result is Verdict.Unclear)
    }

    @Test fun `switches the jars per round, saves the search, and puts everything back`() {
        val game = Files.createTempDirectory("bisect")
        val dir = Files.createDirectories(game.resolve("mods"))
        (1..4).forEach { Files.writeString(dir.resolve("m$it.jar"), "") }
        Files.writeString(dir.resolve("x.jar.disabled"), "") // off in the launcher, not part of it
        val b = ModBisect.start(mods(4), mods(4).map { it.file })!!
        ModBisect.apply(game, b)
        b.offFiles.forEach { assertTrue(dir.resolve("$it.disabled").exists(), it) }
        (b.files - b.offFiles).forEach { assertTrue(dir.resolve(it).exists(), it) }
        ModBisect.save(game, b)
        assertEquals(b, ModBisect.load(game))

        val done = b.answer(Answer.WORKS).answer(Answer.WORKS)
        assertNotNull(done.result)
        ModBisect.save(game, done)
        assertEquals(done, ModBisect.load(game))
        val culprit = done.blocks[(done.result as Verdict.Found).block]
        ModBisect.finish(game, done, keepOff = culprit)
        assertTrue(dir.resolve("${culprit.single()}.disabled").exists())
        (b.files - culprit.toSet()).forEach { assertTrue(dir.resolve(it).exists(), it) }
        assertTrue(dir.resolve("x.jar.disabled").exists())
        assertNull(ModBisect.load(game))
    }

    @Test fun `crash reports since the start`() {
        val game = Files.createTempDirectory("crash")
        val old = Files.writeString(Files.createDirectories(game.resolve("crash-reports")).resolve("crash-old.txt"), "")
        Files.setLastModifiedTime(old, java.nio.file.attribute.FileTime.fromMillis(1000))
        val since = System.currentTimeMillis() - 1000
        assertEquals(emptyList(), ModBisect.crashesSince(game, since))
        Files.writeString(game.resolve("crash-reports/crash-new.txt"), "")
        Files.writeString(game.resolve("hs_err_pid42.log"), "")
        assertEquals(setOf("crash-new.txt", "hs_err_pid42.log"), ModBisect.crashesSince(game, since).map { it.fileName.toString() }.toSet())
    }
}
