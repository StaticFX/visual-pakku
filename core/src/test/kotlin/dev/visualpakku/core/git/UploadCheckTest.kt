package dev.visualpakku.core.git

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import dev.visualpakku.core.share.RepoVisibility
import dev.visualpakku.core.share.ShareAcknowledgements
import dev.visualpakku.core.share.UploadGuard
import dev.visualpakku.core.share.Visibility
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.treewalk.TreeWalk
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Uploads with jars whose own information doesn't allow sharing: stopped for public repositories, or kept local. */
class UploadCheckTest {
    private val me = PackGit.Identity("Tester", "tester@example.com")

    private fun bareRemote(): Pair<Path, String> {
        val dir = Files.createTempDirectory("remote.git")
        Git.init().setBare(true).setDirectory(dir.toFile()).setInitialBranch("main").call().close()
        return dir to dir.toUri().toString()
    }

    private fun jar(pack: Path, name: String, license: String): String {
        val rel = ".pakku/overrides/mods/$name"
        val file = pack.resolve(rel).also { it.parent.createDirectories() }
        ZipOutputStream(Files.newOutputStream(file)).use { z ->
            z.putNextEntry(ZipEntry("META-INF/neoforge.mods.toml"))
            z.write("modLoader=\"javafml\"\nlicense=\"$license\"\n[[mods]]\nmodId=\"${name.substringBefore('-')}\"\n".toByteArray())
            z.closeEntry()
        }
        return rel
    }

    private fun filesOnRemote(remote: Path): Set<String> = Git.open(remote.toFile()).use { g ->
        val head = g.repository.resolve("refs/heads/main") ?: return emptySet()
        buildSet { TreeWalk(g.repository).use { tw -> tw.addTree(g.repository.parseCommit(head).tree); tw.isRecursive = true; while (tw.next()) add(tw.pathString) } }
    }

    private fun guard(vis: Visibility) = UploadGuard({ RepoVisibility(vis) }, ShareAcknowledgements(Files.createTempFile("acks", ".jsonl")))

    @Test fun `a public repository gets nothing until the user picks, and cancel uploads nothing`() = runBlocking {
        val guard = guard(Visibility.PUBLIC)
        val git = PackGit(uploadGuard = guard)
        val pack = Fixtures.copyOf("demo")
        val (remoteDir, remote) = bareRemote()
        jar(pack, "examplemod-1.0.jar", "All Rights Reserved")
        launch { guard.pending.first { it != null }!!.let { r ->
            assertEquals(listOf("examplemod-1.0.jar"), r.files.map { it.name })
            guard.answer(UploadGuard.Answer.Cancel)
        } }
        assertIs<Outcome.Failure>(git.initAndPush(pack, remote, null, me))
        assertEquals(emptySet(), filesOnRemote(remoteDir), "nothing was pushed")
    }

    @Test fun `keep on this computer - the files leave every new version, go to gitignore, and the rest is uploaded`() = runBlocking {
        val guard = guard(Visibility.PUBLIC)
        val git = PackGit(uploadGuard = guard)
        val pack = Fixtures.copyOf("demo")
        val (remoteDir, remote) = bareRemote()
        val open = jar(pack, "openmod-1.0.jar", "MIT")
        git.initAndPush(pack, remote, null, me).orFail()   // only an open one: no question
        val arr = jar(pack, "examplemod-1.0.jar", "All Rights Reserved")
        git.commit(pack, "Add examplemod", me).orFail()
        Files.writeString(pack.resolve("notes.txt"), "more")
        git.commit(pack, "Notes", me).orFail()
        launch { guard.pending.first { it != null }; guard.answer(UploadGuard.Answer.KeepLocal) }
        git.push(pack, null).orFail()

        val online = filesOnRemote(remoteDir)
        assertTrue(open in online && "notes.txt" in online)
        assertFalse(arr in online, "the not-shareable jar stayed here")
        assertTrue(pack.resolve(arr).exists(), "and on disk")
        assertTrue("/$arr" in pack.resolve(".gitignore").readText())
        // no version on the server has it
        Git.open(remoteDir.toFile()).use { g ->
            g.log().call().forEach { c -> TreeWalk.forPath(g.repository, arr, c.tree)?.let { error("${c.shortMessage} still has it") } }
        }
    }

    @Test fun `private repository - uploaded after the confirmation, not asked again for the same files`() = runBlocking {
        val guard = guard(Visibility.PRIVATE)
        val git = PackGit(uploadGuard = guard)
        val pack = Fixtures.copyOf("demo")
        val (remoteDir, remote) = bareRemote()
        val arr = jar(pack, "examplemod-1.0.jar", "All Rights Reserved")
        launch { guard.pending.first { it != null }; guard.answer(UploadGuard.Answer.Confirm) }
        git.initAndPush(pack, remote, null, me).orFail()
        assertTrue(arr in filesOnRemote(remoteDir))
        assertEquals(1, guard.acknowledgements.records().size)
    }
}
