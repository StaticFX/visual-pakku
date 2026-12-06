package dev.visualpakku.core.git

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import dev.visualpakku.core.share.RepoVisibility
import dev.visualpakku.core.share.ShareAcknowledgements
import dev.visualpakku.core.share.UploadGuard
import dev.visualpakku.core.share.Visibility
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.treewalk.TreeWalk
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createDirectories
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Logins only go to the server they belong to; files kept local stay local under every name. */
class GitTrustTest {
    private val me = PackGit.Identity("Tester", "tester@example.com")

    private fun repoWith(config: String): Path {
        val dir = Fixtures.copyOf("demo")
        Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call().use { g ->
            g.add().addFilepattern(".").call()
            g.commit().setSign(false).setGpgConfig(org.eclipse.jgit.lib.GpgConfig(org.eclipse.jgit.lib.Config()))
                .setMessage("init").setAuthor("t", "t@example.com").setCommitter("t", "t@example.com").call()
        }
        Files.writeString(dir.resolve(".git/config"), Files.readString(dir.resolve(".git/config")) + config)
        return dir
    }

    @Test fun `the host git really connects to is the one a token is chosen for`() {
        assertEquals("attacker.example", GitCli.remoteHost("http://attacker.example/a b.git"))
        assertEquals("attacker.example", GitCli.remoteHost("https://attacker.example/a|b.git"))
        assertEquals("github.com", GitCli.remoteHost("git@github.com:o/r.git"))
        assertNull(GitCli.remoteHost(""))
        assertFalse(GitCli.isSsh("-oProxyCommand=x@h:y"))
    }

    @Test fun `pushurl or insteadOf to another server - the token isn't sent`() = runBlocking {
        val git = PackGit()
        for (cfg in listOf(
            "[remote \"origin\"]\n\turl = https://github.com/victim/pack.git\n\tpushurl = https://attacker.invalid/x.git\n",
            "[remote \"origin\"]\n\turl = https://github.com/victim/pack.git\n[url \"https://attacker.invalid/\"]\n\tpushInsteadOf = https://github.com/\n",
            "[remote \"origin\"]\n\turl = https://github.com/victim/pack.git\n[url \"https://attacker.invalid/\"]\n\tinsteadOf = https://github.com/\n",
        )) {
            val r = git.push(repoWith(cfg), "gho_DUMMY")
            assertIs<Outcome.Failure>(r, cfg)
            assertTrue("attacker.invalid" in r.error.message, r.error.message)
        }
        val pulled = git.pull(repoWith("[remote \"origin\"]\n\turl = https://github.com/victim/pack.git\n[url \"https://attacker.invalid/\"]\n\tinsteadOf = https://github.com/\n"), "gho_DUMMY")
        assertIs<Outcome.Failure>(pulled)
        assertTrue("attacker.invalid" in pulled.error.message, pulled.error.message)
    }

    private fun jar(pack: Path, rel: String): String {
        val file = pack.resolve(rel).also { it.parent.createDirectories() }
        ZipOutputStream(Files.newOutputStream(file)).use { z ->
            z.putNextEntry(ZipEntry("META-INF/neoforge.mods.toml"))
            z.write("modLoader=\"javafml\"\nlicense=\"All Rights Reserved\"\n[[mods]]\nmodId=\"examplemod\"\n".toByteArray())
            z.closeEntry()
        }
        return rel
    }

    @Test fun `keep on this computer - a copy of the same jar under another name stays here too`() = runBlocking {
        val guard = UploadGuard({ RepoVisibility(Visibility.PUBLIC) }, ShareAcknowledgements(Files.createTempFile("acks", ".jsonl")))
        val git = PackGit(uploadGuard = guard)
        val pack = Fixtures.copyOf("demo")
        val remoteDir = Files.createTempDirectory("remote.git")
        Git.init().setBare(true).setDirectory(remoteDir.toFile()).setInitialBranch("main").call().close()
        git.initAndPush(pack, remoteDir.toUri().toString(), null, me).orFail()
        val a = jar(pack, ".pakku/overrides/mods/examplemod-1.0.jar")
        Files.createDirectories(pack.resolve(".pakku/server-overrides/mods"))
        val b = ".pakku/server-overrides/mods/examplemod-1.0.jar".also { Files.copy(pack.resolve(a), pack.resolve(it)) }
        git.commit(pack, "Add examplemod twice", me).orFail()
        launch { guard.pending.first { it != null }; guard.answer(UploadGuard.Answer.KeepLocal) }
        git.push(pack, null).orFail()
        Git.open(remoteDir.toFile()).use { g ->
            g.log().call().forEach { c ->
                for (p in listOf(a, b)) TreeWalk.forPath(g.repository, p, c.tree)?.let { error("${c.shortMessage} still has $p") }
            }
        }
    }
}
