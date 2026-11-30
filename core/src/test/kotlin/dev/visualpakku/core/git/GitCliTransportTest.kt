package dev.visualpakku.core.git

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.api.Git
import java.nio.file.Files
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The network steps over the installed git (skipped where there is none). */
class GitCliTransportTest {
    private val cli = GitCli.detect()
    private val me = PackGit.Identity("Tester", "tester@example.com")

    private fun bareRemote(): String {
        val dir = Files.createTempDirectory("remote.git")
        Git.init().setBare(true).setDirectory(dir.toFile()).setInitialBranch("main").call().close()
        return dir.toUri().toString()
    }

    @Test fun `push, clone, pull and inspect through the installed git`() = runTest {
        if (cli == null) return@runTest
        val git = PackGit(cli = { cli }, defaultTransport = { GitTransport.CLI })
        val remote = bareRemote()
        val pack = Fixtures.copyOf("demo")

        git.initAndPush(pack, remote, null, me).orFail()
        assertTrue(git.status(pack).orFail().hasUpstream)

        val other = Files.createTempDirectory("clone").resolve("pack")
        git.clone(remote, other, null).orFail()
        other.resolve("pakku.json").writeText(other.resolve("pakku.json").readText().replace("0.1.0", "0.2.0"))
        git.commit(other, "Bump", me).orFail()
        git.push(other, null).orFail()

        assertEquals(1, git.status(pack, fetch = true).orFail().behind)
        git.pull(pack, null, me).orFail()
        assertTrue(pack.resolve("pakku.json").readText().contains("0.2.0"))

        val info = git.inspectRemote(Fixtures.copyOf("demo"), remote, null).orFail()
        assertFalse(info.isEmpty)
        assertEquals(listOf("main"), info.branches)
    }

    @Test fun `a repo remembers its own transfer`() = runTest {
        val git = PackGit(cli = { cli }, defaultTransport = { GitTransport.BUILTIN })
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, bareRemote(), null, me).orFail()
        assertNull(git.repoTransport(pack))
        assertEquals(GitTransport.BUILTIN, git.transportOf(pack))
        git.setRepoTransport(pack, GitTransport.CLI).orFail()
        assertEquals(GitTransport.CLI, git.transportOf(pack))
        git.setRepoTransport(pack, null).orFail()
        assertEquals(GitTransport.BUILTIN, git.transportOf(pack))
    }

    @Test fun `ssh remotes and readable errors`() {
        assertTrue(GitCli.isSsh("git@github.com:o/r.git"))
        assertTrue(GitCli.isSsh("ssh://git@git.example.com:2222/o/r.git"))
        assertFalse(GitCli.isSsh("https://github.com/o/r.git"))
        assertTrue("SSH" in GitCli.explain("Host key verification failed.\nfatal: Could not read from remote repository."))
        assertTrue("SSH" in GitCli.explain("git@git.example.com: Permission denied (publickey).\nfatal: Could not read from remote repository."))
        assertTrue("git" in GitCli.explain("fatal: could not read Username for 'https://x': terminal prompts disabled"))
    }
}
