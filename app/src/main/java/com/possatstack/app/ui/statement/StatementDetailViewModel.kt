package com.possatstack.app.ui.statement

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.statement.StatementEntry
import com.possatstack.app.statement.StatementRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class StatementDetailViewModel internal constructor(
    private val repository: StatementRepository,
    private val entryId: String,
) : ViewModel() {
    @Inject
    constructor(
        repository: StatementRepository,
        savedStateHandle: SavedStateHandle,
    ) : this(repository, savedStateHandle.toRoute<AppDestination.StatementDetail>().entryId)

    data class State(val entry: StatementEntry? = null, val isLoading: Boolean = true)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            load()
            repository.changes.collect { load() }
        }
    }

    private suspend fun load() {
        try {
            val entry = repository.entry(entryId)
            _state.update { State(entry ?: it.entry, isLoading = false) }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            _state.update { it.copy(isLoading = false) }
        }
    }
}
