package dev.visualpakku.desktop.state

import dev.visualpakku.core.Outcome
import dev.visualpakku.core.PackRepository
import dev.visualpakku.core.library.PackLibrary
import dev.visualpakku.core.model.PackId
import dev.visualpakku.core.model.PackSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.nio.file.Path

sealed interface PackListItem {
    val id: PackId
    data class Loaded(val summary: PackSummary) : PackListItem { override val id get() = summary.id }
    /** Folder was moved/deleted or the pack is unreadable; kept so the user can remove it. */
    data class Broken(override val id: PackId, val reason: String) : PackListItem
}

sealed interface PackListState {
    data object Loading : PackListState
    data class Success(val items: List<PackListItem>) : PackListState
    data class Error(val message: String) : PackListState
}

class PackListViewModel(
    private val repository: PackRepository,
    private val library: PackLibrary,
    private val events: AppEvents,
) : ViewModel() {
    private val _state = MutableStateFlow<PackListState>(PackListState.Loading)
    val state: StateFlow<PackListState> = _state.asStateFlow()

    private val _selected = MutableStateFlow<PackId?>(null)
    val selected: StateFlow<PackId?> = _selected.asStateFlow()

    init {
        reload()
    }

    fun select(id: PackId) {
        _selected.value = id
    }

    fun reload(selectAfter: PackId? = null) {
        scope.launch {
            val ids = runCatching { library.list() }.getOrElse {
                _state.value = PackListState.Error("Pack-Liste konnte nicht geladen werden: ${it.message}")
                return@launch
            }
            val items = ids.map { id ->
                when (val r = repository.loadSummary(id)) {
                    is Outcome.Ok -> PackListItem.Loaded(r.value)
                    is Outcome.Failure -> PackListItem.Broken(id, r.error.message)
                }
            }
            _state.value = PackListState.Success(items)
            _selected.value = selectAfter ?: _selected.value?.takeIf { sel -> items.any { it.id == sel } }
                ?: items.firstOrNull { it is PackListItem.Loaded }?.id
        }
    }

    fun openFolder(dir: Path) {
        scope.launch {
            when (val r = repository.identify(dir)) {
                is Outcome.Failure -> events.toast(r.error.message)
                is Outcome.Ok -> {
                    library.add(r.value)
                    reload(selectAfter = r.value)
                }
            }
        }
    }

    /** Adds a pack that was just created and selects it. */
    fun addCreated(id: PackId) {
        scope.launch {
            library.add(id)
            reload(selectAfter = id)
        }
    }

    fun remove(id: PackId) {
        scope.launch {
            library.remove(id)
            if (_selected.value == id) _selected.value = null
            reload()
            events.toast("Pack aus der Liste entfernt (Dateien bleiben erhalten).")
        }
    }
}
