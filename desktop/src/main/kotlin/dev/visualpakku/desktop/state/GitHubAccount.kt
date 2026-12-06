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
 * Signed in: GitHub's token, or the one saved for another server ([host] set). Commits use GitHub's
 * private noreply address unless [identityOverride] says otherwise (the user's git config).
 */
data class GitHubSession(
    val token: String, val login: String, val userId: Long, val source: LoginSource = LoginSource.DEVICE_FLOW,
    /** The other server this token is for; null for GitHub. */
    val host: String? = null,
    val identityOverride: PackGit.Identity? = null,
) {
    val identity get() = identityOverride ?: PackGit.Identity(login, "$userId+$login@users.noreply.github.com")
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
    private val secrets: dev.visualpakku.desktop.SecretStore? = null,
    private val existing: ExistingLogins = ExistingLogins(),
) : ViewModel() {
    private val _session = MutableStateFlow(settings.read().let { s ->
        // an old token from settings.json moves into the password store once
        val legacy = s.githubToken
        if (legacy != null && secrets != null) runCatching {
            secrets?.set(dev.visualpakku.desktop.SecretStore.GITHUB, legacy)
            settings.writeBlocking(s.copy(githubToken = null))
        }
        val token = secrets?.get(dev.visualpakku.desktop.SecretStore.GITHUB) ?: s.githubToken; val login = s.githubLogin; val id = s.githubUserId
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
        secrets?.set(dev.visualpakku.desktop.SecretStore.GITHUB, token)
        settings.write(settings.read().copy(githubToken = if (secrets != null) null else token, githubLogin = user.login, githubUserId = user.id, githubSource = source.name))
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
            secrets?.remove(dev.visualpakku.desktop.SecretStore.GITHUB)
            settings.write(settings.read().copy(githubToken = null, githubLogin = null, githubUserId = null, githubSource = null))
            _session.value = null
            events.toast(tr("Signed out of GitHub.", "Von GitHub abgemeldet."))
        }
    }

    // -- other Git servers: a token per host, in the password store --

    private val _hosts = MutableStateFlow(settings.read().gitTokenHosts)
    /** Servers other than GitHub that have a saved token. */
    val hosts: StateFlow<List<String>> = _hosts.asStateFlow()

    /** The token saved for [host], if any. */
    fun hostToken(host: String): String? = secrets?.get(dev.visualpakku.desktop.SecretStore.hostKey(host))

    suspend fun saveHostToken(host: String, token: String) {
        val h = host.lowercase()
        secrets?.set(dev.visualpakku.desktop.SecretStore.hostKey(h), token.trim())
        val list = (settings.read().gitTokenHosts + h).distinct().sorted()
        settings.write(settings.read().copy(gitTokenHosts = list))
        _hosts.value = list
    }

    fun removeHostToken(host: String) {
        scope.launch {
            secrets?.remove(dev.visualpakku.desktop.SecretStore.hostKey(host))
            val list = settings.read().gitTokenHosts - host
            settings.write(settings.read().copy(gitTokenHosts = list))
            _hosts.value = list
            events.toast(tr("Token for $host removed.", "Token für $host entfernt."))
        }
    }

    /**
     * The token that fits a remote: GitHub's for GitHub (and for a pack that isn't online yet), the
     * saved one for another HTTPS server. SSH remotes need none (the installed git does that).
     */
    fun sessionFor(remoteUrl: String?): GitHubSession? {
        if (remoteUrl.isNullOrBlank()) return _session.value // not online yet
        // an address that can't be parsed gets no token: git may still connect to some host with it
        val host = hostOf(remoteUrl) ?: return null
        if (host == "github.com") return _session.value
        if (dev.visualpakku.core.git.GitCli.isSsh(remoteUrl)) return null
        val token = hostToken(host) ?: return null
        val me = _session.value
        return GitHubSession(token, me?.login ?: host, me?.userId ?: 0, LoginSource.TOKEN, host = host,
            identityOverride = me?.identity)
    }

    companion object {
        /**
         * "github.com", "git.example.com" from an https or SSH remote; null without one, or when it
         * can't be parsed. Parsed like git itself parses it, so the token goes where the connection goes.
         */
        fun hostOf(url: String?): String? = dev.visualpakku.core.git.GitCli.remoteHost(url)
    }
}