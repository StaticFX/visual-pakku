package dev.visualpakku.core.pakku

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.NewPackRequest
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackTarget
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PakkuPackEditorTest {
    private val repo = PakkuPackRepository()
    private val editor = PakkuPackEditor(repo)

    private suspend fun details(id: PackId) = repo.loadDetails(id).orFail()
    private suspend fun bySlug(id: PackId, slug: String) =
        details(id).projects.first { it.slugs[Platform.MODRINTH] == slug }

    @Test
    fun `creates a new pack that can be read back`() = runTest {
        val parent = Files.createTempDirectory("new")
        val id = editor.createPack(
            NewPackRequest(parent, "my-pack", "My Pack", "1.0.0", "me", "1.21.1", Loader("fabric", "0.16.14"), PackTarget.MODRINTH)
        ).orFail()

        val summary = repo.loadSummary(id).orFail()
        assertEquals("My Pack", summary.name)
        assertEquals("me", summary.author)
        assertEquals(PackTarget.MODRINTH, summary.target)
        assertEquals(listOf(Loader("fabric", "0.16.14")), summary.loaders)
        assertTrue(details(id).projects.isEmpty())
    }

    @Test
    fun `refuses to create a pack in a non-empty folder`() = runTest {
        val parent = Files.createTempDirectory("new")
        Files.createDirectories(parent.resolve("taken")).resolve("x.txt").writeText("x")
        val result = editor.createPack(
            NewPackRequest(parent, "taken", "X", "", "", "1.21.1", Loader("fabric", "1"), PackTarget.MODRINTH)
        )
        assertIs<Outcome.Failure>(result)
    }

    @Test
    fun `side override is written to pakku json`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val sodium = bySlug(id, "sodium")
        assertEquals(Side.CLIENT, sodium.side)

        editor.setSide(id, sodium.id, Side.BOTH).orFail()

        assertEquals(Side.BOTH, bySlug(id, "sodium").side)
        assertTrue("\"sodium\"" in id.path.resolve("pakku.json").readText())
    }

    @Test
    fun `side change reuses existing config key`() = runTest {
        val id = PackId.of(Fixtures.copyOf("multiplatform"))
        editor.setSide(id, "jeiJeiJei003", Side.SERVER).orFail()

        val config = id.path.resolve("pakku.json").readText()
        assertEquals(1, Regex("\"side\"").findAll(config).count(), config)
        assertEquals(Side.SERVER, details(id).projectById("jeiJeiJei003")!!.side)
    }

    @Test
    fun `removal plan finds orphaned and shared dependencies`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val modMenu = bySlug(id, "modmenu")

        val plan = editor.planRemoval(id, modMenu.id).orFail()
        val orphanSlugs = plan.orphanedDependencies.map { it.slugs[Platform.MODRINTH] }
        assertEquals(listOf("placeholder-api"), orphanSlugs, "fabric-api is still needed by others")
        assertTrue(plan.requiredBy.isEmpty())

        val fabricPlan = editor.planRemoval(id, bySlug(id, "fabric-api").id).orFail()
        assertTrue(fabricPlan.requiredBy.any { it.name == "Mod Menu" })
    }

    @Test
    fun `remove deletes projects and their links`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val modMenu = bySlug(id, "modmenu")
        val placeholder = bySlug(id, "placeholder-api")

        editor.remove(id, setOf(modMenu.id, placeholder.id)).orFail()

        val after = details(id)
        assertNull(after.projectById(modMenu.id))
        assertNull(after.projectById(placeholder.id))
        assertFalse(after.projects.any { modMenu.id in it.dependentIds })
        assertEquals(12, after.projects.size)
    }

    @Test
    fun `local files can be added, moved between sides and removed`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val jar = Files.createTempDirectory("dl").resolve("cf-only-mod-1.0.jar").apply { writeText("jar") }

        editor.addLocalFile(id, jar, ProjectKind.MOD, Side.SERVER).orFail()
        val local = details(id).projects.single { it.isLocal }
        assertEquals(Side.SERVER, local.side)
        assertEquals(".pakku/server-overrides/mods/cf-only-mod-1.0.jar", local.localFile!!.relativePath)

        assertIs<CoreError.AlreadyExists>((editor.addLocalFile(id, jar, ProjectKind.MOD, Side.BOTH) as Outcome.Failure).error)

        editor.setSide(id, local.id, Side.CLIENT).orFail()
        val moved = details(id).projects.single { it.isLocal }
        assertEquals(Side.CLIENT, moved.side)
        assertTrue(id.path.resolve(".pakku/client-overrides/mods/cf-only-mod-1.0.jar").exists())

        editor.remove(id, setOf(moved.id)).orFail()
        assertTrue(details(id).projects.none { it.isLocal })
    }

    @Test
    fun `resource packs are always client side when added locally`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val zip = Files.createTempDirectory("dl").resolve("pack.zip").apply { writeText("zip") }
        editor.addLocalFile(id, zip, ProjectKind.RESOURCE_PACK, Side.SERVER).orFail()
        assertEquals(Side.CLIENT, details(id).projects.single { it.isLocal }.side)
    }

    @Test
    fun `local ids cannot escape the pakku folder`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        editor.remove(id, setOf("local:../pakku.json")).orFail()
        assertTrue(id.path.resolve("pakku.json").exists())
    }

    @Test
    fun `pack info is updated`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        editor.updatePackInfo(id, "Renamed", "2.0.0", "someone").orFail()
        val s = repo.loadSummary(id).orFail()
        assertEquals(listOf("Renamed", "2.0.0", "someone"), listOf(s.name, s.version, s.author))
    }

    @Test
    fun `apply without check is rejected`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        assertIs<CoreError.Stale>((editor.applyUpdates(id, setOf("x")) as Outcome.Failure).error)
    }

    @Test
    fun `pinning is stored in pakku json and can be undone`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val sodium = bySlug(id, "sodium")
        editor.setPinned(id, sodium.id, true).orFail()
        assertTrue(bySlug(id, "sodium").pinned)
        assertTrue("update_strategy" in id.path.resolve("pakku.json").readText())
        editor.setPinned(id, sodium.id, false).orFail()
        assertFalse(bySlug(id, "sodium").pinned)
    }

    @Test
    fun `reads and writes a project's pakku json settings`() = runTest {
        val id = PackId.of(Fixtures.copyOf("demo"))
        val sodium = bySlug(id, "sodium")
        val before = editor.projectInPakku(id, sodium.id).orFail()
        assertTrue("\"pakku_id\"" in before.lockJson, before.lockJson)
        assertFalse(before.settings.pinned)

        editor.setProjectSettings(id, sodium.id, before.settings.copy(side = null, pinned = true, export = false, subpath = "optional", aliases = setOf("rubidium"))).orFail()
        val after = editor.projectInPakku(id, sodium.id).orFail()
        assertTrue(after.settings.pinned)
        assertEquals(false, after.settings.export)
        assertEquals("optional", after.settings.subpath)
        assertEquals(setOf("rubidium"), after.settings.aliases)
        assertEquals(before.settings.side, after.settings.side, "side untouched when not given")
        assertTrue(bySlug(id, "sodium").pinned)

        // hand-edited JSON: invalid is refused, valid replaces the entry, blank removes it
        assertTrue(editor.checkProjectConfigJson("{ \"side\": \"SIDEWAYS\" }") != null)
        editor.setProjectConfigJson(id, sodium.id, "{ \"side\": \"CLIENT\" }").orFail()
        val edited = editor.projectInPakku(id, sodium.id).orFail()
        assertEquals(Side.CLIENT, edited.settings.side)
        assertFalse(edited.settings.pinned)
        editor.setProjectConfigJson(id, sodium.id, "").orFail()
        assertNull(editor.projectInPakku(id, sodium.id).orFail().configJson)
    }
}
