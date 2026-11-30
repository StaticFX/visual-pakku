package dev.visualpakku.core.search

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.Platform
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.pakku.PakkuProjectInstaller
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitHubReleasesTest {
    private val network = System.getenv("NETWORK_TESTS") == "1"

    @Test
    fun `what people paste`() {
        assertEquals("o/r" to null, GitHubReleases.parse("o/r"))
        assertEquals("Fallen-Breath/tweakermore" to null, GitHubReleases.parse("https://github.com/Fallen-Breath/tweakermore"))
        assertEquals("Fallen-Breath/tweakermore" to null, GitHubReleases.parse("github.com/Fallen-Breath/tweakermore.git/"))
        assertEquals("Fallen-Breath/tweakermore" to "v3.33.2", GitHubReleases.parse("https://github.com/Fallen-Breath/tweakermore/releases/tag/v3.33.2"))
        assertEquals("o/r" to "1.2", GitHubReleases.parse("o/r@1.2"))
        assertEquals("o/r" to null, GitHubReleases.parse("git@github.com:o/r.git"))
        assertNull(GitHubReleases.parse("sodium"))
        assertNull(GitHubReleases.parse("https://modrinth.com/mod/sodium"))
    }

    @Test
    fun `the file that fits the pack`() {
        val r = GitHubRelease("v1", "v1", false, null, listOf(
            GitHubAsset("lithium-neoforge-0.26.4+mc1.21.1.jar", 1), GitHubAsset("lithium-fabric-0.26.4+mc1.20.1.jar", 1),
            GitHubAsset("lithium-fabric-0.26.4+mc1.21.1.jar", 1)))
        assertEquals("lithium-fabric-0.26.4+mc1.21.1.jar", GitHubReleases.suggest(r, "1.21.1", "fabric")?.name)
        assertEquals("lithium-neoforge-0.26.4+mc1.21.1.jar", GitHubReleases.suggest(r, "1.21.1", "neoforge")?.name)
        val perVersion = GitHubRelease("v1", "v1", false, null, listOf(GitHubAsset("tm-mc1.20.1.jar", 1), GitHubAsset("tm-mc1.21.1.jar", 1)))
        assertEquals("tm-mc1.21.1.jar", GitHubReleases.suggest(perVersion, "1.21.1", "fabric")?.name)
        assertTrue(!GitHubReleases.usable("x-sources.jar") && !GitHubReleases.usable("LICENSE.md") && GitHubReleases.usable("pack.zip"))
    }

    @Test
    fun `choice round trip`() {
        val p = GitHubProject("o/r", "R", "", "o", null, "", emptyList())
        val hit = GitHubReleases.hitFor(p, GitHubRelease("v1+x", "v1", false, null, emptyList()), GitHubAsset("r-1.jar", 1))
        assertEquals(Triple("o/r", "v1+x", "r-1.jar"), GitHubReleases.choiceOf(hit.slugs.getValue(Platform.GITHUB)))
    }

    @Test
    fun `add a mod from a GitHub release to a Modrinth pack`() = runBlocking {
        if (!network) return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val (project, tag) = GitHubReleases().lookup("https://github.com/Fallen-Breath/tweakermore/releases/tag/v3.33.2").orFail()
        assertEquals("v3.33.2", tag)
        val release = project.releases.first { it.tag == tag }
        val file = assertNotNull(GitHubReleases.suggest(release, "1.21.1", "fabric"))
        assertEquals("tweakermore-v3.33.2-mc1.21.1.jar", file.name)

        val dir = Fixtures.copyOf("demo")
        val installer = PakkuProjectInstaller()
        val plan = installer.planAddition(PackId.of(dir), GitHubReleases.hitFor(project, release, file), ProjectKind.MOD).orFail()
        println("plan: ${plan.root} deps=${plan.dependencies} warnings=${plan.warnings}")
        assertEquals(file.name, plan.root.fileName)
        installer.applyAddition(PackId.of(dir), plan.token).orFail()

        val added = PakkuPackRepository().loadDetails(PackId.of(dir)).orFail().projects.single { it.slugs.containsKey(Platform.GITHUB) }
        assertEquals("Fallen-Breath/tweakermore", added.slugs[Platform.GITHUB])
        assertEquals(file.name, added.fileName)

        // it reaches the game: exported as .mrpack and synced into a launcher instance
        val pack = PakkuPackRepository().loadSummary(PackId.of(dir)).orFail()
        dev.visualpakku.core.export.PackExporter().export(PackId.of(dir), dev.visualpakku.core.export.ExportFormat.MODRINTH, Files.createTempDirectory("out")).orFail()
        val root = Files.createTempDirectory("prism")
        Files.writeString(root.resolve("instance.cfg"), "name=GH\n")
        Files.writeString(root.resolve("mmc-pack.json"), """{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.fabricmc.fabric-loader","version":"0.16.14"}]}""")
        Files.createDirectories(root.resolve("minecraft"))
        val instance = dev.visualpakku.core.instances.InstanceDiscovery().inspect(root)!!
        val syncer = dev.visualpakku.core.sync.InstanceSyncer()
        syncer.apply(syncer.plan(pack, instance).orFail().token).orFail()
        assertTrue(Files.size(instance.gameDir.resolve("mods/${file.name}")) > 10_000)
    }
}
