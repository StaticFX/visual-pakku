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
    /** Reload the pack after a pull changed files. */
    private val onFilesChanged: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow<GitState>(GitState.Loading)
    val state: StateFlow<GitState> = _state.asStateFlow()

    private val _branches = MutableStateFlow<dev.visualpakku.core.git.BranchInfo?>(null)
    val branches: StateFlow<dev.visualpakku.core.git.BranchInfo?> = _branches.asStateFlow()

    private val _repos = MutableStateFlow<List<GitHubRepo>?>(null)
    val repos: StateFlow<List<GitHubRepo>?> = _repos.asStateFlow()

    init { refresh(fetch = false) }

    fun refresh(fetch: Boolean) {
        scope.launch {
            val r = git.status(pack.id.path, fetch, account.session.value?.token)
            if (r is Outcome.Ok && r.value.isRepo) (git.branches(pack.id.path) as? Outcome.Ok)?.let { _branches.value = it.value }
            _state.value = when (r) {
                is Outcome.Ok -> GitState.Ready(r.value)
                is Outcome.Failure -> if (_state.value is GitState.Ready && fetch) {
                    events.toast(r.error.message); _state.value
                } else GitState.Error(r.error.message)
            }
        }
    }

    fun loadRepos() {
        val s = account.session.value ?: return
        scope.launch {
            when (val r = account.client.repos(s.token)) {
                is Outcome.Ok -> _repos.value = r.value
                is Outcome.Failure -> events.toast(r.error.message)
            }
        }
    }

    fun createAndConnect(name: String, private: Boolean) = withSession(tr("Creating GitHub repo", "Lege GitHub-Repo an")) { s ->
        when (val repo = account.client.createRepo(s.token, name, private, "Minecraft modpack (Pakku), managed with Visual Pakku")) {
            is Outcome.Failure -> repo
            is Outcome.Ok -> git.initAndPush(pack.id.path, repo.value.cloneUrl, s.token, s.identity)
                .also { if (it is Outcome.Ok) events.toast(tr("Connected to ${repo.value.fullName}.", "Mit ${repo.value.fullName} verknüpft.")) }
        }
    }

    fun connectExisting(repo: GitHubRepo) = withSession(tr("Connecting ${repo.fullName}", "Verknüpfe ${repo.fullName}")) { s ->
        git.initAndPush(pack.id.path, repo.cloneUrl, s.token, s.identity)
            .also { if (it is Outcome.Ok) events.toast(tr("Connected to ${repo.fullName}.", "Mit ${repo.fullName} verknüpft.")) }
    }

    fun commit(message: String, andPush: Boolean) = withSession(if (andPush) "Commit & Push" else "Commit") { s ->
        when (val c = git.commit(pack.id.path, message, s.identity)) {
            is Outcome.Failure -> c
            is Outcome.Ok -> if (andPush) git.push(pack.id.path, s.token) else c
        }
    }

    fun pull() = withSession("Pull") { s ->
        git.pull(pack.id.path, s.token, s.identity).also {
            if (it is Outcome.Ok) { events.toast(it.value); onFilesChanged() }
        }
    }

    fun push() = withSession("Push") { s -> git.push(pack.id.path, s.token) }

    // Branch operations are local; only the remote-only checkout needs a prior fetch, which refresh(fetch) did.
    fun checkout(name: String) = local(tr("Switching to $name", "Wechsle zu $name")) {
        git.checkout(pack.id.path, name).also { if (it is Outcome.Ok) { events.toast("Branch $name"); onFilesChanged() } }
    }

    fun createBranch(name: String) = local(tr("Creating branch", "Lege Branch an")) {
        git.createBranch(pack.id.path, name.trim()).also { if (it is Outcome.Ok) events.toast(tr("Branch ${name.trim()} created.", "Branch ${name.trim()} angelegt.")) }
    }

    fun merge(from: String) = local("Merge $from") {
        git.mergeBranch(pack.id.path, from, account.session.value?.identity).also {
            if (it is Outcome.Ok) { events.toast(it.value); onFilesChanged() }
        }
    }

    fun deleteBranch(name: String) = local(tr("Deleting $name", "Lösche $name")) { git.deleteBranch(pack.id.path, name) }

    private fun local(label: String, action: suspend () -> Outcome<*>) {
        val current = _state.value as? GitState.Ready ?: return
        if (current.working != null) return
        _state.value = current.copy(working = label)
        scope.launch {
            (operations.track(label) { action() } as? Outcome.Failure)?.let { events.toast(it.error.message) }
            refresh(fetch = false)
        }
    }

    private fun withSession(label: String, action: suspend (GitHubSession) -> Outcome<*>) {
        val s = account.session.value ?: run { events.toast(tr("Sign in with GitHub in Settings first.", "Bitte zuerst in den Einstellungen mit GitHub anmelden.")); return }
        val current = _state.value as? GitState.Ready
        if (current?.working != null) return
        if (current != null) _state.value = current.copy(working = label)
        scope.launch {
            when (val r = operations.track(label) { action(s) }) {
                is Outcome.Failure -> events.toast(r.error.message)
                is Outcome.Ok -> Unit
            }
            refresh(fetch = false)
        }
    }
}
