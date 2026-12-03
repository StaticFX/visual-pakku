package dev.visualpakku.core.changes

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.OverrideScope
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.pakku.PakkuProjectInstaller
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Several files from a Studio tool as one change: written, deleted, listed as overrides, refused when changed meanwhile. */
class EditFilesChangeTest {
    private val repo = PakkuPackRepository()
    private val runner = ChangesetRunner(repo, PakkuPackEditor(repo), PakkuProjectInstaller())

    @Test fun `files are written and deleted, and new folders become overrides`() = runTest {
        val dir = Fixtures.copyOf("demo")
        val old = dir.resolve("options.txt").also { it.writeText("version:3955\n") }
        val change = Change.EditFiles("defaults", "Move defaults to YOSBR", mapOf(
            "options.txt" to null,
            "config/yosbr/options.txt" to "version:3955\n",
            "kubejs/server_scripts/visual_pakku_recipes.js" to "// generated\n",
        ), overrides = mapOf("kubejs" to OverrideScope.COMMON, "config" to OverrideScope.CLIENT))
        val staged = runner.stage(PackId.of(dir), listOf(change)).orFail()
        assertTrue(old.exists(), "untouched until applied")
        val diffs = staged.diff.files.associateBy { it.path }
        assertTrue(diffs.getValue("options.txt").isDeleted)
        assertTrue(diffs.getValue("config/yosbr/options.txt").isNew)
        assertTrue(diffs.getValue("pakku.json").added > 0, "the override shows in the review")

        runner.apply(staged.token).orFail()
        assertFalse(old.exists())
        assertEquals("version:3955\n", dir.resolve("config/yosbr/options.txt").readText())
        assertEquals("// generated\n", dir.resolve("kubejs/server_scripts/visual_pakku_recipes.js").readText())
        val pakku = dir.resolve("pakku.json").readText()
        assertTrue("\"kubejs\"" in pakku && "client_overrides" in pakku, pakku)
    }

    @Test fun `a file changed outside the review isn't overwritten`() = runTest {
        val dir = Fixtures.copyOf("demo")
        val f = dir.resolve("config/bcc-common.toml").also { Files.createDirectories(it.parent); it.writeText("a = 1\n") }
        val staged = runner.stage(PackId.of(dir), listOf(Change.EditFiles("identity", "Sync", mapOf("config/bcc-common.toml" to "a = 2\n")))).orFail()
        f.writeText("a = 3\n")
        val r = runner.apply(staged.token)
        assertIs<Outcome.Failure>(r); assertIs<CoreError.Stale>(r.error)
        assertEquals("a = 3\n", f.readText())
    }

    @Test fun `paths outside the pack are refused`() = runTest {
        val dir = Fixtures.copyOf("demo")
        val r = runner.stage(PackId.of(dir), listOf(Change.EditFiles("x", "x", mapOf("../evil.txt" to "no"))))
        assertIs<Outcome.Failure>(r)
    }

    @Test fun `it survives a restart, deletions included`() {
        val file = Files.createTempDirectory("store").resolve("changes.json")
        val change = Change.EditFiles("defaults", "Move", mapOf("options.txt" to null, "config/yosbr/options.txt" to "x"), mapOf("config" to OverrideScope.CLIENT), "2 files")
        val store = ChangeStore(file)
        store.save(mapOf(java.nio.file.Path.of("/packs/demo") to listOf(change)))
        assertEquals(listOf<Change>(change), store.load().values.single())
    }
}
