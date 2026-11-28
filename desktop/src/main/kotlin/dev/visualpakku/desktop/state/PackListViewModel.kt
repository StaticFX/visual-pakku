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
    val lastOpened: Long?
    data class Loaded(val summary: PackSummary, override val lastOpened: Long? = null) : PackListItem { override val id get() = summary.id }
    /** Folder was moved/deleted or the pack is unreadable; kept so the user can remove it. */
    data class Broken(override val id: PackId, val reason: String, override val lastOpened: Long? = null) : PackListItem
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

    fun select(id: PackId?) {
        _selected.value = id
        if (id != null) scope.launch { library.touch(id); reloadQuietly() }
    }

    /** Refresh the list (e.g. order by last opened) without touching the selection. */
    private suspend fun reloadQuietly() {
        val entries = library.entries()
        val current = (_state.value as? PackListState.Success)?.items.orEmpty().associateBy { it.id }
        _state.value = PackListState.Success(entries.mapNotNull { e ->
            when (val item = current[e.id]) {
                is PackListItem.Loaded -> item.copy(lastOpened = e.lastOpened)
                is PackListItem.Broken -> item.copy(lastOpened = e.lastOpened)
                null -> null
            }
        })
    }

    fun reload(selectAfter: PackId? = null) {
        scope.launch {
            val entries = runCatching { library.entries() }.getOrElse {
                _state.value = PackListState.Error(dev.visualpakku.desktop.i18n.tr("Could not load your packs: ", "Packs konnten nicht geladen werden: ") + it.message)
                return@launch
            }
            val items = entries.map { e ->
                when (val r = repository.loadSummary(e.id)) {
                    is Outcome.Ok -> PackListItem.Loaded(r.value, e.lastOpened)
                    is Outcome.Failure -> PackListItem.Broken(e.id, r.error.message, e.lastOpened)
                }
            }
            _state.value = PackListState.Success(items)
            // The home screen is the start page: only select a pack when asked to.
            _selected.value = selectAfter ?: _selected.value?.takeIf { sel -> items.any { it.id == sel } }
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

    /** Adds several freshly created packs without opening one (e.g. after the first-run import). */
    fun addAll(ids: List<PackId>) {
        scope.launch {
            ids.forEach { library.add(it) }
            reload()
        }
    }

    fun remove(id: PackId) {
        scope.launch {
            library.remove(id)
            if (_selected.value == id) _selected.value = null
            reload()
            events.toast(dev.visualpakku.desktop.i18n.tr("Pack removed from the list (files are kept).", "Pack aus der Liste entfernt (Dateien bleiben erhalten)."))
        }
    }
}
