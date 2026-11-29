package dev.visualpakku.core.curseforge

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.model.ProjectKind
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CurseForgeLinkTest {
    @Test
    fun `reads slug and file id from links`() {
        assertEquals(CurseForgeLink.Target("jei", null), CurseForgeLink.parse("https://www.curseforge.com/minecraft/mc-mods/jei"))
        assertEquals(CurseForgeLink.Target("jei", 123L), CurseForgeLink.parse("https://www.curseforge.com/minecraft/mc-mods/jei/files/123"))
        assertEquals(CurseForgeLink.Target("jei", 123L), CurseForgeLink.parse("www.curseforge.com/minecraft/mc-mods/jei/download/123/"))
        assertEquals(CurseForgeLink.Target("jei", null), CurseForgeLink.parse(" jei "))
    }

    @Test
    fun `builds a CurseForge project for a file without an API key`() = runBlocking {
        if (System.getenv("NETWORK_TESTS") != "1") return@runBlocking
        val bytes = "not really a jar".toByteArray()
        val r = CurseForgeLink.projectFor("https://www.curseforge.com/minecraft/mc-mods/jei/files/9885462", ProjectKind.MOD, "whatever.jar", bytes)
        val project = assertIs<Outcome.Ok<teksturepako.pakku.api.projects.Project>>(r).value
        assertEquals("238222", project.id["curseforge"])
        val file = project.files.single()
        assertEquals("9885462", file.id)
        assertEquals("238222", file.parentId)
        assertEquals("https://edge.forgecdn.net/files/9885/462/${file.fileName}", file.url)
        // a file that isn't one of the project's files is refused
        assertIs<Outcome.Failure>(CurseForgeLink.projectFor("jei", ProjectKind.MOD, "nope.jar", bytes))
    }
}

class CurseForgeLinkResyncTest {
    @Test
    fun `a local file becomes a CurseForge project in the pack`() = runBlocking {
        if (System.getenv("NETWORK_TESTS") != "1") return@runBlocking
        val id = dev.visualpakku.core.model.PackId.of(dev.visualpakku.core.Fixtures.copyOf("demo"))
        val repo = dev.visualpakku.core.pakku.PakkuPackRepository()
        val editor = dev.visualpakku.core.pakku.PakkuPackEditor(repo)
        val jar = java.nio.file.Files.createTempDirectory("cf").resolve("jei-26.3-neoforge-31.24.0.132.jar")
        java.nio.file.Files.write(jar, "local copy".toByteArray())
        (editor.addLocalFile(id, jar, ProjectKind.MOD, dev.visualpakku.core.model.Side.BOTH) as Outcome.Ok)
        val local = (repo.loadDetails(id) as Outcome.Ok).value.projects.first { it.isLocal && it.fileName == jar.fileName.toString() }

        val resync = dev.visualpakku.core.resync.PackResync(hasCurseForgeKey = { false })
        val finding = assertIs<Outcome.Ok<dev.visualpakku.core.resync.ResyncFinding>>(
            resync.lookup(id, local.id, dev.visualpakku.core.model.Platform.CURSEFORGE, "https://www.curseforge.com/minecraft/mc-mods/jei")).value
        assertIs<Outcome.Ok<String>>(resync.apply(id, finding.key))

        val after = (repo.loadDetails(id) as Outcome.Ok).value.projects
        // the demo pack has JEI from Modrinth already: the CurseForge side joins that project
        val jei = after.first { it.slugs[dev.visualpakku.core.model.Platform.CURSEFORGE] == "jei" }
        assertEquals(false, jei.isLocal)
        assertEquals("jei", jei.slugs[dev.visualpakku.core.model.Platform.MODRINTH])
        assertEquals(true, after.none { it.isLocal && it.fileName == jar.fileName.toString() }, "local copy removed")
    }

    @Test
    fun `a browser download becomes a CurseForge project`() = runBlocking {
        if (System.getenv("NETWORK_TESTS") != "1") return@runBlocking
        val id = dev.visualpakku.core.model.PackId.of(dev.visualpakku.core.Fixtures.copyOf("demo"))
        val repo = dev.visualpakku.core.pakku.PakkuPackRepository()
        val file = java.nio.file.Files.createTempDirectory("dl").resolve("some-download.jar")
        java.nio.file.Files.write(file, "downloaded".toByteArray())
        val resync = dev.visualpakku.core.resync.PackResync(hasCurseForgeKey = { false })
        val key = assertIs<Outcome.Ok<String>>(resync.prepareCurseForgeDownload(file, "jei", 9885462L, ProjectKind.MOD)).value
        assertIs<Outcome.Ok<String>>(resync.apply(id, key))
        val jei = (repo.loadDetails(id) as Outcome.Ok).value.projects.first { it.slugs[dev.visualpakku.core.model.Platform.CURSEFORGE] == "jei" }
        assertEquals(false, jei.isLocal)
    }
}
