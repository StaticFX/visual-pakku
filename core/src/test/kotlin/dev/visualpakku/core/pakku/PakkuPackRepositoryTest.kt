package dev.visualpakku.core.pakku

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.model.Loader
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.Side
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PakkuPackRepositoryTest {
    private val repo = PakkuPackRepository()

    // -- demo pack: real lockfile generated with the Pakku CLI --

    @Test
    fun `reads demo pack summary`() = runTest {
        val summary = repo.loadSummary(PackId.of(Fixtures.pack("demo"))).orFail()

        assertEquals("Demo Pack", summary.name)
        assertEquals("0.1.0", summary.version)
        assertEquals(listOf("1.21.1"), summary.mcVersions)
        assertEquals(listOf(Loader("fabric", "0.16.14")), summary.loaders)
        assertEquals(setOf(Platform.MODRINTH), summary.targets)
    }

    @Test
    fun `maps demo projects with kinds and sides`() = runTest {
        val details = repo.loadDetails(PackId.of(Fixtures.pack("demo"))).orFail()
        val bySlug = details.projects.associateBy { it.slugs.getValue(Platform.MODRINTH) }

        assertEquals(14, details.projects.size)
        assertEquals(Side.CLIENT, bySlug.getValue("sodium").side)
        assertEquals(Side.SERVER, bySlug.getValue("ledger").side)
        assertEquals(Side.BOTH, bySlug.getValue("lithium").side)
        assertEquals(ProjectKind.SHADER, bySlug.getValue("complementary-reimagined").kind)
        assertEquals(ProjectKind.RESOURCE_PACK, bySlug.getValue("fresh-animations").kind)
        assertEquals("sodium-fabric-0.8.14-beta.2+mc1.21.1.jar", bySlug.getValue("sodium").fileName)
        assertTrue(details.projects.none { it.blockedOnCurseForge })
    }

    @Test
    fun `resolves dependency links in both directions`() = runTest {
        val details = repo.loadDetails(PackId.of(Fixtures.pack("demo"))).orFail()
        val bySlug = details.projects.associateBy { it.slugs.getValue(Platform.MODRINTH) }
        val fabricApi = bySlug.getValue("fabric-api")
        val modMenu = bySlug.getValue("modmenu")

        assertTrue(fabricApi.id in modMenu.dependencyIds)
        assertTrue(modMenu.id in fabricApi.dependentIds)
        assertTrue(bySlug.getValue("ledger").id in fabricApi.dependentIds)
    }

    // -- multiplatform fixture: hand-written edge cases --

    @Test
    fun `multiplatform target and loader`() = runTest {
        val summary = repo.loadSummary(PackId.of(Fixtures.pack("multiplatform"))).orFail()
        assertEquals(setOf(Platform.MODRINTH, Platform.CURSEFORGE), summary.targets)
        assertEquals("Forge", summary.loaders.single().displayName)
    }

    @Test
    fun `flags CurseForge-blocked projects and manual download need`() = runTest {
        val details = repo.loadDetails(PackId.of(Fixtures.pack("multiplatform"))).orFail()

        val cfOnly = details.projectById("blockedOnly01")!!
        assertTrue(cfOnly.blockedOnCurseForge)
        assertTrue(cfOnly.requiresManualDownload)
        assertNull(cfOnly.side, "missing side must stay unknown, not default to BOTH")

        val dual = details.projectById("blockedBoth02")!!
        assertTrue(dual.blockedOnCurseForge)
        assertFalse(dual.requiresManualDownload, "Modrinth provides a fallback")
        assertEquals("Dual Mod", dual.name, "prefers Modrinth name")
        assertEquals(setOf(Platform.MODRINTH, Platform.CURSEFORGE), dual.platforms)
    }

    @Test
    fun `applies side override from pakku json`() = runTest {
        val details = repo.loadDetails(PackId.of(Fixtures.pack("multiplatform"))).orFail()
        assertEquals(Side.CLIENT, details.projectById("jeiJeiJei003")!!.side)
    }

    // -- errors --

    @Test
    fun `identify rejects folder without lockfile`() = runTest {
        val empty = Files.createTempDirectory("not-a-pack")
        val result = repo.identify(empty)
        assertIs<Outcome.Failure>(result)
        assertIs<CoreError.NotAPack>(result.error)
    }

    @Test
    fun `reports corrupt lockfile as invalid pack`() = runTest {
        val dir = Files.createTempDirectory("corrupt")
        Files.writeString(dir.resolve("pakku-lock.json"), "{ not json")
        val result = repo.loadDetails(PackId.of(dir))
        assertIs<Outcome.Failure>(result)
        assertIs<CoreError.InvalidPack>(result.error)
    }
}
