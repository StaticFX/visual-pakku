package dev.visualpakku.core.git

import dev.visualpakku.core.i18n.tr

import dev.visualpakku.core.CoreError
import dev.visualpakku.core.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.api.errors.TransportException
import org.eclipse.jgit.lib.BranchTrackingStatus
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.writeText

/**
 * Git for pack folders via JGit (already a Pakku dependency, so no system git is needed).
 * Credentials are a GitHub token; any https remote that accepts token auth works.
 */
class PackGit {
    data class Identity(val name: String, val email: String)

    private val mutex = Mutex()

    suspend fun status(dir: Path, fetch: Boolean = false, token: String? = null): Outcome<GitStatus> = run(dir) {
        if (!dir.resolve(".git").exists()) return@run Outcome.Ok(GitStatus(isRepo = false))
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            val branch = repo.branch
            val remote = repo.config.getString("remote", "origin", "url")
            if (fetch && remote != null) git.fetch().setRemote("origin").setCredentialsProvider(creds(token)).call()

            val s = git.status().call()
            val changes = buildMap {
                s.added.forEach { put(it, FileChange.ADDED) }
                s.changed.forEach { put(it, FileChange.MODIFIED) }
                s.modified.forEach { put(it, FileChange.MODIFIED) }
                s.removed.forEach { put(it, FileChange.REMOVED) }
                s.missing.forEach { put(it, FileChange.REMOVED) }
                s.untracked.forEach { put(it, FileChange.UNTRACKED) }
                s.conflicting.forEach { put(it, FileChange.CONFLICT) }
            }
            val tracking = runCatching { BranchTrackingStatus.of(repo, branch) }.getOrNull()
            val recent = if (repo.resolve("HEAD") == null) emptyList() else git.log().setMaxCount(15).call().map {
                GitCommit(it.name.take(7), it.shortMessage, it.authorIdent.name, it.commitTime.toLong())
            }
            Outcome.Ok(
                GitStatus(
                    isRepo = true, branch = branch, remoteUrl = remote, changes = changes,
                    ahead = tracking?.aheadCount ?: 0, behind = tracking?.behindCount ?: 0,
                    hasUpstream = tracking != null, recent = recent,
                )
            )
        }
    }

    /**
     * When each project first appeared in `pakku-lock.json`, from the git history (Pakku itself stores
     * no dates). Keyed by Pakku project id, epoch seconds. Empty if the pack isn't a git repo.
     */
    suspend fun addedDates(dir: Path): Outcome<Map<String, Long>> = run(dir) {
        if (!dir.resolve(".git").exists()) return@run Outcome.Ok(emptyMap())
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            if (repo.resolve("HEAD") == null) return@run Outcome.Ok(emptyMap())
            val commits = git.log().addPath(LOCK_FILE).call().toList().asReversed() // oldest first
            val firstSeen = HashMap<String, Long>()
            for (c in commits) {
                val ids = runCatching { lockIds(repo, c) }.getOrNull() ?: continue
                for (id in ids) firstSeen.putIfAbsent(id, c.commitTime.toLong())
            }
            Outcome.Ok(firstSeen)
        }
    }

    private fun lockIds(repo: org.eclipse.jgit.lib.Repository, commit: org.eclipse.jgit.revwalk.RevCommit): Set<String>? {
        val walk = org.eclipse.jgit.treewalk.TreeWalk.forPath(repo, LOCK_FILE, commit.tree) ?: return null
        val text = repo.open(walk.getObjectId(0)).bytes.decodeToString()
        val root = kotlinx.serialization.json.Json.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject ?: return null
        val projects = root["projects"] as? kotlinx.serialization.json.JsonArray ?: return null
        return projects.mapNotNull { p ->
            ((p as? kotlinx.serialization.json.JsonObject)?.get("pakku_id") as? kotlinx.serialization.json.JsonPrimitive)?.content
        }.toSet()
    }

    /** Turns a pack folder into a repo connected to [remoteUrl] and pushes the first commit. */
    suspend fun initAndPush(dir: Path, remoteUrl: String, token: String, who: Identity): Outcome<Unit> = run(dir) {
        val gitignore = dir.resolve(".gitignore")
        if (!gitignore.exists()) gitignore.writeText(PACK_GITIGNORE)
        val git = if (dir.resolve(".git").exists()) Git.open(dir.toFile())
        else Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()
        git.use {
            if (it.repository.config.getString("remote", "origin", "url") == null) {
                it.remoteAdd().setName("origin").setUri(URIish(remoteUrl)).call()
            }
            it.add().addFilepattern(".").call()
            if (!it.status().call().isClean || it.repository.resolve("HEAD") == null) {
                it.commit().unsigned().setMessage("Pack created with Visual Pakku").setAuthor(ident(who)).setCommitter(ident(who)).call()
            }
            pushAndTrack(it, token)
        }
        Outcome.Ok(Unit)
    }

    suspend fun clone(url: String, into: Path, token: String?): Outcome<Path> = run(into) {
        Git.cloneRepository().setURI(url).setDirectory(into.toFile()).setCredentialsProvider(creds(token)).call().close()
        Outcome.Ok(into)
    }

    /** Stages everything (incl. deletions) and commits. */
    suspend fun commit(dir: Path, message: String, who: Identity): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            git.add().addFilepattern(".").call()
            git.add().addFilepattern(".").setUpdate(true).call()
            git.commit().unsigned().setMessage(message.trim()).setAuthor(ident(who)).setCommitter(ident(who)).call()
        }
        Outcome.Ok(Unit)
    }

    /**
     * fetch + merge, built by hand so the merge commit goes through [unsigned] (JGit's PullCommand
     * would read the user's signing config, which the bundled JGit can't parse).
     */
    suspend fun pull(dir: Path, token: String?, who: Identity? = null): Outcome<String> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val branch = git.repository.branch
            git.fetch().setRemote("origin").setCredentialsProvider(creds(token)).call()
            val upstream = git.repository.resolve("refs/remotes/origin/$branch")
                ?: return@use Outcome.Failure(CoreError.Pakku(tr("The branch \"$branch\" doesn't exist on GitHub yet. Push first.", "Auf GitHub gibt es den Branch \"$branch\" noch nicht. Erst pushen.")))
            mergeInto(git, upstream, "origin/$branch", who)
        }
    }

    // -- BRANCHES --

    suspend fun branches(dir: Path): Outcome<BranchInfo> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val local = git.branchList().call().map { org.eclipse.jgit.lib.Repository.shortenRefName(it.name) }.sorted()
            val remote = git.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.REMOTE).call()
                .map { it.name.removePrefix("refs/remotes/origin/") }
                .filter { it != "HEAD" && !it.startsWith("refs/") }
            Outcome.Ok(BranchInfo(git.repository.branch, local, (remote - local.toSet()).sorted()))
        }
    }

    /** Switches branches. A branch that only exists on the remote is created locally and tracks it. */
    suspend fun checkout(dir: Path, name: String): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val s = git.status().call()
            val dirty = s.added + s.changed + s.modified + s.removed + s.missing + s.conflicting
            if (dirty.isNotEmpty()) {
                return@use Outcome.Failure(CoreError.Pakku(tr("There are uncommitted changes (${dirty.size} files). Commit first, then switch branches.", "Es gibt ungesicherte Änderungen (${dirty.size} Dateien). Erst committen, dann den Branch wechseln.")))
            }
            val exists = git.repository.findRef("refs/heads/$name") != null
            val cmd = git.checkout().setName(name)
            if (!exists) {
                cmd.setCreateBranch(true).setStartPoint("origin/$name")
                    .setUpstreamMode(org.eclipse.jgit.api.CreateBranchCommand.SetupUpstreamMode.TRACK)
            }
            cmd.call()
            Outcome.Ok(Unit)
        }
    }

    /** Creates [name] from the current commit and switches to it (uncommitted changes move along). */
    suspend fun createBranch(dir: Path, name: String): Outcome<Unit> = run(dir) {
        if (!org.eclipse.jgit.lib.Repository.isValidRefName("refs/heads/$name")) {
            return@run Outcome.Failure(CoreError.Pakku(tr("\"$name\" is not a valid branch name.", "\"$name\" ist kein gültiger Branch-Name.")))
        }
        Git.open(dir.toFile()).use { git ->
            if (git.repository.findRef("refs/heads/$name") != null) return@use Outcome.Failure(CoreError.Pakku("Branch \"$name\" gibt es schon."))
            git.checkout().setCreateBranch(true).setName(name).call()
            Outcome.Ok(Unit)
        }
    }

    /** Merges local branch [from] into the current branch. */
    suspend fun mergeBranch(dir: Path, from: String, who: Identity?): Outcome<String> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val ref = git.repository.resolve("refs/heads/$from") ?: return@use Outcome.Failure(CoreError.Pakku("Branch \"$from\" nicht gefunden."))
            mergeInto(git, ref, from, who)
        }
    }

    suspend fun deleteBranch(dir: Path, name: String): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            if (git.repository.branch == name) return@use Outcome.Failure(CoreError.Pakku(tr("The current branch can't be deleted.", "Der aktuelle Branch kann nicht gelöscht werden.")))
            try {
                git.branchDelete().setBranchNames("refs/heads/$name").setForce(false).call()
                Outcome.Ok(Unit)
            } catch (e: org.eclipse.jgit.api.errors.NotMergedException) {
                Outcome.Failure(CoreError.Pakku(tr("\"$name\" has commits that are not merged yet.", "\"$name\" enthält Commits, die noch nicht gemergt sind.")))
            }
        }
    }

    private fun mergeInto(git: Git, commit: org.eclipse.jgit.lib.ObjectId, label: String, who: Identity?): Outcome<String> {
        val merge = git.merge().include(commit).setCommit(false).call()
        return when (merge.mergeStatus) {
            MergeResult.MergeStatus.ALREADY_UP_TO_DATE -> Outcome.Ok(tr("Already up to date.", "Bereits aktuell."))
            MergeResult.MergeStatus.FAST_FORWARD -> Outcome.Ok(tr("Changes from $label applied.", "Änderungen aus $label übernommen."))
            MergeResult.MergeStatus.MERGED_NOT_COMMITTED -> {
                val id = who ?: Identity("Visual Pakku", "visual-pakku@localhost")
                git.commit().unsigned().setMessage("Merge $label").setAuthor(ident(id)).setCommitter(ident(id)).call()
                Outcome.Ok(tr("$label merged.", "$label zusammengeführt."))
            }
            MergeResult.MergeStatus.CONFLICTING -> Outcome.Failure(
                CoreError.Pakku(tr("Merge conflict in: ${merge.conflicts?.keys?.joinToString().orEmpty()}. Please resolve it in a Git tool.", "Konflikt beim Zusammenführen in: ${merge.conflicts?.keys?.joinToString().orEmpty()}. Bitte in einem Git-Tool auflösen."))
            )
            else -> Outcome.Failure(CoreError.Pakku(tr("Merge failed (${merge.mergeStatus}).", "Zusammenführen fehlgeschlagen (${merge.mergeStatus}).")))
        }
    }

    suspend fun push(dir: Path, token: String): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { pushAndTrack(it, token) }
        Outcome.Ok(Unit)
    }

    private fun pushAndTrack(git: Git, token: String) {
        val branch = git.repository.branch
        val results = git.push().setRemote("origin").add(branch).setCredentialsProvider(creds(token)).call()
        val rejected = results.flatMap { it.remoteUpdates }.filter {
            it.status != RemoteRefUpdate.Status.OK && it.status != RemoteRefUpdate.Status.UP_TO_DATE
        }
        if (rejected.isNotEmpty()) {
            val reason = rejected.first().status
            throw IllegalStateException(
                if (reason == RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD) tr("Push rejected: GitHub has newer commits. Pull first, then push.", "Push abgelehnt: Auf GitHub gibt es neuere Commits. Erst Pull, dann Push.")
                else tr("Push rejected: $reason", "Push abgelehnt: $reason")
            )
        }
        git.repository.config.apply {
            setString("branch", branch, "remote", "origin")
            setString("branch", branch, "merge", "refs/heads/$branch")
            save()
        }
    }

    /**
     * Commits are never signed. Besides, the bundled JGit 5.13 can't even parse newer signing setups
     * from the user's global git config (e.g. `gpg.format = ssh`), so it must not read them.
     */
    private fun org.eclipse.jgit.api.CommitCommand.unsigned() =
        setSign(false).setGpgConfig(org.eclipse.jgit.lib.GpgConfig(org.eclipse.jgit.lib.Config()))

    private fun creds(token: String?): CredentialsProvider? =
        token?.let { UsernamePasswordCredentialsProvider("x-access-token", it) }

    private fun ident(who: Identity) = PersonIdent(who.name, who.email)

    private suspend fun <T> run(dir: Path, block: suspend () -> Outcome<T>): Outcome<T> = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TransportException) {
                Outcome.Failure(CoreError.Network(if ("not authorized" in (e.message ?: "")) tr("GitHub denied access. Please sign in again.", "GitHub verweigert den Zugriff. Bitte neu anmelden.") else e.message ?: tr("Connection error", "Verbindungsfehler")))
            } catch (e: Exception) {
                Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
            }
        }
    }

    companion object {
        /** Pakku writes exports and caches to build/. */
        const val PACK_GITIGNORE = "build/\n.DS_Store\n"
        private const val LOCK_FILE = "pakku-lock.json"

        /** Browser URL for a remote (https or ssh form); null if it isn't a web-hosted repo. */
        fun webUrl(remote: String?): String? {
            val r = remote?.trim()?.removeSuffix("/")?.removeSuffix(".git") ?: return null
            Regex("^git@([^:]+):(.+)$").matchEntire(r)?.destructured?.let { (host, path) -> return "https://$host/$path" }
            Regex("^ssh://git@([^/]+)/(.+)$").matchEntire(r)?.destructured?.let { (host, path) -> return "https://$host/$path" }
            if (r.startsWith("https://") || r.startsWith("http://")) return r.replace(Regex("//[^@/]+@"), "//") // drop credentials
            return null
        }
    }
}
