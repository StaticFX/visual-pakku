package dev.visualpakku.core.git

import dev.visualpakku.core.CoreError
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

/** When an upload is rejected: get theirs then upload, or overwrite online, but only over what was seen. */
class PushRejectedTest {
    private val git = PackGit()
    private val me = PackGit.Identity("Tester", "tester@example.com")

    private fun bareRemote(): String {
        val dir = Files.createTempDirectory("remote.git")
        Git.init().setBare(true).setDirectory(dir.toFile()).setInitialBranch("main").call().close()
        return dir.toUri().toString()
    }

    /** A commit that writes [file] (separate files per side, so pulling merges without a conflict). */
    private suspend fun write(dir: java.nio.file.Path, file: String, text: String) {
        dir.resolve(file).also { Files.createDirectories(it.parent) }.writeText(text)
        git.commit(dir, "Write $file", me).orFail()
    }

    @Test fun `rejected, then pull and upload`() = runTest {
        val remote = bareRemote()
        val mine = Fixtures.copyOf("demo")
        git.initAndPush(mine, remote, null, me).orFail()
        val theirs = Files.createTempDirectory("c").resolve("pack")
        git.clone(remote, theirs, null).orFail()

        write(theirs, "config/theirs.toml", "a = 1\n"); git.push(theirs, null).orFail()
        write(mine, "config/mine.toml", "b = 2\n")
        val rejected = git.push(mine, null)
        assertIs<Outcome.Failure>(rejected)
        assertEquals(GitProblem.DIVERGED, (rejected.error as CoreError.Git).problem)

        git.pull(mine, null, me).orFail()
        git.push(mine, null).orFail()
        assertTrue(Files.exists(mine.resolve("config/theirs.toml")) && Files.exists(mine.resolve("config/mine.toml")))
    }

    @Test fun `overwrite online only over what was seen`() = runTest {
        val remote = bareRemote()
        val mine = Fixtures.copyOf("demo")
        git.initAndPush(mine, remote, null, me).orFail()
        val theirs = Files.createTempDirectory("c").resolve("pack")
        git.clone(remote, theirs, null).orFail()

        write(theirs, "config/theirs.toml", "a = 1\n"); git.push(theirs, null).orFail()
        write(mine, "config/mine.toml", "b = 2\n")
        git.status(mine, fetch = true).orFail()          // seen: their commit
        git.push(mine, null, overwrite = true).orFail()   // replaces it
        val check = Files.createTempDirectory("c").resolve("check")
        git.clone(remote, check, null).orFail()
        assertTrue(Files.exists(check.resolve("config/mine.toml")) && !Files.exists(check.resolve("config/theirs.toml")))

        // something new online after the last fetch: overwriting is refused instead of losing it
        val third = Files.createTempDirectory("c").resolve("third")
        git.clone(remote, third, null).orFail()
        write(third, "config/third.toml", "c = 3\n"); git.push(third, null).orFail()
        write(mine, "config/mine2.toml", "d = 4\n")
        assertIs<Outcome.Failure>(git.push(mine, null, overwrite = true))
    }
}