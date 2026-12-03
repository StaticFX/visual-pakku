package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.base.BaseModpack
import dev.visualpakku.core.base.BaseUpdate
import dev.visualpakku.core.base.BaseUpdater
import dev.visualpakku.core.changes.Change
import dev.visualpakku.core.importing.ModpackVersion
import dev.visualpakku.core.model.PackId
import dev.visualpakku.desktop.i18n.tr
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BaseUpdateState(
    /** 0 version, 1 changes. */
    val step: Int = 0,
    val versions: List<ModpackVersion>,
    val version: ModpackVersion,
    /** Downloading and comparing; [progress] 0..1 while downloading. */
    val preparing: Boolean = false,
    val progress: Float? = null,
    val update: BaseUpdate? = null,
    /** Items whose modpack side is taken. */
    val accepted: Set<String> = emptySet(),
    val error: String? = null,
)

/**
 * "Update <modpack>": pick the version, see what it changes against the pack (three-way: what only
 * the modpack changed is ticked, what the user changed too is left to them), then it goes into the
 * planned changes as one item and is reviewed like everything else.
 */
class BaseUpdateViewModel(
    val pack: PackId,
    val base: BaseModpack,
    versions: List<ModpackVersion>,
    private val updater: BaseUpdater,
    private val operations: Operations,
    /** Puts the update into the planned changes and opens the review. */
    private val onStage: (Change.UpdateBase) -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow(BaseUpdateState(versions = versions, version = versions.first()))
    val state: StateFlow<BaseUpdateState> = _state.asStateFlow()
    private var job: Job? = null

    fun pick(v: ModpackVersion) = _state.update { if (it.preparing) it else it.copy(version = v, update = null, error = null) }

    fun back() = _state.update { if (it.preparing) it else it.copy(step = 0) }

    /** Downloads the chosen version and compares it with the pack. */
    fun prepare() {
        val s = _state.value
        if (s.preparing) return
        s.update?.takeIf { it.version.id == s.version.id }?.let { _state.update { it.copy(step = 1) }; return }
        _state.update { it.copy(step = 1, preparing = true, progress = 0f, error = null) }
        job = scope.launch {
            val r = operations.track(tr("Preparing ${base.name} ${s.version.versionNumber}", "Bereite ${base.name} ${s.version.versionNumber} vor")) {
                updater.prepare(pack, s.version) { done, total -> if (total > 0) _state.update { it.copy(progress = done.toFloat() / total) } }
            }
            _state.update {
                when (r) {
                    is Outcome.Ok -> it.copy(preparing = false, progress = null, update = r.value, accepted = r.value.plan.defaultKeys)
                    is Outcome.Failure -> it.copy(preparing = false, progress = null, error = r.error.message)
                }
            }
        }
    }

    fun toggle(key: String) = _state.update { it.copy(accepted = if (key in it.accepted) it.accepted - key else it.accepted + key) }

    /** Takes or leaves every item in [keys] (a group). */
    fun setAll(keys: Collection<String>, on: Boolean) = _state.update { it.copy(accepted = if (on) it.accepted + keys else it.accepted - keys.toSet()) }

    fun stage() {
        val s = _state.value
        val u = s.update ?: return
        onStage(Change.UpdateBase(
            modpack = base.name, fromVersion = base.versionNumber, versionNumber = u.version.versionNumber, versionId = u.version.id,
            archive = u.archive.toString(), accepted = s.accepted, files = updater.touchedFiles(s.accepted),
        ))
    }

    override fun dispose() { job?.cancel(); super.dispose() }
}
