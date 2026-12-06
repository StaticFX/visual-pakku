package dev.visualpakku.core.studio

import dev.visualpakku.core.git.PackGit
import dev.visualpakku.core.orFail
import dev.visualpakku.core.studio.release.StudioReleases
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.*

/** A release is a tag with notes; the release folder holds exactly that version, work in progress never. */
class StudioReleasesTest {
    private val who = PackGit.Identity("Maker", "maker@example.com")
    private fun lock(vararg mods: Pair<String, String>) = """{"projects":[""" + mods.joinToString(",") { (n, f) ->
        """{"pakku_id":"$n","name":{"modrinth":"$n"},"files":[{"file_name":"$f"}]}""" } + "]}"

    @Test fun `release, export, changes since, next release`() = runTest {
        val dir = Files.createTempDirectory("project")
        val out = Files.createTempDirectory("release")
        dir.resolve("pakku.json").writeText("{\n    \"name\": \"P\",\n    \"version\": \"0.1.0\"\n}\n")
        dir.resolve("pakku-lock.json").writeText(lock("sodium" to "sodium-1.jar", "lithium" to "lithium-1.jar"))
        dir.resolve("config").toFile().mkdirs(); dir.resolve("config/a.toml").writeText("a = 1\n")

        assertEquals(emptyList(), StudioReleases.releases(dir))
        assertEquals(listOf("1.0.0", "0.1.0"), StudioReleases.suggestions(null))
        val r1 = StudioReleases.release(dir, "1.0.0", "First!", who, mapOf("config/bcc-common.toml" to "modpackVersion = \"1.0.0\"\n"), out).orFail()
        assertEquals("v1.0.0", r1.tag); assertEquals("First!", r1.notes)
        assertTrue("\"version\": \"1.0.0\"" in dir.resolve("pakku.json").readText(), "the version is written into pakku.json")
        assertEquals("a = 1\n", out.resolve("config/a.toml").readText())
        assertTrue(out.resolve("config/bcc-common.toml").exists(), "release hooks' files are in the release")
        assertFalse(out.resolve(".git").exists())

        // work in progress: not in the release folder
        dir.resolve("pakku-lock.json").writeText(lock("sodium" to "sodium-2.jar", "iris" to "iris-1.jar"))
        dir.resolve("config/a.toml").toFile().delete()
        assertTrue(out.resolve("config/a.toml").exists())
        val changes = StudioReleases.changesSince(dir, "v1.0.0")
        assertEquals(listOf("iris"), changes.added); assertEquals(listOf("lithium"), changes.removed); assertEquals(listOf("sodium"), changes.updated)
        assertEquals(1, changes.otherFiles)
        assertTrue("### Added\n- iris" in changes.markdown())

        assertEquals(listOf("1.0.1", "1.1.0", "2.0.0"), StudioReleases.suggestions("1.0.0"))
        StudioReleases.release(dir, "1.1.0", changes.markdown(), who, emptyMap(), out).orFail()
        assertFalse(out.resolve("config/a.toml").exists(), "a file the new release doesn't have is gone from the folder")
        assertEquals(listOf("1.1.0", "1.0.0"), StudioReleases.releases(dir).map { it.version })
        assertTrue(StudioReleases.changesSince(dir, "v1.1.0").isEmpty)
    }

    @Test fun `a version can't be released twice`() = runTest {
        val dir = Files.createTempDirectory("project")
        dir.resolve("pakku.json").writeText("{\"version\": \"1\"}")
        StudioReleases.release(dir, "1.0.0", "", who, emptyMap(), Files.createTempDirectory("r")).orFail()
        assertIs<dev.visualpakku.core.Outcome.Failure>(StudioReleases.release(dir, "1.0.0", "", who, emptyMap(), Files.createTempDirectory("r")))
    }
}
