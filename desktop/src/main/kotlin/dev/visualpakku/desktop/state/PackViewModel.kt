package dev.visualpakku.desktop.state

import dev.visualpakku.core.MetadataService
import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackEditor
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.model.AvailableUpdate
import dev.visualpakku.core.model.PackDetails
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.ProjectEntry
import dev.visualpakku.core.model.ProjectKind
import dev.visualpakku.core.model.ProjectMeta
import dev.visualpakku.core.model.RemovalPlan
import dev.visualpakku.core.model.Side
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.nio.file.Path

sealed interface PackState {
    data object NoSelection : PackState
    data class Loading(val id: PackId) : PackState
    data class Success(val details: PackDetails) : PackState
    data class Error(val id: PackId, val message: String) : PackState
}

sealed interface UpdatesState {
    data object NotChecked : UpdatesState
    data object Checking : UpdatesState
    data class Checked(val available: Map<String, AvailableUpdate>) : UpdatesState
}

sealed interface PackDialog {
    data class ConfirmRemoval(val plan: RemovalPlan) : PackDialog
}

class PackViewModel(
    private val repository: PackRepository,
    private val editor: PackEditor,
    private val metadata: MetadataService,
    private val events: AppEvents,
    private val operations: Operations,
    /** Called after changes that affect the sidebar (name, version). */
    private val onSummaryChanged: () -> Unit,
) : ViewModel() {
    private val _state = MutableStateFlow<PackState>(PackState.NoSelection)
    val state: StateFlow<PackState> = _state.asStateFlow()

    private val _updates = MutableStateFlow<UpdatesState>(UpdatesState.NotChecked)
    val updates: StateFlow<UpdatesState> = _updates.asStateFlow()

    private val _dialog = MutableStateFlow<PackDialog?>(null)
    val dialog: StateFlow<PackDialog?> = _dialog.asStateFlow()

    /** Projects with a write in flight, so their controls can be disabled. */
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    /** Icons and version numbers by project id; filled in after the pack is shown. */
    private val _meta = MutableStateFlow<Map<String, ProjectMeta>>(emptyMap())
    val meta: StateFlow<Map<String, ProjectMeta>> = _meta.asStateFlow()

    private var currentId: PackId? = null
    private var loadJob: Job? = null

    fun show(id: PackId?) {
        if (id == currentId && _state.value !is PackState.Error) return
        currentId = id
        _updates.value = UpdatesState.NotChecked
        _dialog.value = null
        _meta.value = emptyMap()
        load(showSpinner = true)
    }

    fun refresh() = load(showSpinner = _state.value !is PackState.Success)

    private fun load(showSpinner: Boolean) {
        loadJob?.cancel()
        val id = currentId ?: run { _state.value = PackState.NoSelection; return }
        if (showSpinner) _state.value = PackState.Loading(id)
        loadJob = scope.launch {
            when (val r = repository.loadDetails(id)) {
                is Outcome.Ok -> {
                    _state.value = PackState.Success(r.value)
                    val meta = metadata.metadata(r.value.projects)
                    if (id == currentId) _meta.update { it + meta }
                }
                is Outcome.Failure -> _state.value = PackState.Error(id, r.error.message)
            }
        }
    }

    // -- EDITING --

    fun setSide(entry: ProjectEntry, side: Side) =
        mutate("${entry.name}: Seite ändern", setOf(entry.id)) { editor.setSide(it, entry.id, side) }

    fun requestRemoval(entry: ProjectEntry) {
        val id = currentId ?: return
        scope.launch {
            when (val r = editor.planRemoval(id, entry.id)) {
                is Outcome.Ok -> _dialog.value = PackDialog.ConfirmRemoval(r.value)
                is Outcome.Failure -> events.toast(r.error.message)
            }
        }
    }

    fun dismissDialog() { _dialog.value = null }

    fun confirmRemoval(ids: Set<String>) {
        _dialog.value = null
        mutate(if (ids.size == 1) "Entferne Projekt" else "Entferne ${ids.size} Projekte", ids) { editor.remove(it, ids) }
        _updates.update { s -> if (s is UpdatesState.Checked) s.copy(available = s.available - ids) else s }
    }

    fun checkUpdates() {
        val id = currentId ?: return
        if (_updates.value == UpdatesState.Checking) return
        _updates.value = UpdatesState.Checking
        scope.launch {
            val result = operations.track("Suche nach Updates") {
                editor.checkUpdates(id) { warning -> events.toast(warning) }
            }
            if (id != currentId) return@launch
            when (result) {
                is Outcome.Ok -> {
                    _updates.value = UpdatesState.Checked(result.value.associateBy { it.projectId })
                    if (result.value.isEmpty()) events.toast("Alles aktuell.")
                }
                is Outcome.Failure -> {
                    _updates.value = UpdatesState.NotChecked
                    events.toast(result.error.message)
                }
            }
        }
    }

    fun applyUpdates(ids: Set<String>) {
        mutate(if (ids.size == 1) "Aktualisiere" else "Aktualisiere ${ids.size} Projekte", ids, onOk = {
            _updates.update { s -> if (s is UpdatesState.Checked) s.copy(available = s.available - ids) else s }
        }) { editor.applyUpdates(it, ids) }
    }

    fun addLocalFile(file: Path, kind: ProjectKind, side: Side) =
        mutate("Füge ${file.fileName} hinzu", emptySet(), onOk = { events.toast("${file.fileName} hinzugefügt.") }) {
            editor.addLocalFile(it, file, kind, side)
        }

    fun updateInfo(name: String, version: String, author: String) =
        mutate("Speichere Pack-Infos", emptySet(), onOk = { events.toast("Gespeichert."); onSummaryChanged() }) {
            editor.updatePackInfo(it, name, version, author)
        }

    private fun mutate(
        label: String,
        projectIds: Set<String>,
        onOk: () -> Unit = {},
        action: suspend (PackId) -> Outcome<*>,
    ) {
        val id = currentId ?: return
        _busy.update { it + projectIds }
        scope.launch {
            try {
                when (val r = operations.track(label) { action(id) }) {
                    is Outcome.Ok -> onOk()
                    is Outcome.Failure -> events.toast(r.error.message)
                }
                if (id == currentId) load(showSpinner = false)
            } finally {
                _busy.update { it - projectIds }
            }
        }
    }
}
