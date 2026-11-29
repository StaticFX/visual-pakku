package dev.visualpakku.desktop.state

import dev.visualpakku.core.config.SettingsStore
import dev.visualpakku.core.i18n.tr
import dev.visualpakku.core.update.AvailableUpdate
import dev.visualpakku.core.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.nio.file.Path

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val update: AvailableUpdate) : UpdateState
    data class Downloading(val update: AvailableUpdate, val progress: Float?) : UpdateState
    data class Ready(val update: AvailableUpdate, val file: Path) : UpdateState
    data class Failed(val message: String, val update: AvailableUpdate?) : UpdateState
}

/**
 * Update flow: check GitHub Releases → banner → download with progress (verified) → open the
 * installer and quit. Checks automatically at startup at most once per [interval] if enabled.
 */
class UpdateViewModel(
    private val updater: Updater,
    private val settings: SettingsStore,
    private val downloadDir: Path,
    private val now: () -> Long = System::currentTimeMillis,
    private val interval: Long = 20L * 60 * 60 * 1000,
) : ViewModel() {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** The banner was closed for this session ("Later"); Settings and the footer still show the update. */
    private val _bannerHidden = MutableStateFlow(false)
    val bannerHidden: StateFlow<Boolean> = _bannerHidden.asStateFlow()

    private val _autoCheck = MutableStateFlow(settings.read().checkUpdates)
    val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    private var job: Job? = null

    fun checkOnStartup() {
        val s = settings.read()
        if (!s.checkUpdates) return
        val last = s.lastUpdateCheck
        if (last != null && now() - last < interval) return
        check(manual = false)
    }

    /** Manual checks also show a skipped version again. */
    fun check(manual: Boolean = true) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Checking
        if (manual) _bannerHidden.value = false
        job = scope.launch {
            _state.value = try {
                val update = updater.check()
                settings.write(settings.read().copy(lastUpdateCheck = now()))
                when {
                    update == null -> UpdateState.UpToDate
                    !manual && update.version == settings.read().skippedUpdate -> UpdateState.Idle
                    else -> UpdateState.Available(update)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // a failed background check stays silent; a manual one says why
                if (manual) UpdateState.Failed(e.message ?: tr("Update check failed", "Update-Prüfung fehlgeschlagen"), null) else UpdateState.Idle
            }
        }
    }

    fun download() {
        val update = when (val s = _state.value) {
            is UpdateState.Available -> s.update
            is UpdateState.Failed -> s.update ?: return
            else -> return
        }
        val asset = update.asset ?: return
        _state.value = UpdateState.Downloading(update, 0f)
        job = scope.launch {
            _state.value = try {
                val file = updater.download(asset, downloadDir) { done, total ->
                    _state.value = UpdateState.Downloading(update, if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null)
                }
                UpdateState.Ready(update, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: tr("Download failed", "Download fehlgeschlagen"), update)
            }
        }
    }

    fun cancelDownload() {
        val s = _state.value as? UpdateState.Downloading ?: return
        job?.cancel()
        _state.value = UpdateState.Available(s.update)
    }

    /** Opens the installer, then [quit]s so the installer can replace the app. */
    /** How this copy was installed; DEV (from source) can't update itself. */
    val installKind: dev.visualpakku.core.update.InstallKind = dev.visualpakku.core.update.InstallKind.current()
    val canInstall: Boolean get() = installKind != dev.visualpakku.core.update.InstallKind.DEV

    /**
     * Installs the downloaded update: a helper replaces the app once it has quit and starts the new
     * version ([quit] is called), or, where that needs admin rights (deb/rpm), the package is opened.
     */
    fun install(quit: () -> Unit) {
        val s = _state.value as? UpdateState.Ready ?: return
        try {
            when (updater.install(s.file, installKind)) {
                Updater.InstallResult.RESTARTING -> quit()
                Updater.InstallResult.OPENED -> Unit
            }
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.message ?: tr("Couldn't install the update", "Update konnte nicht installiert werden"), s.update)
        }
    }

    /** One click: download (if needed), then wait for "Restart". */
    fun start() {
        when (_state.value) {
            is UpdateState.Available, is UpdateState.Failed -> download()
            else -> Unit
        }
    }

    fun later() { _bannerHidden.value = true }

    fun skip() {
        val update = (state.value as? UpdateState.Available)?.update ?: return
        scope.launch { settings.write(settings.read().copy(skippedUpdate = update.version)) }
        _bannerHidden.value = true
        _state.value = UpdateState.Idle
    }

    fun setAutoCheck(on: Boolean) {
        _autoCheck.value = on
        scope.launch { settings.write(settings.read().copy(checkUpdates = on)) }
    }

    /** The update shown in the banner/footer, if any. */
    val pending: AvailableUpdate?
        get() = when (val s = _state.value) {
            is UpdateState.Available -> s.update
            is UpdateState.Downloading -> s.update
            is UpdateState.Ready -> s.update
            is UpdateState.Failed -> s.update
            else -> null
        }
}
