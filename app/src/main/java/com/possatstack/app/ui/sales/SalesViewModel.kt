package com.possatstack.app.ui.sales

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.sales.LightningBalance
import com.possatstack.app.sales.SalesDay
import com.possatstack.app.sales.SalesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SalesViewModel
    @Inject
    constructor(
        private val repository: SalesRepository,
    ) : ViewModel() {
        data class State(
            val balance: LightningBalance? = null,
            val day: SalesDay? = null,
            val isUnavailable: Boolean = false,
            val isDollarFailing: Boolean = false,
        )

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state.asStateFlow()

        private var refreshJob: Job? = null

        init {
            viewModelScope.launch { repository.changes.collect { refresh() } }
        }

        fun refresh() {
            refreshJob?.cancel()
            refreshJob =
                viewModelScope.launch {
                    try {
                        val balance = repository.balance()
                        val day = repository.today()
                        _state.value = State(balance, day, isDollarFailing = repository.isDollarFailing)
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        _state.update { it.copy(isUnavailable = !repository.isStarting) }
                    }
                }
        }
    }
