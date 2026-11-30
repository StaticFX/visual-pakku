package dev.visualpakku.core.git

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.api.Git
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Another remote by URL: checking it, pointing a pack at it, and what SSH needs. */
class GitRemoteTest {
    private val me = PackGit.Identity("Tester", "tester@example.com")

    private fun bareRemote(): String {
        val dir = Files.createTempDirectory("remote.git")
        Git.init().setBare(true).setDirectory(dir.toFile()).setInitialBranch("main").call().close()
        return dir.toUri().toString()
    }

    @Test fun `check a remote before using it`() = runTest {
        val git = PackGit()
        val remote = bareRemote()
        assertEquals(emptyList(), git.checkRemote(remote, null).orFail(), "a new, empty repo")
        git.initAndPush(Fixtures.copyOf("demo"), remote, null, me).orFail()
        assertEquals(listOf("main"), git.checkRemote(remote, null).orFail())
        assertIs<Outcome.Failure>(git.checkRemote(Files.createTempDirectory("nothing").toUri().toString() + "missing.git", null))
    }

    @Test fun `move a pack to another remote`() = runTest {
        val git = PackGit()
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, bareRemote(), null, me).orFail()
        val moved = bareRemote()
        git.setRemote(pack, moved).orFail()
        git.push(pack, null).orFail()
        assertEquals(moved, git.status(pack).orFail().remoteUrl)
        assertEquals(listOf("main"), git.checkRemote(moved, null).orFail())
    }

    @Test fun `ssh needs the installed git`() = runTest {
        val r = PackGit(cli = { null }).checkRemote("git@git.example.com:me/pack.git", null)
        assertIs<Outcome.Failure>(r)
        assertTrue("git" in r.error.message)
    }

    @Test fun `ssh remotes and readable errors`() {
        assertTrue(GitCli.isSsh("git@github.com:o/r.git"))
        assertTrue(GitCli.isSsh("ssh://git@git.example.com:2222/o/r.git"))
        assertFalse(GitCli.isSsh("https://github.com/o/r.git"))
        assertTrue("SSH" in GitCli.explain("Host key verification failed.\nfatal: Could not read from remote repository."))
        assertTrue("SSH" in GitCli.explain("git@git.example.com: Permission denied (publickey).\nfatal: Could not read from remote repository."))
        assertTrue("git" in GitCli.explain("fatal: could not read Username for 'https://x': terminal prompts disabled"))
    }

    @Test fun `the installed git answers`() {
        val cli = GitCli.detect() ?: return
        assertTrue(cli.version.isNotBlank())
        assertTrue(cli.run(null, "--version").startsWith("git version"))
    }
}
