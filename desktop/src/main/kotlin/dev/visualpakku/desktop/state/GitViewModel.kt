package dev.visualpakku.desktop.state

import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.git.GitHubRepo
import dev.visualpakku.core.git.GitStatus
import dev.visualpakku.core.git.PackGit
import dev.visualpakku.core.model.PackSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import dev.visualpakku.core.CoreError
import dev.visualpakku.core.changes.ProjectChangeKind
import dev.visualpakku.core.config.AppDirs
import dev.visualpakku.core.git.BranchInfo
import dev.visualpakku.core.git.CommitChanges
import dev.visualpakku.core.git.GitCli
import dev.visualpakku.core.git.GitHubClient
import dev.visualpakku.core.git.GitProblem
import dev.visualpakku.core.git.HistoryEntry
import dev.visualpakku.core.git.RemotePack
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.LocalDate

/** Linking the local pack to a repo that may already hold a pack. */
sealed interface LinkPlan {
    val repo: GitHubRepo
    data class Checking(override val repo: GitHubRepo) : LinkPlan
    /** The repo has commits: the user picks whose version wins. */
    data class Choose(override val repo: GitHubRepo, val remote: RemotePack) : LinkPlan
}

sealed interface GitState {
    data object Loading : GitState
    data class Ready(val status: GitStatus, val working: String? = null) : GitState
    data class Error(val message: String) : GitState
}

class GitViewModel(
    val pack: PackSummary,
    private val git: PackGit,
    private val account: GitHubAccount,
    private val events: AppEvents,
    private val operations: Operations,
    /** Where "use the repo's version" copies the local pack first. */
    private val backupRoot: Path = AppDirs.dataDir().resolve("backups"),
    /** Reload the pack after a pull changed files. */
    private val onFilesChanged: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow<GitState>(GitState.Loading)
    val state: StateFlow<GitState> = _state.asStateFlow()

    private val _branches = MutableStateFlow<BranchInfo?>(null)
    val branches: StateFlow<BranchInfo?> = _branches.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>?>(null)
    /** All branches' commits with graph and pack changes; null while loading. */
    val history: StateFlow<List<HistoryEntry>?> = _history.asStateFlow()

    private val _repos = MutableStateFlow<List<GitHubRepo>?>(null)
    val repos: StateFlow<List<GitHubRepo>?> = _repos.asStateFlow()

    // -- mirrors: more remotes next to the main one; every push goes to them too --

    /** A remote as the Git tab lists it; [state] is null until checked (or for the main remote). */
    data class RemoteRow(val name: String, val url: String, val main: Boolean, val state: PackGit.MirrorState? = null)
    private val _remotes = MutableStateFlow<List<RemoteRow>>(emptyList())
    val remotes: StateFlow<List<RemoteRow>> = _remotes.asStateFlow()

    private fun tokenFor(url: String): String? = sessionForRemote(url)?.token

    /** Reads the remotes; with [check], asks each mirror how it stands. */
    private suspend fun loadMirrors(check: Boolean) {
        val list = git.remotes(pack.id.path)
        val known = _remotes.value.associateBy { it.name }
        _remotes.value = list.map { RemoteRow(it.name, it.url, it.main, known[it.name]?.state) }
        if (check && list.any { !it.main }) (git.mirrorStates(pack.id.path, ::tokenFor) as? Outcome.Ok)?.value?.let { states ->
            _remotes.value = _remotes.value.map { r -> if (r.main) r else r.copy(state = states[r.name]) }
        }
    }

    /** After a push: the same branch to every mirror; a mirror that fails is reported, the rest go on. */
    private suspend fun pushToMirrors(): Outcome<Unit> {
        if (git.remotes(pack.id.path).none { !it.main }) return Outcome.Ok(Unit)
        val failed = (git.pushMirrors(pack.id.path, ::tokenFor) as? Outcome.Ok)?.value.orEmpty()
        failed.forEach { (name, msg) -> events.error(tr("Mirror $name: $msg", "Spiegel $name: $msg")) }
        loadMirrors(check = true)
        return Outcome.Ok(Unit)
    }

    fun removeMirror(name: String) = local(tr("Removing $name", "Entferne $name")) {
        git.removeRemote(pack.id.path, name).also { if (it is Outcome.Ok) events.toast(tr("$name is no longer a mirror (nothing on the server was deleted).", "$name ist kein Spiegel mehr (auf dem Server wurde nichts gelöscht).")) }
    }

    /** The mirror becomes the main remote (pull, status and reset come from there); the old main one becomes a mirror. */
    fun makeMain(name: String) = local(tr("Switching the main server", "Wechsle den Hauptserver")) {
        when (val r = git.makeMain(pack.id.path, name)) {
            is Outcome.Failure -> r
            is Outcome.Ok -> git.status(pack.id.path, fetch = true, token = tokenFor(git.remotes(pack.id.path).first { it.main }.url))
        }
    }

    /** Asks every mirror how it stands. */
    fun checkMirrors() { scope.launch { loadMirrors(check = true) } }

    init { refresh(fetch = false) }

    /** The pack's remote as of the last status; null if it isn't online yet. */
    private fun currentRemote(): String? = (_state.value as? GitState.Ready)?.status?.remoteUrl

    /** "GitHub", or the other server's name, for the pack's remote. */
    val hostName: String get() {
        val remote = currentRemote() ?: return "GitHub"   // not online yet: GitHub is where it goes by default
        val host = GitHubAccount.hostOf(remote)
        return when { host == "github.com" -> "GitHub"; host != null -> host; else -> tr("the server", "dem Server") }
    }

    /**
     * The sign-in for [url]: GitHub's or the token saved for another server; for SSH the installed git
     * signs in by itself, so a stand-in carries just who commits (the user's git config).
     */
    private fun sessionForRemote(url: String?): GitHubSession? {
        val ssh = GitCli.isSsh(url)
        val s = account.sessionFor(url)
        if (!ssh) return s
        if (!git.hasCli) return s
        val who = git.cliIdentity() ?: s?.identity ?: System.getProperty("user.name").orEmpty().ifBlank { "git" }.let { PackGit.Identity(it, "$it@localhost") }
        return (s ?: GitHubSession("", who.name, 0)).copy(identityOverride = who)
    }

    /** Signing in isn't needed for this pack (an SSH remote with git installed). */
    val worksWithoutLogin: Boolean get() = GitCli.isSsh(currentRemote()) && git.hasCli

    // -- another server, by URL --

    sealed interface OtherRemote {
        data object Idle : OtherRemote
        data object Checking : OtherRemote
        data class Failed(val message: String) : OtherRemote
        data object Done : OtherRemote
    }
    private val _other = MutableStateFlow<OtherRemote>(OtherRemote.Idle)
    val other: StateFlow<OtherRemote> = _other.asStateFlow()
    fun resetOther() { _other.value = OtherRemote.Idle }
    /** A token is already saved for [host] (the field may stay empty). */
    fun hasTokenFor(host: String): Boolean = account.hostToken(host) != null
    /** git is installed (needed for SSH remotes). */
    val hasGit: Boolean get() = git.hasCli
    /** The pack's remote, for "Change remote…". */
    val remote: String? get() = currentRemote()

    /**
     * Uses [url] (any Git server, https or SSH) for this pack: saves [token] for its server if given,
     * checks that the server answers, then puts the pack there (empty repo), offers to link (repo with
     * a pack), or points an already linked pack at it.
     */
    fun useOtherRemote(url: String, token: String?, asMirror: Boolean = false) {
        val u = url.trim()
        val host = GitHubAccount.hostOf(u) ?: run { _other.value = OtherRemote.Failed(tr("That isn't a valid server address.", "Das ist keine gültige Serveradresse.")); return }
        _other.value = OtherRemote.Checking
        scope.launch {
            val ssh = GitCli.isSsh(u)
            if (!ssh && host != "github.com" && !token.isNullOrBlank()) account.saveHostToken(host, token)
            val tokenToUse = if (ssh) null else token?.trim()?.ifBlank { null } ?: account.sessionFor(u)?.token
            when (val r = git.checkRemote(u, tokenToUse)) {
                is Outcome.Failure -> _other.value = OtherRemote.Failed(r.error.message)
                is Outcome.Ok -> {
                    _other.value = OtherRemote.Done
                    val linked = currentRemote() != null
                    val name = u.removeSuffix(".git").substringAfter(host).trimStart(':', '/')
                    val repo = GitHubRepo(name, u, PackGit.webUrl(u) ?: u, true, null)
                    when {
                        // already online elsewhere: point origin at the new place and fetch what's there
                        // a mirror: added next to the main remote and filled right away
                        asMirror -> local(tr("Adding $host as a mirror", "Füge $host als Spiegel hinzu")) {
                            when (val add = git.addMirror(pack.id.path, u)) {
                                is Outcome.Failure -> add
                                is Outcome.Ok -> pushToMirrors().also { events.toast(tr("$host is now a mirror: every upload goes there too.", "$host ist jetzt ein Spiegel: Jedes Hochladen geht auch dorthin.")) }
                            }
                        }
                        linked -> local(tr("Switching to $host", "Wechsle zu $host")) {
                            when (val set = git.setRemote(pack.id.path, u)) {
                                is Outcome.Failure -> set
                                is Outcome.Ok -> git.status(pack.id.path, fetch = true, token = tokenToUse)
                                    .also { if (it is Outcome.Ok) events.toast(tr("The pack now uses $name on $host.", "Das Pack nutzt jetzt $name auf $host.")) }
                            }
                        }
                        r.value.isEmpty() -> withSession(tr("Putting the pack on $host", "Stelle das Pack auf $host"), session = sessionForRemote(u)) { s ->
                            git.initAndPush(pack.id.path, u, s.token, s.identity)
                                .also { if (it is Outcome.Ok) events.toast(tr("Connected to $name on $host.", "Mit $name auf $host verknüpft.")) }
                        }
                        else -> connectExisting(repo)
                    }
                }
            }
        }
    }

    fun refresh(fetch: Boolean) {
        scope.launch {
            val r = git.status(pack.id.path, fetch, sessionForRemote(currentRemote())?.token)
            if (r is Outcome.Ok && r.value.isRepo) {
                (git.branches(pack.id.path) as? Outcome.Ok)?.let { _branches.value = it.value }
                (git.history(pack.id.path) as? Outcome.Ok)?.let { _history.value = it.value }
                loadMirrors(check = fetch)
            }
            _state.value = when (r) {
                is Outcome.Ok -> GitState.Ready(r.value)
                is Outcome.Failure -> if (_state.value is GitState.Ready && fetch) {
                    events.error(r.error.message); _state.value
                } else GitState.Error(r.error.message)
            }
        }
    }

    fun loadRepos() {
        val s = account.session.value ?: return
        scope.launch {
            when (val r = account.client.repos(s.token)) {
                is Outcome.Ok -> _repos.value = r.value
                is Outcome.Failure -> events.error(r.error.message)
            }
        }
    }

    fun createAndConnect(name: String, private: Boolean) = withSession(tr("Putting the pack on GitHub", "Stelle das Pack auf GitHub")) { s ->
        when (val repo = account.client.createRepo(s.token, name, private, "Minecraft modpack (Pakku), managed with Visual Pakku")) {
            is Outcome.Failure -> repo
            is Outcome.Ok -> git.initAndPush(pack.id.path, repo.value.cloneUrl, s.token, s.identity)
                .also { if (it is Outcome.Ok) events.toast(tr("Connected to ${repo.value.fullName}.", "Mit ${repo.value.fullName} verknüpft.")) }
        }
    }

    private val _link = MutableStateFlow<LinkPlan?>(null)
    val link: StateFlow<LinkPlan?> = _link.asStateFlow()

    /** Lookup errors for the "owner/name or link" field. */
    private val _lookupError = MutableStateFlow<String?>(null)
    val lookupError: StateFlow<String?> = _lookupError.asStateFlow()

    /** Any repo by "owner/name" or GitHub link, also someone else's. */
    fun lookUp(input: String) {
        val s = account.session.value ?: return
        val fullName = GitHubClient.cloneUrlOf(input)?.let(GitHubClient::fullNameOf)
            ?: run { _lookupError.value = tr("Enter owner/name or a GitHub link.", "owner/name oder einen GitHub-Link eingeben."); return }
        _lookupError.value = null
        scope.launch {
            when (val r = account.client.repo(s.token, fullName)) {
                is Outcome.Ok -> connectExisting(r.value)
                is Outcome.Failure -> _lookupError.value = tr("$fullName wasn't found, or you have no access to it.", "$fullName wurde nicht gefunden, oder du hast keinen Zugriff.")
            }
        }
    }

    /** Empty repo: push straight away. Repo with commits: ask whose version to use. */
    fun connectExisting(repo: GitHubRepo) {
        val s = sessionForRemote(repo.cloneUrl) ?: run { events.toast(tr("Sign in with GitHub in Settings first, or save a token for this server.", "Bitte zuerst in den Einstellungen mit GitHub anmelden oder einen Token für diesen Server hinterlegen.")); return }
        if (_link.value is LinkPlan.Checking) return
        _link.value = LinkPlan.Checking(repo)
        scope.launch {
            val info = git.inspectRemote(pack.id.path, repo.cloneUrl, s.token)
            _link.value = null
            when {
                info is Outcome.Failure -> events.error(info.error.message)
                info is Outcome.Ok && !info.value.isEmpty -> _link.value = LinkPlan.Choose(repo, info.value)
                !repo.canPush -> events.toast(tr("${repo.fullName} is empty and you can't upload to it. Ask the owner to invite you.",
                    "${repo.fullName} ist leer und du darfst nichts hochladen. Bitte den Besitzer um eine Einladung."))
                else -> withSession(tr("Connecting ${repo.fullName}", "Verknüpfe ${repo.fullName}"), session = s) { s2 ->
                    git.initAndPush(pack.id.path, repo.cloneUrl, s2.token, s2.identity)
                        .also { if (it is Outcome.Ok) events.toast(tr("Connected to ${repo.fullName}.", "Mit ${repo.fullName} verknüpft.")) }
                }
            }
        }
    }

    fun cancelLink() { _link.value = null }

    /** The last push/pull that couldn't go on, with its message; the Git tab offers a way out. */
    private val _problem = MutableStateFlow<Pair<GitProblem, String>?>(null)
    val problem: StateFlow<Pair<GitProblem, String>?> = _problem.asStateFlow()

    fun dismissProblem() { _problem.value = null }

    /** Keeps the local commits on a new branch and puts this one back to GitHub's state. */
    fun moveLocalCommits() = withSession(tr("Keeping your versions as a separate variant", "Behalte deine Versionen als eigene Variante")) { s ->
        val date = LocalDate.now().toString()
        git.moveLocalCommitsToBranch(pack.id.path, "${s.login}/local-$date", s.token).also { r ->
            if (r is Outcome.Ok) {
                _problem.value = null
                onFilesChanged()
                events.toast(tr("Your versions are safe in the variant ${r.value}. You can get new versions again.",
                    "Deine Versionen liegen sicher in der Variante ${r.value}. Neue Versionen holen geht wieder."))
            }
        }
    }

    /** My files become a branch on top of theirs; nothing of theirs changes. */
    fun linkKeepingMine() {
        val plan = _link.value as? LinkPlan.Choose ?: return
        _link.value = null
        withSession(tr("Linking ${plan.repo.fullName}", "Verknüpfe ${plan.repo.fullName}"), session = sessionForRemote(plan.repo.cloneUrl)) { s ->
            git.linkKeepingMine(pack.id.path, plan.repo.cloneUrl, s.token, s.identity, "${s.login}/local", push = plan.repo.canPush).also { r ->
                if (r is Outcome.Ok) events.toast(
                    if (plan.repo.canPush) tr("Linked. Your version is in the variant ${r.value} of ${plan.repo.fullName}. Move it into ${plan.remote.defaultBranch} when you're ready.",
                        "Verknüpft. Deine Version liegt in der Variante ${r.value} von ${plan.repo.fullName}. Übernimm sie in ${plan.remote.defaultBranch}, wenn du so weit bist.")
                    else tr("Linked read-only. Your version is in the variant ${r.value}, only on this computer. To upload, ask the owner of ${plan.repo.fullName} to invite you.",
                        "Nur lesend verknüpft. Deine Version liegt in der Variante ${r.value}, nur auf diesem Computer. Zum Hochladen bitte den Besitzer von ${plan.repo.fullName} um eine Einladung.")
                )
            }
        }
    }

    /** The repo's version replaces the folder; the current files are copied to a backup first. */
    fun linkTakingTheirs() {
        val plan = _link.value as? LinkPlan.Choose ?: return
        _link.value = null
        withSession(tr("Linking ${plan.repo.fullName}", "Verknüpfe ${plan.repo.fullName}"), session = sessionForRemote(plan.repo.cloneUrl)) { s ->
            val backup = backupRoot.resolve("${pack.id.path.fileName}-${java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))}")
            val copied = runCatching { copyPack(pack.id.path, backup) }
            if (copied.isFailure) return@withSession Outcome.Failure(CoreError.Pakku(
                tr("Couldn't back up the pack, nothing was changed: ${copied.exceptionOrNull()?.message}", "Backup fehlgeschlagen, nichts wurde geändert: ${copied.exceptionOrNull()?.message}")))
            git.linkTakingTheirs(pack.id.path, plan.repo.cloneUrl, s.token).also { r ->
                if (r is Outcome.Ok) {
                    onFilesChanged()
                    events.toast(tr("Now using ${plan.repo.fullName}. Your previous version is in $backup", "Jetzt mit ${plan.repo.fullName}. Deine vorherige Version liegt in $backup"))
                }
            }
        }
    }

    private fun copyPack(from: Path, to: Path) {
        Files.walk(from).use { paths ->
            paths.forEach { p ->
                val rel = from.relativize(p)
                val first = rel.firstOrNull()?.toString()
                if (first == ".git" || first == "build") return@forEach
                val target = to.resolve(rel.toString())
                if (Files.isDirectory(p)) Files.createDirectories(target)
                else Files.copy(p, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            }
        }
    }

    fun commit(message: String, andPush: Boolean) = withSession(if (andPush) tr("Saving and uploading", "Sichere und lade hoch") else tr("Saving", "Sichere")) { s ->
        when (val c = git.commit(pack.id.path, message, s.identity)) {
            is Outcome.Failure -> c
            is Outcome.Ok -> if (andPush) git.push(pack.id.path, s.token).also { if (it is Outcome.Ok) pushToMirrors() } else c
        }
    }

    fun pull() = withSession(tr("Getting the new versions", "Hole die neuen Versionen")) { s ->
        git.pull(pack.id.path, s.token, s.identity).also {
            if (it is Outcome.Ok) { events.toast(it.value); onFilesChanged() }
        }
    }

    /** Back to exactly what GitHub's main branch has; unpushed commits are kept on a backup branch. */
    fun resetToRemote(onDone: () -> Unit = {}) = local(tr("Resetting to $hostName", "Setze auf $hostName-Stand zurück")) {
        git.resetToRemote(pack.id.path, sessionForRemote(currentRemote())?.token).also { r ->
            if (r is Outcome.Ok) {
                events.toast(r.value.backupBranch?.let { tr("Reset to ${r.value.branch}. Your versions that weren't uploaded are in the variant $it.",
                    "Auf ${r.value.branch} zurückgesetzt. Deine nicht hochgeladenen Versionen liegen in der Variante $it.") }
                    ?: tr("Reset to ${r.value.branch} as on $hostName.", "Auf ${r.value.branch} wie auf $hostName zurückgesetzt."))
                onFilesChanged(); onDone()
            }
        }
    }

    /**
     * Puts the branch back to an earlier version (the later ones go to a backup branch). With
     * [andUpload] the branch online is overwritten with it, so it's undone there too.
     */
    fun resetTo(commitId: String, subject: String, andUpload: Boolean) {
        val current = _state.value as? GitState.Ready ?: return
        if (current.working != null) return
        val s = sessionForRemote(currentRemote())
        if (andUpload && s == null && !worksWithoutLogin) { events.toast(tr("Sign in with GitHub in Settings first, or save a token for this server.", "Bitte zuerst in den Einstellungen mit GitHub anmelden oder einen Token für diesen Server hinterlegen.")); return }
        val label = tr("Resetting to \"$subject\"", "Setze zurück auf \"$subject\"")
        _state.value = current.copy(working = label)
        scope.launch {
            when (val r = operations.track(label) { git.resetTo(pack.id.path, commitId) }) {
                is Outcome.Failure -> events.error(r.error.message)
                is Outcome.Ok -> {
                    onFilesChanged()
                    val kept = r.value.backupBranch?.let { tr(" The later versions are in the variant $it.", " Die späteren Versionen liegen in der Variante $it.") }.orEmpty()
                    if (!andUpload) events.toast(tr("Reset to \"$subject\".", "Auf \"$subject\" zurückgesetzt.") + kept)
                    else when (val p = operations.track(tr("Uploading", "Lade hoch")) { git.push(pack.id.path, s?.token, overwrite = true) }) {
                        is Outcome.Ok -> { _problem.value = null; pushToMirrors()
                            events.toast(tr("Reset to \"$subject\" and uploaded.", "Auf \"$subject\" zurückgesetzt und hochgeladen.") + kept) }
                        is Outcome.Failure -> {
                            events.error(tr("Reset here, but the upload failed: ", "Hier zurückgesetzt, aber das Hochladen schlug fehl: ") + p.error.message)
                            (p.error as? CoreError.Git)?.let { _problem.value = it.problem to it.message }
                        }
                    }
                }
            }
            refresh(fetch = andUpload)
        }
    }

    fun push() = withSession(tr("Uploading", "Lade hoch")) { s -> git.push(pack.id.path, s.token).also { if (it is Outcome.Ok) pushToMirrors() } }

    /** Get what's new online, then upload what's only here (one button instead of pull + push). */
    fun sync() = withSession(tr("Syncing", "Gleiche ab")) { s ->
        val st = (_state.value as? GitState.Ready)?.status
        if (st != null && st.behind > 0) {
            val p = git.pull(pack.id.path, s.token, s.identity)
            if (p is Outcome.Failure) return@withSession p
            events.toast(p.let { (it as Outcome.Ok).value }); onFilesChanged()
        }
        val pushed = if (st == null || st.ahead > 0 || st.behind > 0) git.push(pack.id.path, s.token) else Outcome.Ok(Unit)
        // rejected because something new arrived since the last look: that's what syncing is for, get it and try once more
        if (pushed is Outcome.Failure && (pushed.error as? CoreError.Git)?.problem == GitProblem.DIVERGED)
            pullThenPush(s)
        else pushed.also { if (it is Outcome.Ok) pushToMirrors() }
    }

    /** Gets what's new online (merging it with the local versions), then uploads; conflicts stop it before anything is pushed. */
    private suspend fun pullThenPush(s: GitHubSession): Outcome<*> {
        val p = git.pull(pack.id.path, s.token, s.identity)
        if (p is Outcome.Failure) return p
        onFilesChanged()
        return git.push(pack.id.path, s.token).also { if (it is Outcome.Ok) { _problem.value = null; pushToMirrors(); events.toast(tr("Got the new versions and uploaded yours.", "Neue Versionen geholt und deine hochgeladen.")) } }
    }

    /** After a rejected upload: the new versions from online first, then the local ones go up. */
    companion object {
        /** "Add Mod A, Update Mod B, Edit mod-a-options.json" (at most four parts, then "and N more"). */
        fun messageFor(c: CommitChanges): String? {
            fun side(s: String?) = when (s?.uppercase()) { "CLIENT" -> "client only"; "SERVER" -> "server only"; else -> "client and server" }
            val parts = c.projects.map { p ->
                when (p.kind) {
                    ProjectChangeKind.ADDED -> "Add ${p.name}"
                    ProjectChangeKind.REMOVED -> "Remove ${p.name}"
                    ProjectChangeKind.UPDATED -> "Update ${p.name}"
                    ProjectChangeKind.SIDE_CHANGED -> "${p.name}: ${side(p.after)}"
                    ProjectChangeKind.PINNED -> "Pin ${p.name}"
                    ProjectChangeKind.UNPINNED -> "Unpin ${p.name}"
                }
            } + c.otherFiles.map { f ->
                when {
                    f == "pakku.json" -> "Update pack info"
                    f.startsWith(".visualpakku/icon") -> "Change the icon"
                    else -> "Edit ${f.substringAfterLast('/')}"
                }
            }.distinct()
            if (parts.isEmpty()) return null
            return if (parts.size <= 4) parts.joinToString(", ") else parts.take(3).joinToString(", ") + " and ${parts.size - 3} more"
        }
    }

    /** Where the save-version wizard stands. */
    sealed interface SaveState {
        data object Idle : SaveState
        data class Saving(val label: String) : SaveState
        data class Saved(val pushed: Boolean) : SaveState
        /** Saved here; the upload was rejected because there are newer versions online. */
        data object Rejected : SaveState
    }
    private val _save = MutableStateFlow<SaveState>(SaveState.Idle)
    val save: StateFlow<SaveState> = _save.asStateFlow()
    fun resetSave() { _save.value = SaveState.Idle }

    /** A message for the unsaved changes, written from what they do ("Add Mod A, Update Mod B"); null if there's nothing to say. */
    suspend fun suggestedMessage(): String? =
        (git.unsavedChanges(pack.id.path) as? Outcome.Ok)?.value?.let(::messageFor)

    /** Saves the pack as a version (and uploads it), reporting each stage in [save] for the wizard. */
    fun saveVersion(message: String, andPush: Boolean) {
        if (_save.value is SaveState.Saving) return
        val s = sessionForRemote(currentRemote())
        if (andPush && s == null && !worksWithoutLogin) { events.toast(tr("Sign in with GitHub in Settings first, or save a token for this server.", "Bitte zuerst in den Einstellungen mit GitHub anmelden oder einen Token für diesen Server hinterlegen.")); return }
        val label = if (andPush) tr("Saving and uploading …", "Sichere und lade hoch …") else tr("Saving …", "Sichere …")
        _save.value = SaveState.Saving(label)
        scope.launch {
            val who = s?.identity ?: PackGit.Identity("Visual Pakku", "visual-pakku@localhost")
            val c = operations.track(label.removeSuffix(" …")) { git.commit(pack.id.path, message, who) }
            if (c is Outcome.Failure) { events.error(c.error.message); _save.value = SaveState.Idle; refresh(fetch = false); return@launch }
            var pushed = false
            var rejected = false
            if (andPush) when (val p = operations.track(tr("Uploading", "Lade hoch")) { git.push(pack.id.path, s?.token) }) {
                is Outcome.Ok -> { pushed = true; pushToMirrors() }
                is Outcome.Failure -> {
                    val problem = (p.error as? CoreError.Git)?.problem
                    if (problem == GitProblem.DIVERGED) rejected = true else events.error(p.error.message)
                    (p.error as? CoreError.Git)?.let { _problem.value = it.problem to it.message }
                }
            }
            refresh(fetch = rejected)
            _save.value = if (rejected) SaveState.Rejected else SaveState.Saved(pushed)
        }
    }

    fun getNewThenUpload() = withSession(tr("Getting the new versions", "Hole die neuen Versionen")) { s -> pullThenPush(s) }

    /**
     * After a rejected upload: what's online is replaced by the local versions. Only over what was
     * last seen online (anything newer makes it fail); the online-only versions are lost there.
     */
    fun overwriteRemote() = withSession(tr("Overwriting online", "Überschreibe online")) { s ->
        git.push(pack.id.path, s.token, overwrite = true).also {
            if (it is Outcome.Ok) { _problem.value = null; pushToMirrors(); events.toast(tr("Online now has exactly your versions.", "Online liegen jetzt genau deine Versionen.")) }
        }
    }

    // Branch operations are local; only the remote-only checkout needs a prior fetch, which refresh(fetch) did.
    fun checkout(name: String) = local(tr("Switching to $name", "Wechsle zu $name")) {
        git.checkout(pack.id.path, name).also { if (it is Outcome.Ok) { events.toast("Branch $name"); onFilesChanged() } }
    }

    fun createBranch(name: String) = local(tr("Creating variant", "Lege Variante an")) {
        git.createBranch(pack.id.path, name.trim()).also { if (it is Outcome.Ok) events.toast(tr("Variant ${name.trim()} created.", "Variante ${name.trim()} angelegt.")) }
    }

    fun merge(from: String) = local(tr("Bringing in $from", "Übernehme $from")) {
        git.mergeBranch(pack.id.path, from, sessionForRemote(currentRemote())?.identity).also {
            if (it is Outcome.Ok) { events.toast(it.value); onFilesChanged() }
        }
    }

    fun deleteBranch(name: String) = local(tr("Deleting $name", "Lösche $name")) { git.deleteBranch(pack.id.path, name) }

    private fun local(label: String, action: suspend () -> Outcome<*>) {
        val current = _state.value as? GitState.Ready ?: return
        if (current.working != null) return
        _state.value = current.copy(working = label)
        scope.launch {
            (operations.track(label) { action() } as? Outcome.Failure)?.let { events.error(it.error.message) }
            refresh(fetch = false)
        }
    }

    /** Runs [action] with the sign-in for the pack's remote (or [session]). */
    private fun withSession(label: String, session: GitHubSession? = sessionForRemote(currentRemote()), action: suspend (GitHubSession) -> Outcome<*>) {
        val s = session ?: run { events.toast(tr("Sign in with GitHub in Settings first, or save a token for this server.", "Bitte zuerst in den Einstellungen mit GitHub anmelden oder einen Token für diesen Server hinterlegen.")); return }
        val current = _state.value as? GitState.Ready
        if (current?.working != null) return
        if (current != null) _state.value = current.copy(working = label)
        scope.launch {
            when (val r = operations.track(label) { action(s) }) {
                is Outcome.Failure -> {
                    events.error(r.error.message)
                    (r.error as? CoreError.Git)?.let { _problem.value = it.problem to it.message }
                }
                is Outcome.Ok -> Unit
            }
            refresh(fetch = false)
        }
    }
}
