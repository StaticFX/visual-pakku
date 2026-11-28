package dev.visualpakku.core.changes

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.pakku.PakkuProjectInstaller
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ChangesetRunnerTest {
    private val repo = PakkuPackRepository()
    private val runner = ChangesetRunner(repo, PakkuPackEditor(repo), PakkuProjectInstaller())

    private suspend fun bySlug(id: PackId, slug: String) = repo.loadDetails(id).orFail().projects.first { it.slugs[Platform.MODRINTH] == slug }

    @Test
    fun `stage previews without touching the pack, apply writes exactly that`() = runTest {
        val dir = Fixtures.copyOf("demo")
        val id = PackId.of(dir)
        val lockBefore = dir.resolve("pakku-lock.json").readText()
        val configBefore = dir.resolve("pakku.json").readText()
        val sodium = bySlug(id, "sodium"); val modMenu = bySlug(id, "modmenu"); val placeholder = bySlug(id, "placeholder-api")
        val jar = Files.createTempDirectory("dl").resolve("extra-mod.jar").apply { writeText("jar") }

        val changes = listOf(
            Change.SetSide(sodium.id, sodium.name, Side.BOTH),
            Change.Pin(sodium.id, sodium.name, true),
            Change.Remove(modMenu.id, modMenu.name, setOf(modMenu.id, placeholder.id)),
            Change.AddLocalFile(jar, ProjectKind.MOD, Side.CLIENT),
            Change.EditInfo("Demo Pack", "0.2.0", "me"),
        )
        val steps = mutableListOf<List<Step>>()
        val staged = runner.stage(id, changes) { steps += it }.orFail()

        // untouched
        assertEquals(lockBefore, dir.resolve("pakku-lock.json").readText())
        assertEquals(configBefore, dir.resolve("pakku.json").readText())
        assertTrue(steps.last().all { it.state == StepState.DONE }, steps.last().toString())

        val kinds = staged.diff.projects.map { it.kind to it.name }
        assertTrue(ProjectChangeKind.SIDE_CHANGED to "Sodium" in kinds, kinds.toString())
        assertTrue(ProjectChangeKind.PINNED to "Sodium" in kinds)
        assertTrue(ProjectChangeKind.REMOVED to "Mod Menu" in kinds)
        assertTrue(ProjectChangeKind.REMOVED to "Text Placeholder API" in kinds)
        assertTrue(ProjectChangeKind.ADDED to "extra-mod" in kinds)
        assertEquals(listOf(Triple("Version", "0.1.0", "0.2.0"), Triple("Author", "", "me")), staged.diff.info)
        val files = staged.diff.files.associateBy { it.path }
        assertTrue(files.getValue("pakku-lock.json").removed > 0)
        assertTrue(files.getValue("pakku.json").added > 0)
        assertTrue(".pakku/client-overrides/mods/extra-mod.jar" in files)

        runner.apply(staged.token).orFail()
        val after = repo.loadDetails(id).orFail()
        assertEquals(Side.BOTH, after.projects.first { it.name == "Sodium" }.side)
        assertTrue(after.projects.first { it.name == "Sodium" }.pinned)
        assertTrue(after.projects.none { it.name == "Mod Menu" })
        assertTrue(after.projects.any { it.isLocal && it.fileName == "extra-mod.jar" })
        assertEquals("0.2.0", after.summary.version)
    }

    @Test
    fun `apply refuses when the pack changed after review`() = runTest {
        val dir = Fixtures.copyOf("demo")
        val id = PackId.of(dir)
        val sodium = bySlug(id, "sodium")
        val staged = runner.stage(id, listOf(Change.SetSide(sodium.id, sodium.name, Side.SERVER))).orFail()
        dir.resolve("pakku.json").writeText(dir.resolve("pakku.json").readText().replace("Demo Pack", "Edited elsewhere"))
        val r = runner.apply(staged.token)
        assertIs<Outcome.Failure>(r)
        assertIs<CoreError.Stale>(r.error)
        assertTrue("Edited elsewhere" in dir.resolve("pakku.json").readText(), "nothing overwritten")
    }

    @Test
    fun `text diff produces hunks`() {
        val d = TextDiff.diff("a.txt", "1\n2\n3\n4\n5\n6\n7\n8\n9\n", "1\n2\n3\nfour\n5\n6\n7\n8\n9\n10\n")!!
        assertEquals(2, d.added); assertEquals(1, d.removed)
        assertTrue(d.hunks.flatMap { it.lines }.any { it.kind == LineKind.REMOVED && it.text == "4" })
        assertEquals(null, TextDiff.diff("same", "x", "x"))
    }
}
