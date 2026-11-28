package dev.visualpakku.core.git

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
                it.commit().unsigned().setMessage("Pack mit Visual Pakku angelegt").setAuthor(ident(who)).setCommitter(ident(who)).call()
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
                ?: return@use Outcome.Failure(CoreError.Pakku("Auf GitHub gibt es den Branch \"$branch\" noch nicht. Erst pushen."))
            val merge = git.merge().include(upstream).setCommit(false).call()
            when (merge.mergeStatus) {
                MergeResult.MergeStatus.ALREADY_UP_TO_DATE -> Outcome.Ok("Bereits aktuell.")
                MergeResult.MergeStatus.FAST_FORWARD -> Outcome.Ok("Änderungen geholt.")
                MergeResult.MergeStatus.MERGED_NOT_COMMITTED -> {
                    val id = who ?: Identity("Visual Pakku", "visual-pakku@localhost")
                    git.commit().unsigned().setMessage("Merge origin/$branch").setAuthor(ident(id)).setCommitter(ident(id)).call()
                    Outcome.Ok("Änderungen geholt und zusammengeführt.")
                }
                MergeResult.MergeStatus.CONFLICTING -> Outcome.Failure(
                    CoreError.Pakku("Konflikt beim Pull in: ${merge.conflicts?.keys?.joinToString().orEmpty()}. Bitte in einem Git-Tool auflösen.")
                )
                else -> Outcome.Failure(CoreError.Pakku("Pull fehlgeschlagen (${merge.mergeStatus})."))
            }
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
                if (reason == RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD) "Push abgelehnt: Auf GitHub gibt es neuere Commits. Erst Pull, dann Push."
                else "Push abgelehnt: $reason"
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
                Outcome.Failure(CoreError.Network(if ("not authorized" in (e.message ?: "")) "GitHub verweigert den Zugriff. Bitte neu anmelden." else e.message ?: "Verbindungsfehler"))
            } catch (e: Exception) {
                Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
            }
        }
    }

    companion object {
        /** Pakku writes exports and caches to build/. */
        const val PACK_GITIGNORE = "build/\n.DS_Store\n"
    }
}
