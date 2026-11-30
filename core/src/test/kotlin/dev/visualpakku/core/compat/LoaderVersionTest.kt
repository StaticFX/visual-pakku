package dev.visualpakku.core.compat

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.instances.InstanceDiscovery
import dev.visualpakku.core.launchers.InstanceLoader
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.sync.InstanceSyncer
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LoaderVersionTest {
    private fun neo(project: String, range: String) = PackMod(project, project.replaceFirstChar { it.uppercase() }, listOf(
        ModInfo(project, "1.0", listOf(
            ModDependency("neoforge", listOf(range), RangeSyntax.MAVEN, mandatory = true),
            ModDependency("minecraft", listOf("[1.21.1,1.22)"), RangeSyntax.MAVEN, mandatory = true),
        ))))

    @Test
    fun `what mods need of NeoForge`() {
        val mods = listOf(neo("create", "[21.1.200,)"), neo("jei", "[21.1.0,)"), neo("old", "[21.1.100,21.1.250)"), neo("any", "*"))
        val needs = LoaderNeeds.of(mods, "neoforge")
        assertEquals(setOf("create", "jei", "old"), needs.map { it.projectId }.toSet())
        assertEquals(listOf("create"), LoaderNeeds.unmet(needs, "21.1.172").map { it.projectId })
        assertEquals(listOf("old"), LoaderNeeds.unmet(needs, "21.1.262").map { it.projectId })
        // newest first: the newest that fits everyone
        assertEquals("21.1.240", LoaderNeeds.fitting(needs, listOf("21.1.265", "21.1.240", "21.1.172")))
        assertNull(LoaderNeeds.fitting(needs + LoaderNeeds.of(listOf(neo("new", "[21.1.260,)")), "neoforge"), listOf("21.1.265", "21.1.240")))
        assertTrue(LoaderNeeds.of(mods, "fabric").isEmpty())
    }

    @Test
    fun `an update that needs a newer NeoForge`() {
        val report = CompatReport(
            current = listOf(neo("create", "[21.1.100,)"), neo("jei", "[21.1.0,)")),
            updated = mapOf("create" to neo("create", "[21.1.220,)")),
            loader = "neoforge" to "21.1.172",
        )
        assertTrue(report.loaderTooOld(emptySet()).isEmpty())
        assertEquals("[21.1.220,)", report.loaderTooOld(setOf("create")).single().range)
        assertEquals("21.1.230", LoaderNeeds.fitting(report.loaderNeeds(setOf("create")), listOf("21.1.230", "21.1.172")))
    }

    @Test
    fun `set the pack's loader version`() = runBlocking {
        val dir = Fixtures.copyOf("demo")
        PakkuPackEditor(PakkuPackRepository()).setLoaderVersion(PackId.of(dir), "fabric", "0.17.2").orFail()
        assertEquals("fabric" to "0.17.2", LoaderNeeds.packLoader(dir))
        assertTrue(PakkuPackEditor(PakkuPackRepository()).setLoaderVersion(PackId.of(dir), "neoforge", "21.1.1") is dev.visualpakku.core.Outcome.Failure)
    }

    @Test
    fun `set it in GDLauncher and Prism`() {
        val gd = Files.createTempDirectory("gd")
        Files.writeString(gd.resolve("instance.json"), """{"_version":1,"name":"Willy","game_configuration":{"version":{"release":"1.21.1","modloaders":[{"type":"Neoforge","version":"21.1.172"}]},"memory":4096},"notes":"x"}""")
        Files.createDirectories(gd.resolve("instance/mods"))
        val gdInstance = InstanceDiscovery().inspect(gd)!!
        assertTrue(InstanceLoader.canSet(gdInstance))
        InstanceLoader.set(gdInstance, "neoforge", "21.1.262").orFail()
        val again = InstanceDiscovery().inspect(gd)!!
        assertEquals("21.1.262", again.loaderVersion)
        assertTrue("\"memory\": 4096" in Files.readString(gd.resolve("instance.json")) && "\"notes\": \"x\"" in Files.readString(gd.resolve("instance.json")))

        val prism = Files.createTempDirectory("prism")
        Files.writeString(prism.resolve("instance.cfg"), "name=P\n")
        Files.writeString(prism.resolve("mmc-pack.json"), """{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.neoforged","version":"21.1.172","cachedVersion":"21.1.172"}],"formatVersion":1}""")
        Files.createDirectories(prism.resolve("minecraft"))
        val p = InstanceDiscovery().inspect(prism)!!
        InstanceLoader.set(p, "neoforge", "21.1.262").orFail()
        assertEquals("21.1.262", InstanceDiscovery().inspect(prism)!!.loaderVersion)
        assertFalse("cachedVersion" in Files.readString(prism.resolve("mmc-pack.json")))
    }

    @Test
    fun `the sync plan sets the instance's loader version`() = runBlocking {
        val dir = Fixtures.copyOf("demo")
        val pack = PakkuPackRepository().loadSummary(PackId.of(dir)).orFail()
        val root = Files.createTempDirectory("prism")
        Files.writeString(root.resolve("instance.cfg"), "name=P\n")
        Files.writeString(root.resolve("mmc-pack.json"), """{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.fabricmc.fabric-loader","version":"0.16.10"}],"formatVersion":1}""")
        Files.createDirectories(root.resolve("minecraft"))
        val syncer = InstanceSyncer()
        val older = syncer.plan(pack, InstanceDiscovery().inspect(root)!!).orFail()
        assertEquals("0.16.10", older.loader?.from); assertEquals("0.16.14", older.loader?.to)
        assertTrue(older.loader!!.canSet && !older.loader!!.downgrade)
        syncer.discard(older.token)

        Files.writeString(root.resolve("mmc-pack.json"), """{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.fabricmc.fabric-loader","version":"0.17.0"}],"formatVersion":1}""")
        val newer = syncer.plan(pack, InstanceDiscovery().inspect(root)!!).orFail()
        assertTrue(newer.loader!!.downgrade)
        syncer.discard(newer.token)
    }
}
