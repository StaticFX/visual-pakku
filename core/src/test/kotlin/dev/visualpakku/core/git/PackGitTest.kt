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
}
