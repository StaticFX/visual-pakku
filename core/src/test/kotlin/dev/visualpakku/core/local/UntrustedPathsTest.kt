package dev.visualpakku.core.local

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.base.BaseModpack
import dev.visualpakku.core.base.BaseStore
import dev.visualpakku.core.base.ModpackArchive
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.changes.ChangesetRunner
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.instances.GameInstance
import dev.visualpakku.core.instances.LauncherKind
import dev.visualpakku.core.issues.IgnoredIssue
import dev.visualpakku.core.issues.IgnoredIssues
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.orFail
import dev.visualpakku.core.pakku.PakkuPackEditor
import dev.visualpakku.core.pakku.PakkuPackRepository
import dev.visualpakku.core.pakku.PakkuProjectInstaller
import dev.visualpakku.core.sync.InstanceSyncer
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Paths from content someone else wrote (packs, archives, instances) never reach outside their folder. */
class UntrustedPathsTest {
    private fun outside(): Path = Files.createTempDirectory("outside").resolve("victim.txt").also { it.writeText("MINE") }

    @Test fun `plain relative paths only`() {
        for (ok in listOf("config/a.toml", "mods/x.jar", "a..b/c")) assertTrue(SafePaths.isPlainRelative(ok), ok)
        for (bad in listOf("", "../x", "a/../../x", "/etc/x", "\\x", "C:/x", "c:\\x", "c:x", "a\\..\\x"))
            assertFalse(SafePaths.isPlainRelative(bad), bad)
        for (git in listOf(".git/config", "a/.GIT/hooks/x", ".git./config", "git~1/config", ".git::\$INDEX_ALLOCATION/config", ".gitmodules"))
            assertTrue(SafePaths.touchesGit(git), git)
        assertFalse(SafePaths.touchesGit(".github/workflows/x.yml"))
    }

    @Test fun `a link on the way leaves the folder`() {
        val root = Files.createTempDirectory("root")
        val victim = outside()
        Files.createSymbolicLink(root.resolve("config"), victim.parent)
        Files.createSymbolicLink(root.resolve("leaf.txt"), victim)
        assertNull(SafePaths.inside(root, "config/victim.txt"))
        assertNull(SafePaths.inside(root, "config/new.txt"))
        assertNull(SafePaths.inside(root, "leaf.txt"))
        assertNotNull(SafePaths.inside(root, "plain/new.txt"))
        // writing replaces a link at the target instead of writing through it
        val target = root.resolve("leaf.txt")
        SafePaths.writeAtomically(target, "new")
        assertEquals("MINE", victim.readText())
        assertFalse(Files.isSymbolicLink(target))
    }

    @Test fun `archive overrides can't target the git folder or the pack's own files`() {
        val zip = Files.createTempFile("pack", ".mrpack")
        ZipOutputStream(Files.newOutputStream(zip)).use { z ->
            for (name in listOf("overrides/.git/config", "overrides/.GIT/HEAD", "overrides/pakku.json", "overrides/visualpakku-base.json",
                "overrides/../escape.txt", "overrides/config/ok.toml")) {
                z.putNextEntry(ZipEntry(name)); z.write("x".toByteArray()); z.closeEntry()
            }
        }
        val targets = ZipFile(zip.toFile()).use { ModpackArchive.overrideTargets(it, "overrides") }
        assertEquals(setOf("config/ok.toml"), targets.keys)
        val pack = Files.createTempDirectory("pack")
        assertFailsWith<IllegalArgumentException> { ModpackArchive.extract(zip, "overrides/.git/config", pack, ".git/config") }
        assertFalse(pack.resolve(".git").exists())
    }

    @Test fun `base record paths outside the pack are dropped`() {
        val pack = Files.createTempDirectory("pack")
        val abs = outside()
        BaseStore.write(pack, BaseModpack("modrinth", "p", name = "P", versionId = "v1", versionNumber = "1",
            files = mapOf("../victim.txt" to "x", abs.toString() to "x", ".git/config" to "x", "config/ok.toml" to "x")))
        assertEquals(setOf("config/ok.toml"), BaseStore.read(pack)!!.files.keys)
    }

    @Test fun `metadata writes replace a planted link instead of writing through it`() = runBlocking {
        val pack = Files.createTempDirectory("pack")
        val victim = outside()
        Files.createSymbolicLink(pack.resolve(BaseStore.FILE_NAME), victim)
        BaseStore.write(pack, BaseModpack("modrinth", "p", name = "P", versionId = "v1", versionNumber = "1"))
        assertEquals("MINE", victim.readText())

        // a .visualpakku folder that is a link: refused
        val other = Files.createTempDirectory("pack")
        Files.createSymbolicLink(other.resolve(".visualpakku"), victim.parent)
        assertFailsWith<IllegalArgumentException> { IgnoredIssues.write(other, listOf(IgnoredIssue("k", "t", 1))) }
        assertFalse(victim.parent.resolve("ignored-issues.json").exists())
    }

    @Test fun `a review refuses files behind a linked folder`() = runBlocking {
        val repo = PakkuPackRepository()
        val runner = ChangesetRunner(repo, PakkuPackEditor(repo), PakkuProjectInstaller())
        val dir = Fixtures.copyOf("demo")
        val victim = outside()
        Files.createSymbolicLink(dir.resolve("linked"), victim.parent)
        val r = runner.stage(PackId.of(dir), listOf(Change.EditConfig("linked/victim.txt", "STAGED", 1)))
        assertIs<Outcome.Failure>(r)
        assertEquals("MINE", victim.readText())
    }

    @Test fun `an instance's sync record can't name files outside the instance`() = runBlocking {
        val pack = PakkuPackRepository().loadSummary(PackId.of(Fixtures.copyOf("demo"))).orFail()
        val game = Files.createTempDirectory("instance")
        val victim = game.parent.resolve("victim-${System.nanoTime()}.txt").also { Files.writeString(it, "MINE") }
        game.resolve(".visualpakku").createDirectories()
        game.resolve(".visualpakku/sync.json").writeText("""{"files":{"../${victim.fileName}":{"group":"g","sha1":"00"}}}""")
        val plan = InstanceSyncer().plan(pack, GameInstance(LauncherKind.FOLDER, "i", game, game)).orFail()
        assertTrue(plan.changes.none { ".." in it.relPath || it.oldRelPath?.contains("..") == true }, plan.changes.toString())
        assertEquals("MINE", Files.readString(victim))
        Files.delete(victim)
    }
}
