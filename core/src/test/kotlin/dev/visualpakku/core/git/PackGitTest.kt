package dev.visualpakku.core.git

import dev.visualpakku.core.Fixtures
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.copyOf
import dev.visualpakku.core.orFail
import kotlinx.coroutines.test.runTest
import org.eclipse.jgit.api.Git
import java.nio.file.Files
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlinx.serialization.json.jsonObject
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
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
    fun `unsaved changes in pack terms`() = runTest {
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, bareRemote(), "unused-token", me).orFail()
        val lock = kotlinx.serialization.json.Json.parseToJsonElement(pack.resolve("pakku-lock.json").readText()).jsonObject
        val projects = lock["projects"] as kotlinx.serialization.json.JsonArray
        val dropped = (projects.first().jsonObject["name"] as kotlinx.serialization.json.JsonObject).values.first().toString().trim('"')
        val trimmed = kotlinx.serialization.json.JsonObject(lock + ("projects" to kotlinx.serialization.json.JsonArray(projects.drop(1))))
        pack.resolve("pakku-lock.json").writeText(trimmed.toString())
        Files.createDirectories(pack.resolve("config")); pack.resolve("config/sodium-options.json").writeText("{}")

        val c = git.unsavedChanges(pack).orFail()
        assertEquals(listOf(dev.visualpakku.core.changes.ProjectChangeKind.REMOVED to dropped), c.projects.map { it.kind to it.name })
        assertEquals(listOf("config/sodium-options.json"), c.otherFiles)
    }

    @Test
    fun `nothing changed in the pack, no empty version`() = runTest {
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, bareRemote(), "unused-token", me).orFail()
        val before = git.status(pack).orFail().recent.size
        val r = git.commit(pack, "asdasd", me)
        assertIs<Outcome.Failure>(r)
        assertTrue(r.error.message.contains("Nothing to save"), r.error.message)
        assertEquals(before, git.status(pack).orFail().recent.size)
    }

    @Test
    fun `reset to an earlier version, keep the later ones, and overwrite online`() = runTest {
        val remote = bareRemote()
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, remote, "unused-token", me).orFail()
        val good = git.history(pack).orFail().first().id
        val json = pack.resolve("pakku.json")
        json.writeText(json.readText().replace("Demo Pack", "Broken 1")); git.commit(pack, "Break it", me).orFail()
        json.writeText(json.readText().replace("Broken 1", "Broken 2")); git.commit(pack, "Break it more", me).orFail()
        git.push(pack, null).orFail()
        json.writeText("unsaved")

        val h = git.history(pack).orFail()
        assertTrue(h.all { it.onCurrentBranch })
        val r = git.resetTo(pack, good).orFail()
        assertEquals(2, r.dropped)
        assertTrue(json.readText().contains("Demo Pack") && !json.readText().contains("Broken"))
        // the broken versions aren't lost
        val backup = assertNotNull(r.backupBranch)
        Git.open(pack.toFile()).use { g -> assertEquals("Break it more", g.log().add(g.repository.resolve(backup)).setMaxCount(1).call().first().shortMessage) }
        // online still has them until uploaded with overwrite
        assertEquals(2, git.status(pack).orFail().behind)
        git.push(pack, null, overwrite = true).orFail()
        val online = Git.lsRemoteRepository().setRemote(remote).setHeads(true).call().first { it.name == "refs/heads/main" }.objectId.name
        assertEquals(good, online)

        // a version on another branch can't be reset to
        val other = Git.open(pack.toFile()).use { g -> g.repository.resolve(backup).name }
        assertIs<Outcome.Failure>(git.resetTo(pack, other))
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
        assertTrue("Get them first" in rejected.error.message, rejected.error.message)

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

    /** A friend's repo that already holds a version of the pack (one mod less, plus a README). */
    private suspend fun friendsRepo(): String {
        val remote = bareRemote()
        val theirs = Fixtures.copyOf("demo")
        val lock = theirs.resolve("pakku-lock.json")
        val json = kotlinx.serialization.json.Json.parseToJsonElement(lock.readText()).jsonObject
        val projects = json["projects"] as kotlinx.serialization.json.JsonArray
        lock.writeText(kotlinx.serialization.json.JsonObject(json + ("projects" to kotlinx.serialization.json.JsonArray(projects.drop(1)))).toString())
        theirs.resolve("README.md").writeText("# Our pack")
        git.initAndPush(theirs, remote, "t", PackGit.Identity("Friend", "friend@example.com")).orFail()
        return remote
    }

    @Test
    fun `inspecting a repo compares its pack with mine`() = runTest {
        val empty = bareRemote()
        assertTrue(git.inspectRemote(Fixtures.copyOf("demo"), empty, null).orFail().isEmpty)

        val remote = friendsRepo()
        val mine = Fixtures.copyOf("demo")
        val info = git.inspectRemote(mine, remote, null).orFail()
        assertEquals(false, info.isEmpty)
        assertEquals("main", info.defaultBranch)
        assertEquals(info.myMods - 1, info.theirMods)
        assertEquals(info.theirMods, info.same)
        assertEquals(1, info.onlyMine.size)
        assertTrue(info.onlyTheirs.isEmpty())
        assertEquals(false, mine.resolve(".git").toFile().exists(), "inspect never touches the pack")
    }

    @Test
    fun `linking keeps my version on a branch on top of theirs`() = runTest {
        val remote = friendsRepo()
        val mine = Fixtures.copyOf("demo")
        mine.resolve("my-notes.txt").writeText("mine")
        val before = mine.resolve("pakku-lock.json").readText()

        val branch = git.linkKeepingMine(mine, remote, "t", me, "me/local", push = true).orFail()
        assertEquals("me/local", branch)
        assertEquals(before, mine.resolve("pakku-lock.json").readText(), "my files stay")
        assertTrue(mine.resolve("README.md").exists(), "their README is kept, not deleted")
        val s = git.status(mine).orFail()
        assertTrue(s.isClean && s.hasUpstream && s.branch == "me/local", s.toString())
        // history: my commit sits on top of theirs; main on the remote is unchanged
        Git.open(mine.toFile()).use { g ->
            val log = g.log().call().toList()
            assertEquals(2, log.size)
            assertTrue(log.first().fullMessage.startsWith("My version"))
        }
        val check = Files.createTempDirectory("check").resolve("p")
        git.clone(remote, check, null).orFail()
        assertTrue(!check.resolve("my-notes.txt").exists(), "their main is untouched")
        Git.open(check.toFile()).use { g ->
            assertTrue(g.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.REMOTE).call().any { it.name.endsWith("me/local") })
        }
    }

    @Test
    fun `linking can take their version instead`() = runTest {
        val remote = friendsRepo()
        val mine = Fixtures.copyOf("demo")
        mine.resolve("my-notes.txt").writeText("mine")
        assertEquals("main", git.linkTakingTheirs(mine, remote, "t").orFail())
        assertTrue(mine.resolve("README.md").exists())
        assertTrue(!mine.resolve("my-notes.txt").exists(), "local-only files go (the app backs them up first)")
        val s = git.status(mine).orFail()
        assertTrue(s.isClean && s.hasUpstream && s.branch == "main", s.toString())
        assertEquals(0, s.ahead)
    }

    @Test
    fun `a conflicting pull changes nothing, and moving my commits to a branch makes pulling work again`() = runTest {
        val remote = bareRemote()
        val a = Fixtures.copyOf("demo")
        git.initAndPush(a, remote, "t", me).orFail()
        val b = Files.createTempDirectory("b").resolve("pack")
        git.clone(remote, b, null).orFail()

        // both change the same line; B pushes first
        b.resolve("pakku.json").writeText(b.resolve("pakku.json").readText().replace("Demo Pack", "Their Name"))
        git.commit(b, "Theirs", me).orFail(); git.push(b, "t").orFail()
        a.resolve("pakku.json").writeText(a.resolve("pakku.json").readText().replace("Demo Pack", "My Name"))
        git.commit(a, "Mine", me).orFail()

        val pull = git.pull(a, null, me)
        val error = assertIs<Outcome.Failure>(pull).error
        assertEquals(GitProblem.CONFLICT, assertIs<dev.visualpakku.core.CoreError.Git>(error).problem)
        assertTrue("My Name" in a.resolve("pakku.json").readText() && "<<<<<<<" !in a.resolve("pakku.json").readText(), "no conflict markers")
        Git.open(a.toFile()).use { assertEquals(org.eclipse.jgit.lib.RepositoryState.SAFE, it.repository.repositoryState, "no half merge left") }
        assertTrue(git.status(a).orFail().isClean)

        // push is rejected the same way
        assertEquals(GitProblem.DIVERGED, ((git.push(a, "t") as Outcome.Failure).error as dev.visualpakku.core.CoreError.Git).problem)

        val branch = git.moveLocalCommitsToBranch(a, "me/local", null).orFail()
        assertEquals("me/local", branch)
        assertTrue("Their Name" in a.resolve("pakku.json").readText(), "main is GitHub's state again")
        assertEquals(0, git.status(a).orFail().ahead)
        git.pull(a, null, me).orFail()
        assertTrue(git.branches(a).orFail().local.contains("me/local"), "my commit is kept")
    }

    @Test
    fun `reset to GitHub drops local changes and keeps unpushed commits on a backup branch`() = runTest {
        val remote = bareRemote()
        val pack = Fixtures.copyOf("demo")
        git.initAndPush(pack, remote, "unused-token", me).orFail()
        val original = pack.resolve("pakku.json").readText()

        // a saved but unpushed version, a side branch, an uncommitted edit and a new file
        pack.resolve("pakku.json").writeText(original.replace("Demo Pack", "Saved here"))
        git.commit(pack, "Local only", me).orFail()
        git.createBranch(pack, "experiment").orFail()
        git.checkout(pack, "experiment").orFail()
        pack.resolve("pakku.json").writeText(original.replace("Demo Pack", "Not saved"))
        pack.resolve("stray.txt").writeText("x")

        val r = git.resetToRemote(pack, null).orFail()
        assertEquals("main", r.branch)
        val s = git.status(pack).orFail()
        assertEquals("main", s.branch)
        assertTrue(s.isClean && s.ahead == 0, s.toString())
        assertEquals(original, pack.resolve("pakku.json").readText())
        assertTrue(!pack.resolve("stray.txt").exists())
        // the unpushed commit survives on the backup branch
        val backup = r.backupBranch ?: error("no backup branch")
        Git.open(pack.toFile()).use { g ->
            assertEquals("Local only", g.log().add(g.repository.resolve(backup)).setMaxCount(1).call().first().shortMessage)
        }
        // nothing to keep the second time
        assertEquals(null, git.resetToRemote(pack, null).orFail().backupBranch)
    }
}
