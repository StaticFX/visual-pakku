package dev.visualpakku.core.changes

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.SearchHit
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.pakku.PakkuProjectInstaller
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Config edits as changes: reviewed as a diff, written on apply, refused if the file changed meanwhile; and the list survives a restart. */
class ConfigChangeTest {
    private val repo = PakkuPackRepository()
    private val runner = ChangesetRunner(repo, PakkuPackEditor(repo), PakkuProjectInstaller())

    @Test fun `a config edit is reviewed, then written`() = runTest {
        val dir = Fixtures.copyOf("demo")
        val cfg = dir.resolve("config/jei-client.toml").also { Files.createDirectories(it.parent); it.writeText("[a]\n\tmaxColumns = 9\n") }
        val staged = runner.stage(PackId.of(dir), listOf(Change.EditConfig("config/jei-client.toml", "[a]\n\tmaxColumns = 12\n", 1))).orFail()
        assertEquals("[a]\n\tmaxColumns = 9\n", cfg.readText(), "untouched until applied")
        val diff = staged.diff.files.single { it.path == "config/jei-client.toml" }
        assertEquals(1, diff.added); assertEquals(1, diff.removed)
        runner.apply(staged.token).orFail()
        assertEquals("[a]\n\tmaxColumns = 12\n", cfg.readText())
    }

    @Test fun `a config changed outside the review isn't overwritten`() = runTest {
        val dir = Fixtures.copyOf("demo")
        val cfg = dir.resolve("config/x.toml").also { Files.createDirectories(it.parent); it.writeText("a = 1\n") }
        val staged = runner.stage(PackId.of(dir), listOf(Change.EditConfig("config/x.toml", "a = 2\n", 1))).orFail()
        cfg.writeText("a = 3\n")
        val r = runner.apply(staged.token)
        assertIs<Outcome.Failure>(r); assertIs<CoreError.Stale>(r.error)
        assertEquals("a = 3\n", cfg.readText())
    }

    @Test fun `the change list survives a restart`() {
        val file = Files.createTempDirectory("store").resolve("changes.json")
        val pack = Path.of("/packs/demo")
        val changes = listOf(
            Change.EditConfig("config/a.toml", "x = 1\n", 1, projectId = "p1"),
            Change.SetSide("p2", "Sodium", Side.CLIENT),
            Change.Add(SearchHit("k", "Iris", "shaders", "me", null, 5, mapOf(Platform.MODRINTH to "iris"), Side.CLIENT, emptyList()), ProjectKind.MOD),
            Change.AddLocalFile(Path.of("/tmp/x.jar"), ProjectKind.MOD, Side.BOTH),
            Change.SetVersion("p3", "Sodium", mapOf("modrinth" to "abc"), "sodium-0.8.13.jar"),
        )
        ChangeStore(file).save(mapOf(pack to changes))
        assertEquals(mapOf(pack to changes), ChangeStore(file).load())
        assertTrue("\"type\"" in file.readText())
    }
}
