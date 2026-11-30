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
import kotlin.test.assertTrue

/** A main remote plus mirrors: adding, pushing to all, their state, swapping, removing. */
class MirrorTest {
    private val git = PackGit()
    private val me = PackGit.Identity("Tester", "tester@example.com")

    private fun bareRemote(): String {
        val dir = Files.createTempDirectory("remote.git")
        Git.init().setBare(true).setDirectory(dir.toFile()).setInitialBranch("main").call().close()
        return dir.toUri().toString()
    }

    @Test fun `mirrors get every push and say how they stand`() = runTest {
        val main = bareRemote(); val backup = bareRemote()
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, main, null, me).orFail()

        val name = git.addMirror(pack, backup).orFail()
        assertEquals(listOf(true, false), git.remotes(pack).map { it.main })
        assertEquals(PackGit.MirrorState.BEHIND, git.mirrorStates(pack) { null }.orFail()[name])

        assertEquals(emptyMap(), git.pushMirrors(pack) { null }.orFail())
        assertEquals(PackGit.MirrorState.IN_SYNC, git.mirrorStates(pack) { null }.orFail()[name])

        pack.resolve("pakku.json").writeText(pack.resolve("pakku.json").readText().replace("0.1.0", "0.2.0"))
        git.commit(pack, "Bump", me).orFail()
        assertEquals(PackGit.MirrorState.BEHIND, git.mirrorStates(pack) { null }.orFail()[name])
        git.push(pack, null).orFail()
        git.pushMirrors(pack) { null }.orFail()
        assertEquals(PackGit.MirrorState.IN_SYNC, git.mirrorStates(pack) { null }.orFail()[name])

        // the mirror becomes the main remote: the addresses swap
        git.makeMain(pack, name).orFail()
        assertEquals(backup, git.remotes(pack).first { it.main }.url)
        assertEquals(main, git.remotes(pack).first { !it.main }.url)

        git.removeRemote(pack, name).orFail()
        assertEquals(1, git.remotes(pack).size)
    }

    @Test fun `an unreachable mirror doesn't stop the others`() = runTest {
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, bareRemote(), null, me).orFail()
        val gone = git.addMirror(pack, Files.createTempDirectory("x").toUri().toString() + "gone.git").orFail()
        val ok = git.addMirror(pack, bareRemote()).orFail()
        val failed = git.pushMirrors(pack) { null }.orFail()
        assertTrue(gone in failed && ok !in failed, failed.toString())
        assertEquals(PackGit.MirrorState.UNREACHABLE, git.mirrorStates(pack) { null }.orFail()[gone])
    }
}
