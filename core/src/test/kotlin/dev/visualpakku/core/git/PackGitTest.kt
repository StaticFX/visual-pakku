package dev.visualpakku.core.git

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.api.Git
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PackGitTest {
    private val git = PackGit()
    private val me = PackGit.Identity("Tester", "tester@example.com")

    private fun bareRemote(): String {
        val dir = Files.createTempDirectory("remote.git")
        Git.init().setBare(true).setDirectory(dir.toFile()).setInitialBranch("main").call().close()
        return dir.toUri().toString()
    }

    @Test
    fun `not a repo`() = runTest {
        assertEquals(false, git.status(Fixtures.copyOf("demo")).orFail().isRepo)
    }

    @Test
    fun `init, commit, push, clone, pull round trip`() = runTest {
        val remote = bareRemote()
        val pack = Fixtures.copyOf("demo")

        git.initAndPush(pack, remote, "unused-token", me).orFail()
        var s = git.status(pack).orFail()
        assertTrue(s.isRepo && s.isClean && s.hasUpstream, s.toString())
        assertEquals("main", s.branch)
        assertTrue(pack.resolve(".gitignore").readText().contains("build/"))

        // local change -> commit -> ahead 1 -> push -> ahead 0
        pack.resolve("pakku.json").writeText(pack.resolve("pakku.json").readText().replace("Demo Pack", "Demo Pack 2"))
        s = git.status(pack).orFail()
        assertEquals(FileChange.MODIFIED, s.changes["pakku.json"])
        git.commit(pack, "Rename", me).orFail()
        assertEquals(1, git.status(pack).orFail().ahead)
        git.push(pack, "unused-token").orFail()
        assertEquals(0, git.status(pack).orFail().ahead)

        // a second machine clones, changes and pushes
        val other = Files.createTempDirectory("clone").resolve("pack")
        git.clone(remote, other, null).orFail()
        assertTrue(other.resolve("pakku-lock.json").readText().isNotBlank())
        other.resolve("pakku.json").writeText(other.resolve("pakku.json").readText().replace("0.1.0", "0.2.0"))
        git.commit(other, "Bump", me).orFail()
        git.push(other, "unused-token").orFail()

        // first machine sees it after fetch and pulls
        assertEquals(1, git.status(pack, fetch = true).orFail().behind)
        git.pull(pack, null).orFail()
        assertTrue("0.2.0" in pack.resolve("pakku.json").readText())
        assertEquals("Bump", git.status(pack).orFail().recent.first().message)

        // diverged: other pushes again, first commits without pulling -> push rejected with a helpful message
        other.resolve("pakku.json").writeText(other.resolve("pakku.json").readText().replace("0.2.0", "0.3.0"))
        git.commit(other, "Bump again", me).orFail()
        git.push(other, "unused-token").orFail()
        pack.resolve("new.txt").writeText("x")
        git.commit(pack, "Local", me).orFail()
        val rejected = git.push(pack, "unused-token")
        assertIs<Outcome.Failure>(rejected)
        assertTrue("Pull" in rejected.error.message, rejected.error.message)

        // pull creates a merge commit (no conflict: different files), then the push goes through
        git.pull(pack, null).orFail()
        git.push(pack, "unused-token").orFail()
        val after = git.status(pack, fetch = true).orFail()
        assertEquals(0, after.ahead); assertEquals(0, after.behind)
    }

    @Test
    fun `branches - create, switch, merge, delete, remote checkout`() = runTest {
        val remote = bareRemote()
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, remote, "t", me).orFail()

        git.createBranch(pack, "experiment").orFail()
        pack.resolve("pakku.json").writeText(pack.resolve("pakku.json").readText().replace("Demo Pack", "Experiment"))
        git.commit(pack, "Try something", me).orFail()
        git.push(pack, "t").orFail()

        // dirty tree blocks switching
        pack.resolve("pakku.json").writeText(pack.resolve("pakku.json").readText() + " ")
        assertIs<Outcome.Failure>(git.checkout(pack, "main"))
        git.commit(pack, "wip", me).orFail()

        git.checkout(pack, "main").orFail()
        assertTrue("Experiment" !in pack.resolve("pakku.json").readText(), "main has the old name")
        assertIs<Outcome.Failure>(git.deleteBranch(pack, "experiment"), "unmerged branch is protected")

        git.mergeBranch(pack, "experiment", me).orFail()
        assertTrue("Experiment" in pack.resolve("pakku.json").readText())
        git.deleteBranch(pack, "experiment").orFail()
        assertEquals(listOf("main"), git.branches(pack).orFail().local)

        // a clone sees the pushed branch as remote-only and can check it out
        val other = Files.createTempDirectory("clone").resolve("p")
        git.clone(remote, other, null).orFail()
        val info = git.branches(other).orFail()
        assertTrue("experiment" in info.remoteOnly, info.toString())
        git.checkout(other, "experiment").orFail()
        assertEquals("experiment", git.status(other).orFail().branch)
        assertTrue(git.status(other).orFail().hasUpstream)
    }

    @Test
    fun `dates added come from the lock file history`() = runTest {
        val pack = Fixtures.copyOf("demo")
        assertTrue(git.addedDates(pack).orFail().isEmpty(), "no repo, no dates")
        git.initAndPush(pack, bareRemote(), "unused-token", me).orFail()
        val first = git.addedDates(pack).orFail()
        val lock = pack.resolve("pakku-lock.json")
        val someId = Regex("\"pakku_id\"\\s*:\\s*\"([^\"]+)\"").find(lock.readText())!!.groupValues[1]
        assertTrue(someId in first)

        // a project that appears later gets the later commit's date; the others keep theirs
        lock.writeText(lock.readText().replace("\"$someId\"", "\"brand-new-id\""))
        git.commit(pack, "Add a project", me).orFail()
        val second = git.addedDates(pack).orFail()
        assertTrue(second.getValue("brand-new-id") >= first.values.max())
        assertEquals(first.getValue(someId), second.getValue(someId), "history keeps the original date")
    }

    @Test
    fun `pack icon is stored inside the pack`() {
        val pack = Fixtures.copyOf("demo")
        val img = Files.createTempFile("icon", ".png").also { Files.write(it, byteArrayOf(1, 2, 3)) }
        kotlin.test.assertNull(dev.visualpakku.core.library.PackIcon.of(pack))
        dev.visualpakku.core.library.PackIcon.set(pack, img)
        assertEquals(pack.resolve(".visualpakku/icon.png"), dev.visualpakku.core.library.PackIcon.of(pack))
        dev.visualpakku.core.library.PackIcon.remove(pack)
        kotlin.test.assertNull(dev.visualpakku.core.library.PackIcon.of(pack))
        assertTrue(!dev.visualpakku.core.library.PackIcon.isSupported(java.nio.file.Path.of("x.exe")))
    }
}
