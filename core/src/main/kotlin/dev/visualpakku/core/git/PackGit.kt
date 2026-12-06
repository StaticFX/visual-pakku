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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import dev.visualpakku.core.CoreLog
import dev.visualpakku.core.share.Sharing
import dev.visualpakku.core.share.UploadGuard
import java.net.URI
import java.time.LocalDate

/**
 * Git for pack folders via JGit (already a Pakku dependency, so no system git is needed). HTTPS
 * remotes take a token (GitHub's, or the one saved for another server). SSH remotes go through the
 * installed git ([cli]) for the network steps (fetch, push, ls-remote, clone), so the user's own
 * keys and ssh-agent are used; everything else is always JGit.
 */
class PackGit(
    private val cli: () -> GitCli? = { null },
    /** Asked before every upload: files that state they can't be shared don't go to public repositories. */
    private val uploadGuard: UploadGuard? = null,
    /** CurseForge's "author opted out of other apps" per file SHA-1, where known. */
    private val optedOut: (String) -> Boolean? = { null },
) {
    data class Identity(val name: String, val email: String)

    private val mutex = Mutex()

    // -- the way to the remote --

    /** Whether there's an installed git for SSH remotes. */
    val hasCli: Boolean get() = cli() != null

    /** The user's git config name and email, if the installed git has them. */
    fun cliIdentity(): Identity? = cli()?.identity(null)

    /** The installed git for an SSH remote; null for HTTPS (built-in). */
    private fun cliFor(url: String?): GitCli? =
        if (!GitCli.isSsh(url)) null
        else cli() ?: throw IllegalStateException(tr("SSH addresses need git installed on this computer. Install git, or use the HTTPS address with a token.",
            "SSH-Adressen brauchen ein installiertes git. Installiere git oder nutze die HTTPS-Adresse mit einem Token."))

    private fun workDir(git: Git): Path = git.repository.workTree.toPath()

    private fun fetchOrigin(git: Git, token: String?) {
        val c = cliFor(git.repository.config.getString("remote", "origin", "url"))
        if (c != null) c.run(workDir(git), "fetch", "origin")
        else git.fetch().setRemote("origin").setCredentialsProvider(credsFor(git, "origin", token, push = false)).setTimeout(NETWORK_TIMEOUT).call()
    }

    /** Branch names on [url]. */
    private fun remoteBranches(url: String, token: String?): List<String> {
        val c = cliFor(url)
        return if (c != null) c.run(null, "ls-remote", "--heads", "--", url).lines()
            .mapNotNull { it.substringAfter('\t', "").takeIf { r -> r.startsWith("refs/heads/") }?.removePrefix("refs/heads/") }
        else Git.lsRemoteRepository().setRemote(url).setHeads(true).setCredentialsProvider(creds(token)).call().map { it.name.removePrefix("refs/heads/") }
    }

    /** The branch [url]'s HEAD points to, if it says. */
    private fun remoteDefault(url: String, token: String?): String? {
        val c = cliFor(url)
        return if (c != null) c.run(null, "ls-remote", "--symref", "--", url, "HEAD").lines()
            .firstOrNull { it.startsWith("ref: ") }?.removePrefix("ref: ")?.substringBefore('\t')?.removePrefix("refs/heads/")
        else Git.lsRemoteRepository().setRemote(url).setCredentialsProvider(creds(token)).callAsMap()["HEAD"]
            ?.let { h -> h.target?.name?.takeIf { h.isSymbolic }?.removePrefix("refs/heads/") }
    }

    private fun cloneInto(url: String, into: Path, token: String?) {
        val c = cliFor(url)
        if (c != null) c.run(null, "clone", "--", url, into.toString())
        else Git.cloneRepository().setURI(url).setDirectory(into.toFile()).setCredentialsProvider(creds(token)).call().close()
    }

    /** Can we reach [url] with [token] (or SSH)? Its branches if so (empty for a new, empty repo). */
    suspend fun checkRemote(url: String, token: String?): Outcome<List<String>> = withContext(Dispatchers.IO) {
        try {
            Outcome.Ok(remoteBranches(url, token))
        } catch (e: CancellationException) { throw e } catch (e: Throwable) {
            Outcome.Failure(CoreError.Network(when {
                e is GitCli.Failure -> e.message!!
                "not authorized" in e.message.orEmpty().lowercase() || "authentication" in e.message.orEmpty().lowercase() ->
                    tr("The server didn't accept the token, or the repository doesn't exist.", "Der Server hat den Token nicht akzeptiert, oder das Repository existiert nicht.")
                else -> e.message ?: e.toString()
            }))
        }
    }

    // -- more than one remote: origin is the main one, the others are mirrors --

    /** A remote of the pack: [name] in .git/config, [main] for origin. */
    data class RemoteInfo(val name: String, val url: String, val main: Boolean)

    /** How a mirror stands against the local branch. */
    enum class MirrorState { IN_SYNC, BEHIND, UNREACHABLE }

    fun remotes(dir: Path): List<RemoteInfo> = runCatching {
        if (!dir.resolve(".git").exists()) return emptyList()
        val c = org.eclipse.jgit.storage.file.FileBasedConfig(dir.resolve(".git/config").toFile(), org.eclipse.jgit.util.FS.DETECTED).apply { load() }
        c.getSubsections("remote").mapNotNull { n -> c.getString("remote", n, "url")?.let { RemoteInfo(n, it, n == "origin") } }
            .sortedWith(compareBy({ !it.main }, { it.name }))
    }.getOrDefault(emptyList())

    /** Adds [url] as a mirror (named after its server); returns the name. */
    suspend fun addMirror(dir: Path, url: String): Outcome<String> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val config = git.repository.config
            if (config.getSubsections("remote").any { config.getString("remote", it, "url") == url })
                return@use Outcome.Failure(CoreError.Pakku(tr("The pack already uses this address.", "Das Pack nutzt diese Adresse schon.")))
            val host = Regex("^[\\w.-]+@([\\w.-]+):").find(url)?.groupValues?.get(1) ?: runCatching { URI(url).host }.getOrNull() ?: "mirror"
            val base = host.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "mirror" }
            val taken = config.getSubsections("remote")
            val name = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base-$it" }.first { it !in taken && it != "origin" }
            git.remoteAdd().setName(name).setUri(URIish(url)).call()
            Outcome.Ok(name)
        }
    }

    suspend fun removeRemote(dir: Path, name: String): Outcome<Unit> = run(dir) {
        require(name != "origin") { "origin is the main remote" }
        Git.open(dir.toFile()).use { it.remoteRemove().setRemoteName(name).call() }
        Outcome.Ok(Unit)
    }

    /** Makes the mirror [name] the main remote: its address and origin's swap places. Fetch afterwards. */
    suspend fun makeMain(dir: Path, name: String): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val config = git.repository.config
            val mirrorUrl = config.getString("remote", name, "url") ?: return@use Outcome.Failure(CoreError.Pakku("No remote $name"))
            val mainUrl = config.getString("remote", "origin", "url") ?: return@use Outcome.Failure(CoreError.Pakku("No origin"))
            git.remoteSetUrl().setRemoteName("origin").setRemoteUri(URIish(mirrorUrl)).call()
            git.remoteSetUrl().setRemoteName(name).setRemoteUri(URIish(mainUrl)).call()
            Outcome.Ok(Unit)
        }
    }

    /**
     * Pushes the current branch to every mirror. A mirror that fails doesn't stop the others;
     * returns the error per mirror name (empty: all went up).
     */
    suspend fun pushMirrors(dir: Path, tokenFor: (String) -> String?): Outcome<Map<String, String>> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val branch = git.repository.branch
            val failed = remotes(dir).filter { !it.main }.mapNotNull { r ->
                runCatching { pushBranch(git, r.name, r.url, branch, tokenFor(r.url)) }.exceptionOrNull()?.let { r.name to (it.message ?: it.toString()) }
            }.toMap()
            Outcome.Ok(failed)
        }
    }

    /** Each mirror's state against the local branch (asks each server; no fetch into the repo). */
    suspend fun mirrorStates(dir: Path, tokenFor: (String) -> String?): Outcome<Map<String, MirrorState>> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val branch = git.repository.branch
            val head = git.repository.resolve(org.eclipse.jgit.lib.Constants.HEAD)?.name
            Outcome.Ok(remotes(dir).filter { !it.main }.associate { r ->
                r.name to runCatching {
                    val theirs = remoteHead(r.url, branch, tokenFor(r.url))
                    if (theirs != null && theirs == head) MirrorState.IN_SYNC else MirrorState.BEHIND
                }.getOrDefault(MirrorState.UNREACHABLE)
            })
        }
    }

    /** The commit [branch] points to on [url], or null if it isn't there. */
    private fun remoteHead(url: String, branch: String, token: String?): String? {
        val c = cliFor(url)
        return if (c != null) c.run(null, "ls-remote", "--heads", "--", url, branch).lines().firstOrNull { it.endsWith("refs/heads/$branch") }?.substringBefore('\t')
        else Git.lsRemoteRepository().setRemote(url).setHeads(true).setCredentialsProvider(creds(token)).call()
            .firstOrNull { it.name == "refs/heads/$branch" }?.objectId?.name
    }

    /**
     * Before anything goes to [remote] ([url]): the jars / zips it would put online, checked by the
     * [uploadGuard]. Stops the upload (an exception) unless it may go on; "keep on this computer"
     * takes the files out of the commits first.
     */
    private suspend fun checkUpload(git: Git, remote: String, url: String?) {
        val guard = uploadGuard ?: return
        val files = UploadFiles.toPush(git, remote, optedOut)
        if (files.none { it.sharing is Sharing.NotShareable }) return
        when (val a = guard.review(workDir(git), url ?: remote, files)) {
            null -> return
            UploadGuard.Answer.KeepLocal -> {
                val paths = files.filter { it.sharing is Sharing.NotShareable }.map { it.path }.toSet()
                UploadFiles.keepLocal(git, remote, paths, if (paths.size == 1) "Keep ${paths.first().substringAfterLast('/')} on this computer only"
                    else "Keep ${paths.size} files on this computer only")
                // check again: nothing the user wanted kept here may still go up
                val left = UploadFiles.toPush(git, remote, optedOut).filter { it.sharing is Sharing.NotShareable }
                if (left.isNotEmpty()) throw IllegalStateException(tr(
                    "Some files that can't be shared would still be uploaded (${left.joinToString { it.path.substringAfterLast('/') }}). Nothing was uploaded.",
                    "Einige Dateien, die nicht geteilt werden dürfen, würden trotzdem hochgeladen (${left.joinToString { it.path.substringAfterLast('/') }}). Es wurde nichts hochgeladen."))
            }
            else -> throw IllegalStateException(UploadGuard.stopMessage(a))
        }
    }

    private suspend fun pushBranch(git: Git, remote: String, url: String, branch: String, token: String?) {
        checkUpload(git, remote, url)
        val c = cliFor(url)
        if (c != null) { c.run(workDir(git), "push", remote, branch); return }
        val rejected = git.push().setRemote(remote).add(branch).setCredentialsProvider(credsFor(git, remote, token, push = true)).setTimeout(NETWORK_TIMEOUT).call()
            .flatMap { it.remoteUpdates }.filter { it.status != RemoteRefUpdate.Status.OK && it.status != RemoteRefUpdate.Status.UP_TO_DATE }
        if (rejected.isNotEmpty()) throw IllegalStateException(
            if (rejected.first().status == RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD)
                tr("it has versions the main server doesn't (it was changed on its own)", "dort gibt es Versionen, die der Hauptserver nicht hat (er wurde separat geändert)")
            else tr("rejected: ${rejected.first().status}", "abgelehnt: ${rejected.first().status}"))
    }

    /** Points the pack's origin at [url] (another server, or a moved repo); nothing is fetched yet. */
    suspend fun setRemote(dir: Path, url: String): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            if (git.repository.config.getString("remote", "origin", "url") == null) git.remoteAdd().setName("origin").setUri(URIish(url)).call()
            else git.remoteSetUrl().setRemoteName("origin").setRemoteUri(URIish(url)).call()
        }
        Outcome.Ok(Unit)
    }

    suspend fun status(dir: Path, fetch: Boolean = false, token: String? = null): Outcome<GitStatus> = run(dir) {
        if (!dir.resolve(".git").exists()) return@run Outcome.Ok(GitStatus(isRepo = false))
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            val branch = repo.branch
            val remote = repo.config.getString("remote", "origin", "url")
            if (fetch && remote != null) fetchOrigin(git, token)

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
        val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
        val projects = root["projects"] as? JsonArray ?: return null
        return projects.mapNotNull { p ->
            ((p as? JsonObject)?.get("pakku_id") as? JsonPrimitive)?.content
        }.toSet()
    }

    /** Turns a pack folder into a repo connected to [remoteUrl] and pushes the first commit. */
    suspend fun initAndPush(dir: Path, remoteUrl: String, token: String?, who: Identity): Outcome<Unit> = run(dir) {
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

    /**
     * Looks at [remoteUrl] before linking [dir] to it: empty or not, and if it holds a pack, how that
     * pack compares to the local one. Uses a throwaway clone; [dir] is not touched.
     */
    suspend fun inspectRemote(dir: Path, remoteUrl: String, token: String?): Outcome<RemotePack> = run(dir) {
        val branches = remoteBranches(remoteUrl, token).sorted()
        if (branches.isEmpty()) return@run Outcome.Ok(RemotePack(isEmpty = true, defaultBranch = null))
        val tmp = Files.createTempDirectory("vp-inspect")
        try {
            val target = tmp.resolve("repo")
            cloneInto(remoteUrl, target, token)
            val branch = Git.open(target.toFile()).use { it.repository.branch }
            val theirs = lockProjects(target.resolve(LOCK_FILE))
            val mine = lockProjects(dir.resolve(LOCK_FILE))
            fun matches(a: LockProject, list: List<LockProject>) = list.any { b -> a.slugs.any { it in b.slugs } }
            val packName = runCatching {
                (Json.parseToJsonElement(target.resolve("pakku.json").readText()).jsonObject["name"] as? JsonPrimitive)?.content
            }.getOrNull()
            Outcome.Ok(RemotePack(
                isEmpty = false, defaultBranch = branch, packName = packName,
                theirMods = theirs.size, myMods = mine.size, same = mine.count { matches(it, theirs) },
                onlyTheirs = theirs.filterNot { matches(it, mine) }.map { it.name }.sorted(),
                onlyMine = mine.filterNot { matches(it, theirs) }.map { it.name }.sorted(),
                branches = branches,
            ))
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    /**
     * Links [dir] to a repository that already has commits, keeping **my** version: the local files
     * become one commit on a new branch [branch], based on the remote's default branch. Nothing on the
     * remote's branches changes; the pack folder keeps its files. Pushes the branch if [push].
     * Repo housekeeping files only the remote has (.gitignore, README, LICENSE, .github/) are kept.
     */
    suspend fun linkKeepingMine(dir: Path, remoteUrl: String, token: String?, who: Identity, branch: String, push: Boolean): Outcome<String> = run(dir) {
        openOrInit(dir).use { git ->
            val base = fetchRemote(git, remoteUrl, token)
            val name = uniqueBranch(git, branch)
            git.branchCreate().setName(name).setStartPoint("refs/remotes/origin/$base").setForce(true).call()
            git.repository.updateRef(org.eclipse.jgit.lib.Constants.HEAD).link("refs/heads/$name")
            // index = their commit, working tree = my files
            git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.MIXED).call()
            val keep = git.status().call().missing.filter(::isRepoHousekeeping)
            if (keep.isNotEmpty()) git.checkout().apply { keep.forEach { addPath(it) } }.call()
            if (!dir.resolve(".gitignore").exists()) dir.resolve(".gitignore").writeText(PACK_GITIGNORE)
            git.add().addFilepattern(".").call()
            git.add().addFilepattern(".").setUpdate(true).call()
            if (!git.status().call().isClean) {
                git.commit().unsigned().setMessage("My version of the pack (linked with Visual Pakku)").setAuthor(ident(who)).setCommitter(ident(who)).call()
            }
            if (push) pushAndTrack(git, token)
            Outcome.Ok(name)
        }
    }

    /**
     * Links [dir] to a repository that already has commits, taking **their** version: the folder is
     * replaced by the remote's default branch. Copy the folder away first; local-only files are deleted.
     */
    suspend fun linkTakingTheirs(dir: Path, remoteUrl: String, token: String?): Outcome<String> = run(dir) {
        openOrInit(dir).use { git ->
            val base = fetchRemote(git, remoteUrl, token)
            git.branchCreate().setName(base).setStartPoint("refs/remotes/origin/$base").setForce(true).call()
            git.repository.updateRef(org.eclipse.jgit.lib.Constants.HEAD).link("refs/heads/$base")
            git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).call()
            git.clean().setCleanDirectories(true).call() // leaves ignored files (build/) alone
            git.repository.config.apply {
                setString("branch", base, "remote", "origin")
                setString("branch", base, "merge", "refs/heads/$base")
                save()
            }
            Outcome.Ok(base)
        }
    }

    private fun openOrInit(dir: Path): Git =
        if (dir.resolve(".git").exists()) Git.open(dir.toFile()) else Git.init().setDirectory(dir.toFile()).setInitialBranch("main").call()

    /** Sets origin to [url], fetches all branches, returns the remote's default branch. */
    private fun fetchRemote(git: Git, url: String, token: String?): String {
        val config = git.repository.config
        if (config.getString("remote", "origin", "url") == null) git.remoteAdd().setName("origin").setUri(URIish(url)).call()
        else git.remoteSetUrl().setRemoteName("origin").setRemoteUri(URIish(url)).call()
        fetchOrigin(git, token)
        val default = remoteDefault(url, token)
        val remoteBranches = git.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.REMOTE).call()
            .map { it.name.removePrefix("refs/remotes/origin/") }
        return default?.takeIf { it in remoteBranches }
            ?: listOf("main", "master").firstOrNull { it in remoteBranches }
            ?: remoteBranches.firstOrNull { it != "HEAD" }
            ?: throw IllegalStateException(tr("The repository is empty.", "Das Repository ist leer."))
    }

    private fun uniqueBranch(git: Git, wanted: String): String {
        val taken = git.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.ALL).call()
            .map { it.name.removePrefix("refs/heads/").removePrefix("refs/remotes/origin/") }.toSet()
        return generateSequence(1) { it + 1 }.map { if (it == 1) wanted else "$wanted-$it" }.first { it !in taken }
    }

    private fun isRepoHousekeeping(path: String): Boolean {
        val p = path.lowercase()
        return p == ".gitignore" || p == ".gitattributes" || p.startsWith(".github/") ||
            p.startsWith("readme") || p.startsWith("license") || p.startsWith("licence")
    }

    private data class LockProject(val name: String, val slugs: Set<String>)

    private fun lockProjects(lock: Path): List<LockProject> {
        if (!lock.exists()) return emptyList()
        val projects = runCatching { Json.parseToJsonElement(lock.readText()).jsonObject["projects"] as? JsonArray }.getOrNull() ?: return emptyList()
        return projects.mapNotNull { p ->
            val o = p as? JsonObject ?: return@mapNotNull null
            fun values(key: String) = (o[key] as? JsonObject)?.values?.mapNotNull { (it as? JsonPrimitive)?.content }.orEmpty()
            val slugs = values("slug").map { it.lowercase() }.toSet()
            val name = values("name").firstOrNull() ?: slugs.firstOrNull() ?: return@mapNotNull null
            LockProject(name, slugs.ifEmpty { setOf(name.lowercase()) })
        }
    }

    suspend fun clone(url: String, into: Path, token: String?): Outcome<Path> = run(into) {
        cloneInto(url, into, token)
        Outcome.Ok(into)
    }

    /** Stages everything (incl. deletions) and commits. */
    suspend fun commit(dir: Path, message: String, who: Identity): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            git.add().addFilepattern(".").call()
            git.add().addFilepattern(".").setUpdate(true).call()
            // nothing staged: no empty version (it would go online looking like a change)
            val st = git.status().call()
            if (git.repository.resolve("HEAD") != null && (st.added + st.changed + st.removed).isEmpty()) return@use Outcome.Failure(CoreError.Pakku(tr(
                "Nothing to save: the pack's files haven't changed. Mods switched off in an instance aren't part of the pack.",
                "Nichts zu sichern: Die Dateien des Packs haben sich nicht geändert. In einer Instanz ausgeschaltete Mods gehören nicht zum Pack.")))
            git.commit().unsigned().setMessage(message.trim()).setAuthor(ident(who)).setCommitter(ident(who)).call()
            Outcome.Ok(Unit)
        }
    }

    /**
     * fetch + merge, built by hand so the merge commit goes through [unsigned] (JGit's PullCommand
     * would read the user's signing config, which the bundled JGit can't parse).
     */
    suspend fun pull(dir: Path, token: String?, who: Identity? = null): Outcome<String> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val branch = git.repository.branch
            fetchOrigin(git, token)
            val upstream = git.repository.resolve("refs/remotes/origin/$branch")
                ?: return@use Outcome.Failure(CoreError.Pakku(tr("The variant \"$branch\" isn't on GitHub yet. Upload it first.", "Die Variante \"$branch\" ist noch nicht auf GitHub. Lade sie erst hoch.")))
            mergeInto(git, upstream, "origin/$branch", who)
        }
    }

    /**
     * Local commits that can't be pushed (no permission, or they conflict with GitHub): keeps them on a
     * new branch and puts the current branch back to GitHub's state, so pulling works again.
     * Refuses with uncommitted changes, which a reset would lose. Returns the new branch's name.
     */
    suspend fun moveLocalCommitsToBranch(dir: Path, branchName: String, token: String?): Outcome<String> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val status = git.status().call()
            if (status.hasUncommittedChanges() || status.untracked.isNotEmpty()) return@use Outcome.Failure(CoreError.Pakku(
                tr("Save or discard your unsaved changes first.", "Bitte zuerst die ungesicherten Änderungen sichern oder verwerfen.")))
            val branch = git.repository.branch
            runCatching { fetchOrigin(git, token) }
            val upstream = git.repository.resolve("refs/remotes/origin/$branch")
                ?: return@use Outcome.Failure(CoreError.Pakku(tr("\"$branch\" doesn't exist on GitHub.", "\"$branch\" gibt es auf GitHub nicht.")))
            val name = uniqueBranch(git, branchName)
            git.branchCreate().setName(name).setStartPoint(org.eclipse.jgit.lib.Constants.HEAD).call()
            git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).setRef(upstream.name).call()
            Outcome.Ok(name)
        }
    }

    /**
     * Throws away everything that's only here: switches to the remote's main branch and makes the pack
     * exactly what GitHub has (uncommitted changes and new files are gone). Commits that aren't on
     * GitHub are kept on a backup branch first, so a reset never loses a saved version.
     */
    /** [dropped] versions after the target left the branch; they (and HEAD) stay on [backupBranch]. */
    data class ResetToResult(val branch: String, val dropped: Int, val backupBranch: String?)

    /**
     * Puts the current branch back to [commitId] (an earlier version on it): files, and the branch
     * itself. Nothing is lost: the versions after it stay on a new backup branch. Unsaved changes are
     * discarded. Online stays as it is until the branch is uploaded with overwrite.
     */
    suspend fun resetTo(dir: Path, commitId: String): Outcome<ResetToResult> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val repo = git.repository
            val branch = repo.branch
            val head = repo.resolve(org.eclipse.jgit.lib.Constants.HEAD)
                ?: return@use Outcome.Failure(CoreError.Pakku(tr("The pack has no versions yet.", "Das Pack hat noch keine Versionen.")))
            val target = runCatching { repo.resolve(commitId) }.getOrNull()
                ?: return@use Outcome.Failure(CoreError.Pakku(tr("That version doesn't exist.", "Diese Version gibt es nicht.")))
            // null: the target isn't on this branch
            val dropped: Int? = org.eclipse.jgit.revwalk.RevWalk(repo).use { w ->
                val h = w.parseCommit(head); val t = w.parseCommit(target)
                if (!w.isMergedInto(t, h)) null
                else { w.reset(); w.markStart(h); w.markUninteresting(t); w.count() }
            }
            if (dropped == null) return@use Outcome.Failure(CoreError.Pakku(tr(
                "That version isn't on \"$branch\". Switch to its variant first.", "Diese Version liegt nicht auf \"$branch\". Wechsle zuerst in ihre Variante.")))
            val dirty = git.status().call().let { !it.isClean }
            val backup = if (dropped > 0) uniqueBranch(git, "backup-$branch-" + LocalDate.now()).also {
                git.branchCreate().setName(it).setStartPoint(head.name).call()
            } else null
            if (dropped == 0 && !dirty) return@use Outcome.Ok(ResetToResult(branch, 0, null))
            git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).setRef(target.name).call()
            git.clean().setCleanDirectories(true).call()
            Outcome.Ok(ResetToResult(branch, dropped, backup))
        }
    }

    suspend fun resetToRemote(dir: Path, token: String?): Outcome<ResetResult> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            val url = git.repository.config.getString("remote", "origin", "url")
                ?: return@use Outcome.Failure(CoreError.Pakku(tr("The pack isn't linked to GitHub.", "Das Pack ist nicht mit GitHub verknüpft.")))
            val main = fetchRemote(git, url, token)
            val target = git.repository.resolve("refs/remotes/origin/$main")
                ?: return@use Outcome.Failure(CoreError.Pakku(tr("\"$main\" doesn't exist on GitHub.", "\"$main\" gibt es auf GitHub nicht.")))
            // saved versions that GitHub doesn't have: onto a backup branch
            val head = git.repository.resolve(org.eclipse.jgit.lib.Constants.HEAD)
            val backup = if (head != null && head != target) org.eclipse.jgit.revwalk.RevWalk(git.repository).use { w ->
                val unpushed = !w.isMergedInto(w.parseCommit(head), w.parseCommit(target))
                val onAnotherRemoteBranch = git.branchList().setListMode(org.eclipse.jgit.api.ListBranchCommand.ListMode.REMOTE).call()
                    .any { r -> w.isMergedInto(w.parseCommit(head), w.parseCommit(r.objectId)) }
                if (unpushed && !onAnotherRemoteBranch) {
                    val name = uniqueBranch(git, "backup-" + LocalDate.now())
                    git.branchCreate().setName(name).setStartPoint(head.name).call()
                    name
                } else null
            } else null
            // drop uncommitted work, then main = GitHub's main
            git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).call()
            git.clean().setCleanDirectories(true).call()
            if (git.repository.branch != main) {
                val exists = git.repository.findRef("refs/heads/$main") != null
                git.checkout().setName(main).setCreateBranch(!exists).setForced(true)
                    .apply { if (!exists) setStartPoint("origin/$main").setUpstreamMode(org.eclipse.jgit.api.CreateBranchCommand.SetupUpstreamMode.TRACK) }.call()
            }
            git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).setRef(target.name).call()
            Outcome.Ok(ResetResult(main, backup))
        }
    }

    /** The newest [max] commits of all branches (local and GitHub), with graph and pack changes. */
    /** What isn't saved as a version yet, in pack terms (added, updated, removed projects; other files). */
    suspend fun unsavedChanges(dir: Path): Outcome<CommitChanges> = run(dir) {
        Git.open(dir.toFile()).use { Outcome.Ok(PackHistory.unsaved(it)) }
    }

    suspend fun history(dir: Path, max: Int = 150): Outcome<List<HistoryEntry>> = run(dir) {
        if (!dir.resolve(".git").exists()) return@run Outcome.Ok(emptyList())
        Git.open(dir.toFile()).use { Outcome.Ok(PackHistory.read(it, max)) }
    }

    /** The mod files in the pack at version [commitId], e.g. to find what's new since then. */
    suspend fun filesAt(dir: Path, commitId: String): Outcome<Set<String>> = run(dir) {
        Git.open(dir.toFile()).use { git ->
            PackHistory.filesAt(git, commitId)?.let { Outcome.Ok(it) }
                ?: Outcome.Failure(CoreError.Pakku(tr("That version doesn't exist.", "Diese Version gibt es nicht.")))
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
                return@use Outcome.Failure(CoreError.Pakku(tr("There are unsaved changes (${dirty.size} files). Save them first, then switch variants.", "Es gibt ungesicherte Änderungen (${dirty.size} Dateien). Erst sichern, dann die Variante wechseln.")))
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
            return@run Outcome.Failure(CoreError.Pakku(tr("\"$name\" isn't a valid name for a variant.", "\"$name\" ist kein gültiger Name für eine Variante.")))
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
            if (git.repository.branch == name) return@use Outcome.Failure(CoreError.Pakku(tr("The variant you're on can't be deleted.", "Die aktuelle Variante kann nicht gelöscht werden.")))
            try {
                git.branchDelete().setBranchNames("refs/heads/$name").setForce(false).call()
                Outcome.Ok(Unit)
            } catch (e: org.eclipse.jgit.api.errors.NotMergedException) {
                Outcome.Failure(CoreError.Pakku(tr("\"$name\" has versions that weren't brought in yet.", "\"$name\" enthält Versionen, die noch nicht übernommen sind.")))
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
                Outcome.Ok(tr("$label brought in.", "$label übernommen."))
            }
            MergeResult.MergeStatus.CONFLICTING -> {
                // Never leave conflict markers in the pack (it wouldn't load) or a half merge (every later
                // pull would fail): go back to exactly where we were.
                val files = merge.conflicts?.keys?.joinToString().orEmpty()
                git.reset().setMode(org.eclipse.jgit.api.ResetCommand.ResetType.HARD).setRef(org.eclipse.jgit.lib.Constants.HEAD).call()
                Outcome.Failure(CoreError.Git(GitProblem.CONFLICT,
                    tr("Your versions and the ones from $label change the same files ($files). Nothing was changed. Keep yours as a separate variant to get the new ones.",
                        "Deine Versionen und die aus $label ändern dieselben Dateien ($files). Es wurde nichts verändert. Behalte deine als eigene Variante, um die neuen zu holen.")))
            }
            else -> Outcome.Failure(CoreError.Pakku(tr("Couldn't combine the versions (${merge.mergeStatus}).", "Versionen konnten nicht zusammengeführt werden (${merge.mergeStatus}).")))
        }
    }

    /**
     * Uploads the current branch. [overwrite]: replace what's online even though it has versions
     * this one doesn't, but only if it's still what was fetched last (force-with-lease): anything
     * pushed meanwhile makes it fail instead of being lost.
     */
    suspend fun push(dir: Path, token: String?, overwrite: Boolean = false): Outcome<Unit> = run(dir) {
        Git.open(dir.toFile()).use { pushAndTrack(it, token, overwrite) }
        Outcome.Ok(Unit)
    }

    private class GitProblemException(val problem: GitProblem, message: String) : Exception(message)

    private suspend fun pushAndTrack(git: Git, token: String?, overwrite: Boolean = false) {
        val branch = git.repository.branch
        checkUpload(git, "origin", git.repository.config.getString("remote", "origin", "url"))
        val c = cliFor(git.repository.config.getString("remote", "origin", "url"))
        if (c != null) {
            try { c.run(workDir(git), *(if (overwrite) arrayOf("push", "--force-with-lease", "origin", branch) else arrayOf("push", "origin", branch))) } catch (e: GitCli.Failure) {
                val o = e.output.lowercase()
                if ("non-fast-forward" in o || "fetch first" in o || "[rejected]" in o) throw GitProblemException(GitProblem.DIVERGED,
                    tr("Upload rejected: there are newer versions online. Get them first, then upload.", "Hochladen abgelehnt: Online gibt es neuere Versionen. Hol sie zuerst, dann lade hoch."))
                if (("403" in o || "permission to" in o || "not allowed" in o || "forbidden" in o) && "publickey" !in o) throw GitProblemException(GitProblem.NO_PERMISSION,
                    tr("You can't upload to this repository. Ask its owner to invite you.",
                        "Du darfst in dieses Repository nichts hochladen. Bitte den Besitzer um eine Einladung."))
                throw e
            }
            git.repository.config.apply {
                setString("branch", branch, "remote", "origin")
                setString("branch", branch, "merge", "refs/heads/$branch")
                save()
            }
            return
        }
        val results = try {
            git.push().setRemote("origin").add(branch).setCredentialsProvider(credsFor(git, "origin", token, push = true)).setTimeout(NETWORK_TIMEOUT)
                .apply {
                    if (overwrite) {
                        // only over what we last saw online
                        val seen = git.repository.resolve("refs/remotes/origin/$branch")
                        setRefLeaseSpecs(org.eclipse.jgit.transport.RefLeaseSpec("refs/heads/$branch", seen?.name ?: org.eclipse.jgit.lib.ObjectId.zeroId().name))
                        setForce(true)
                    }
                }.call()
        } catch (e: TransportException) {
            val m = e.message.orEmpty().lowercase()
            if (listOf("403", "denied", "not authorized", "permission", "not permitted", "forbidden").any { it in m }) throw GitProblemException(
                GitProblem.NO_PERMISSION,
                tr("You can't upload to this repository. Ask its owner to invite you.",
                    "Du darfst in dieses Repository nichts hochladen. Bitte den Besitzer um eine Einladung."))
            throw e
        }
        val rejected = results.flatMap { it.remoteUpdates }.filter {
            it.status != RemoteRefUpdate.Status.OK && it.status != RemoteRefUpdate.Status.UP_TO_DATE
        }
        if (rejected.isNotEmpty()) {
            val reason = rejected.first().status
            throw IllegalStateException(
                if (reason == RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD) tr("Upload rejected: there are newer versions on GitHub. Get them first, then upload.", "Hochladen abgelehnt: Auf GitHub gibt es neuere Versionen. Hol sie zuerst, dann lade hoch.")
                else tr("Upload rejected: $reason", "Hochladen abgelehnt: $reason")
            ).let { ex -> if (reason == RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD) GitProblemException(GitProblem.DIVERGED, ex.message!!) else ex }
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
        token?.takeIf { it.isNotBlank() }?.let { UsernamePasswordCredentialsProvider("x-access-token", it) }

    /**
     * The token for [remote], only if every address JGit will really use for it is on the host the
     * token was chosen for (the remote's url, which is what the app shows and picks the token by).
     * `pushurl` and `url.<base>.insteadOf` / `pushInsteadOf` in the repository's config can point
     * somewhere else, and that config may come from whoever shared the pack.
     */
    private fun credsFor(git: Git, remote: String, token: String?, push: Boolean): CredentialsProvider? {
        val provider = creds(token) ?: return null
        val shownUrl = git.repository.config.getString("remote", remote, "url")
        // no server to tie the token to (a local folder, an unreadable address): it isn't sent at all
        val shown = GitCli.remoteHost(shownUrl) ?: return null
        val rc = org.eclipse.jgit.transport.RemoteConfig(git.repository.config, remote)
        val uris = if (push && rc.pushURIs.isNotEmpty()) rc.pushURIs else rc.urIs
        val elsewhere = uris.firstOrNull { it.host?.lowercase() != shown }
        if (elsewhere != null) throw IllegalStateException(tr(
            "This pack's git settings send ${if (push) "uploads" else "downloads"} to ${elsewhere.host ?: "another server"} instead of $shown. Your login isn't sent there. Check pushurl and insteadOf in the pack's .git/config.",
            "Die git-Einstellungen dieses Packs schicken ${if (push) "Uploads" else "Downloads"} an ${elsewhere.host ?: "einen anderen Server"} statt an $shown. Deine Anmeldung wird dort nicht hingeschickt. Prüfe pushurl und insteadOf in der .git/config des Packs."))
        return provider
    }

    private fun ident(who: Identity) = PersonIdent(who.name, who.email)

    private suspend fun <T> run(dir: Path, block: suspend () -> Outcome<T>): Outcome<T> = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: GitProblemException) {
                Outcome.Failure(CoreError.Git(e.problem, e.message!!))
            } catch (e: GitCli.Failure) {
                CoreLog.caught(e)
                Outcome.Failure(CoreError.Network(e.message!!))
            } catch (e: TransportException) {
                CoreLog.caught(e)
                Outcome.Failure(CoreError.Network(if ("not authorized" in (e.message ?: "")) tr("GitHub denied access. Please sign in again.", "GitHub verweigert den Zugriff. Bitte neu anmelden.") else e.message ?: tr("Connection error", "Verbindungsfehler")))
            } catch (e: Throwable) { CoreLog.caught(e)
                Outcome.Failure(CoreError.Pakku(e.message ?: e.toString()))
            }
        }
    }

    companion object {
        /** init, commit and clone in a temp dir; throws if JGit can't work in this runtime (used by --smoke-test). */
        fun selfTest() {
            val tmp = Files.createTempDirectory("vp-smoke")
            try {
                val origin = tmp.resolve("origin")
                Git.init().setDirectory(origin.toFile()).setInitialBranch("main").call().use { g ->
                    origin.resolve("pakku.json").writeText("{}")
                    g.add().addFilepattern(".").call()
                    g.commit().setSign(false).setGpgConfig(org.eclipse.jgit.lib.GpgConfig(org.eclipse.jgit.lib.Config())).setMessage("smoke").setAuthor("smoke", "smoke@example.invalid").setCommitter("smoke", "smoke@example.invalid").call()
                }
                Git.cloneRepository().setURI(origin.toUri().toString()).setDirectory(tmp.resolve("clone").toFile()).call().close()
                check(tmp.resolve("clone/pakku.json").exists()) { "clone is empty" }
            } finally {
                tmp.toFile().deleteRecursively()
            }
        }

        /** Seconds before a stalled push/fetch gives up (JGit waits forever by default). */
        private const val NETWORK_TIMEOUT = 60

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
