package dev.visualpakku.desktop.state

import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.config.SettingsStore
import dev.visualpakku.core.git.DeviceCode
import dev.visualpakku.core.git.ExistingLogins
import dev.visualpakku.core.git.FoundLogin
import dev.visualpakku.core.git.GitHubUser
import dev.visualpakku.core.git.LoginSource
import dev.visualpakku.core.git.GitHubClient
import dev.visualpakku.core.git.PackGit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class GitHubSession(val token: String, val login: String, val userId: Long, val source: LoginSource = LoginSource.DEVICE_FLOW) {
    val identity get() = PackGit.Identity(login, "$userId+$login@users.noreply.github.com")
}

/** A login found on this computer, already verified against the GitHub API. */
data class FoundAccount(val login: FoundLogin, val user: GitHubUser)

sealed interface LoginState {
    data object Idle : LoginState
    /** First screen: existing logins ([found] null while detecting) and, if configured, browser sign-in. */
    data class Choosing(val found: List<FoundAccount>?, val browserAvailable: Boolean) : LoginState
    data object Starting : LoginState
    data class WaitingForUser(val code: DeviceCode) : LoginState
    data class Failed(val message: String) : LoginState
}

/** App-wide GitHub login (device flow) and the stored session. */
class GitHubAccount(
    private val settings: SettingsStore,
    val client: GitHubClient,
    private val events: AppEvents,
    private val existing: ExistingLogins = ExistingLogins(),
) : ViewModel() {
    private val _session = MutableStateFlow(settings.read().let { s ->
        val token = s.githubToken; val login = s.githubLogin; val id = s.githubUserId
        val source = s.githubSource?.let { n -> LoginSource.entries.firstOrNull { it.name == n } } ?: LoginSource.DEVICE_FLOW
        if (token != null && login != null && id != null) GitHubSession(token, login, id, source) else null
    })
    val session: StateFlow<GitHubSession?> = _session.asStateFlow()

    private val _login = MutableStateFlow<LoginState>(LoginState.Idle)
    val login: StateFlow<LoginState> = _login.asStateFlow()
    private var loginJob: Job? = null

    /** Opens the sign-in dialog: looks for logins that already exist on this computer (GitHub CLI, git credentials). */
    fun startLogin() {
        loginJob?.cancel()
        _login.value = LoginState.Choosing(null, client.isConfigured)
        loginJob = scope.launch {
            val found = existing.detect().mapNotNull { f ->
                (client.user(f.token) as? Outcome.Ok)?.value?.let { FoundAccount(f, it) }
            }.distinctBy { it.user.id to it.login.source }
            if (_login.value is LoginState.Choosing) _login.value = LoginState.Choosing(found, client.isConfigured)
        }
    }

    fun useExisting(account: FoundAccount) {
        loginJob?.cancel()
        _login.value = LoginState.Idle
        scope.launch { save(account.login.token, account.user, account.login.source) }
    }

    private suspend fun save(token: String, user: GitHubUser, source: LoginSource) {
        settings.write(settings.read().copy(githubToken = token, githubLogin = user.login, githubUserId = user.id, githubSource = source.name))
        _session.value = GitHubSession(token, user.login, user.id, source)
        events.toast(tr("Signed in as @${user.login}.", "Angemeldet als @${user.login}."))
    }

    /** Device flow in the browser; needs the app's OAuth client id. */
    fun startBrowserLogin(openBrowser: (String) -> Unit) {
        loginJob?.cancel()
        _login.value = LoginState.Starting
        loginJob = scope.launch {
            val code = when (val r = client.startDeviceFlow()) {
                is Outcome.Ok -> r.value
                is Outcome.Failure -> { _login.value = LoginState.Failed(r.error.message); return@launch }
            }
            _login.value = LoginState.WaitingForUser(code)
            openBrowser(code.verificationUri)
            val token = when (val r = client.awaitToken(code)) {
                is Outcome.Ok -> r.value
                is Outcome.Failure -> { _login.value = LoginState.Failed(r.error.message); return@launch }
            }
            when (val u = client.user(token)) {
                is Outcome.Ok -> {
                    _login.value = LoginState.Idle
                    save(token, u.value, LoginSource.DEVICE_FLOW)
                }
                is Outcome.Failure -> _login.value = LoginState.Failed(u.error.message)
            }
        }
    }

    fun cancelLogin() {
        loginJob?.cancel()
        _login.value = LoginState.Idle
    }

    fun logout() {
        scope.launch {
            settings.write(settings.read().copy(githubToken = null, githubLogin = null, githubUserId = null, githubSource = null))
            _session.value = null
            events.toast(tr("Signed out of GitHub.", "Von GitHub abgemeldet."))
        }
    }
}
