package dev.visualpakku.desktop.state

import dev.visualpakku.desktop.i18n.tr
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.config.SettingsStore
import dev.visualpakku.core.git.DeviceCode
import dev.visualpakku.core.git.GitHubClient
import dev.visualpakku.core.git.PackGit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class GitHubSession(val token: String, val login: String, val userId: Long) {
    val identity get() = PackGit.Identity(login, "$userId+$login@users.noreply.github.com")
}

sealed interface LoginState {
    data object Idle : LoginState
    data object Starting : LoginState
    data class WaitingForUser(val code: DeviceCode) : LoginState
    data class Failed(val message: String) : LoginState
}

/** App-wide GitHub login (device flow) and the stored session. */
class GitHubAccount(
    private val settings: SettingsStore,
    val client: GitHubClient,
    private val events: AppEvents,
) : ViewModel() {
    private val _session = MutableStateFlow(settings.read().let { s ->
        val token = s.githubToken; val login = s.githubLogin; val id = s.githubUserId
        if (token != null && login != null && id != null) GitHubSession(token, login, id) else null
    })
    val session: StateFlow<GitHubSession?> = _session.asStateFlow()

    private val _login = MutableStateFlow<LoginState>(LoginState.Idle)
    val login: StateFlow<LoginState> = _login.asStateFlow()
    private var loginJob: Job? = null

    fun startLogin(openBrowser: (String) -> Unit) {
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
                    settings.write(settings.read().copy(githubToken = token, githubLogin = u.value.login, githubUserId = u.value.id))
                    _session.value = GitHubSession(token, u.value.login, u.value.id)
                    _login.value = LoginState.Idle
                    events.toast(tr("Signed in as @${u.value.login}.", "Angemeldet als @${u.value.login}."))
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
            settings.write(settings.read().copy(githubToken = null, githubLogin = null, githubUserId = null))
            _session.value = null
            events.toast(tr("Signed out of GitHub.", "Von GitHub abgemeldet."))
        }
    }

    fun saveClientId(id: String) {
        scope.launch { settings.write(settings.read().copy(githubClientId = id.trim().ifBlank { null })) }
    }

    val clientIdFromSettings: String get() = settings.read().githubClientId.orEmpty()
}
