package dev.visualpakku.core.resync

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.config.AppConfig
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuBootstrap
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import kotlinx.coroutines.runBlocking
import java.net.URI
import java.nio.file.Files
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResyncIntegrationTest {
    @Test
    fun `a local jar that is on Modrinth becomes a platform project again`() = runBlocking {
        if (System.getenv("NETWORK_TESTS") != "1") return@runBlocking
        PakkuBootstrap.configure(AppConfig(null, Files.createTempDirectory("data")))
        val repo = PakkuPackRepository()
        val dir = Fixtures.copyOf("demo")
        val id = PackId.of(dir)
        val ferrite = repo.loadDetails(id).orFail().projects.first { it.name == "FerriteCore" }
        // the real jar, as if someone had dropped it in by hand
        val url = Regex("\"url\"\\s*:\\s*\"(https://cdn\\.modrinth\\.com[^\"]*ferritecore[^\"]*)\"").find(dir.resolve("pakku-lock.json").readText())!!.groupValues[1]
        val jar = dir.resolve(".pakku/overrides/mods").createDirectories().resolve(url.substringAfterLast('/'))
        URI(url).toURL().openStream().use { Files.copy(it, jar) }
        PakkuPackEditor(repo).remove(id, setOf(ferrite.id)).orFail()
        assertTrue(repo.loadDetails(id).orFail().projects.none { it.name == "FerriteCore" && !it.isLocal })

        val resync = PackResync { false }
        val result = resync.analyze(id).orFail()
        println("RESYNC findings=" + result.findings + " notes=" + result.notes)
        val finding = result.findings.filterIsInstance<ResyncFinding.LocalFileOnPlatform>().single()
        assertEquals("FerriteCore", finding.name)

        resync.apply(id, finding.key).orFail()
        val after = repo.loadDetails(id).orFail().projects
        assertTrue(after.any { it.name == "FerriteCore" && !it.isLocal }, "back as a Modrinth project")
        assertTrue(!jar.exists(), "local copy removed")
    }
}
