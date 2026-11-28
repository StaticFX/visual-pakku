package dev.modmanager.desktop.state

import dev.modmanager.core.Outcome
import dev.modmanager.core.PackRepository
import dev.modmanager.core.model.PackDetails
import dev.modmanager.core.model.PackId
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface PackState {
    data object NoSelection : PackState
    data class Loading(val id: PackId) : PackState
    data class Success(val details: PackDetails) : PackState
    data class Error(val id: PackId, val message: String) : PackState
}

class PackViewModel(private val repository: PackRepository) : ViewModel() {
    private val _state = MutableStateFlow<PackState>(PackState.NoSelection)
    val state: StateFlow<PackState> = _state.asStateFlow()
    private var loadJob: Job? = null

    fun show(id: PackId?) {
        loadJob?.cancel()
        if (id == null) {
            _state.value = PackState.NoSelection
            return
        }
        _state.value = PackState.Loading(id)
        loadJob = scope.launch {
            _state.value = when (val r = repository.loadDetails(id)) {
                is Outcome.Ok -> PackState.Success(r.value)
                is Outcome.Failure -> PackState.Error(id, r.error.message)
            }
        }
    }

    fun refresh() {
        when (val s = _state.value) {
            is PackState.Success -> show(s.details.summary.id)
            is PackState.Error -> show(s.id)
            else -> Unit
        }
    }
}
