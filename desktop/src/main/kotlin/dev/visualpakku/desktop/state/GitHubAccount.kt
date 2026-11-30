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

/**
 * Signed in on a Git host: GitHub, or your own server ([host] says which). [email] is what the
 * server reports; GitHub commits use its private noreply address.
 */
data class GitHubSession(
    val token: String, val login: String, val userId: Long, val source: LoginSource = LoginSource.DEVICE_FLOW,
    val host: dev.visualpakku.core.git.GitHost? = null, val email: String? = null,
    /** Who commits are written as when it isn't the account (the user's git config, for the installed git). */
    val identityOverride: PackGit.Identity? = null,
) {
    val isGitHub: Boolean get() = host == null || host.kind == dev.visualpakku.core.git.GitServerKind.GITHUB
    /** "GitHub" or the server's name. */
    val hostName: String get() = host?.name ?: "GitHub"
    val identity get() = identityOverride ?: if (isGitHub) PackGit.Identity(login, "$userId+$login@users.noreply.github.com")
        else PackGit.Identity(login, email ?: "$login@${hostName}")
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
        if (token != null && login != null && id != null) GitHubSession(token, login, id, source, client) else null
    })
    val session: StateFlow<GitHubSession?> = _session.asStateFlow()

    // -- your own Git server, next to GitHub --

    private val _server = MutableStateFlow(settings.read().let { s ->
        val kind = s.gitServerKind?.let { n -> dev.visualpakku.core.git.GitServerKind.entries.firstOrNull { it.name == n } }
        val url = s.gitServerUrl; val token = s.gitServerToken; val login = s.gitServerLogin
        if (kind != null && url != null && token != null && login != null)
            runCatching { GitHubSession(token, login, s.gitServerUserId ?: 0, LoginSource.TOKEN, dev.visualpakku.core.git.GitHost.server(kind, url), s.gitServerEmail) }.getOrNull()
        else null
    })
    /** Signed in on your own Gitea/Forgejo or GitLab, or null. */
    val server: StateFlow<GitHubSession?> = _server.asStateFlow()

    /** Every host you're signed in on, GitHub first. */
    val sessions: List<GitHubSession> get() = listOfNotNull(_session.value, _server.value)

    /**
     * The sign-in that fits a remote: your server's for its URLs, GitHub's otherwise. Without a
     * remote yet (a pack not online), GitHub if signed in there, else your server.
     */
    fun sessionFor(remoteUrl: String?): GitHubSession? {
        val server = _server.value
        if (remoteUrl == null) return _session.value ?: server
        if (server != null && server.host?.owns(remoteUrl) == true) return server
        return _session.value
    }

    /** Checks [token] on the server at [url] and keeps it; returns an error message, or null when connected. */
    suspend fun connectServer(kind: dev.visualpakku.core.git.GitServerKind, url: String, token: String): String? {
        val host = runCatching { dev.visualpakku.core.git.GitHost.server(kind, url) }.getOrElse { return tr("That isn't a valid address.", "Das ist keine gültige Adresse.") }
        return when (val u = host.user(token.trim())) {
            is Outcome.Failure -> u.error.message
            is Outcome.Ok -> {
                settings.write(settings.read().copy(gitServerKind = kind.name, gitServerUrl = host.webUrl, gitServerToken = token.trim(),
                    gitServerLogin = u.value.login, gitServerUserId = u.value.id, gitServerEmail = u.value.email))
                _server.value = GitHubSession(token.trim(), u.value.login, u.value.id, LoginSource.TOKEN, host, u.value.email)
                events.toast(tr("Connected to ${host.name} as @${u.value.login}.", "Mit ${host.name} verbunden als @${u.value.login}."))
                null
            }
        }
    }

    fun disconnectServer() {
        scope.launch {
            val name = _server.value?.hostName
            settings.write(settings.read().copy(gitServerKind = null, gitServerUrl = null, gitServerToken = null, gitServerLogin = null,
                gitServerUserId = null, gitServerEmail = null))
            _server.value = null
            name?.let { events.toast(tr("Disconnected from $it.", "Von $it getrennt.")) }
        }
    }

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
        _session.value = GitHubSession(token, user.login, user.id, source, client)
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
