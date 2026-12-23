package com.possatstack.app.ui.statement

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.statement.EntryStatus
import com.possatstack.app.statement.EntryType
import com.possatstack.app.statement.Statement
import com.possatstack.app.statement.StatementEntry
import com.possatstack.app.statement.StatementPeriod
import com.possatstack.app.statement.StatementRepository
import com.possatstack.app.util.AppLogger
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class StatementFilter(val types: Set<EntryType>) {
    ALL(EntryType.entries.toSet()),
    SALES(setOf(EntryType.SALE, EntryType.RECEIPT)),
    SENDS(setOf(EntryType.SEND, EntryType.REFUND)),
    CONVERSIONS(setOf(EntryType.CONVERSION, EntryType.CONVERSION_RETURNED)),
    PAYOUTS(setOf(EntryType.PAYOUT)),
}

@HiltViewModel
class StatementViewModel
    @Inject
    constructor(private val repository: StatementRepository) : ViewModel() {
        data class State(
            val period: StatementPeriod = StatementPeriod.MONTH,
            val filter: StatementFilter = StatementFilter.ALL,
            val statement: Statement? = null,
            val isUnavailable: Boolean = false,
        ) {
            private val entries: List<StatementEntry>
                get() = statement?.entries.orEmpty().filter { it.type in filter.types }

            val waiting: List<StatementEntry>
                get() = entries.filter { it.status == EntryStatus.PENDING || it.status == EntryStatus.UNCONFIRMED }

            val settled: List<StatementEntry>
                get() = entries - waiting.toSet()
        }

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state.asStateFlow()

        private var refreshJob: Job? = null

        init {
            viewModelScope.launch { repository.changes.collect { refresh() } }
        }

        fun choosePeriod(period: StatementPeriod) {
            if (period == state.value.period) return
            _state.update { it.copy(period = period, statement = null) }
            refresh()
        }

        fun chooseFilter(filter: StatementFilter) = _state.update { it.copy(filter = filter) }

        fun refresh() {
            refreshJob?.cancel()
            refreshJob =
                viewModelScope.launch {
                    try {
                        val statement = repository.load(state.value.period)
                        _state.update { it.copy(statement = statement, isUnavailable = false) }
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        AppLogger.warning(TAG, "Could not load the statement: ${exception.javaClass.simpleName}")
                        _state.update { it.copy(isUnavailable = !repository.isStarting) }
                    }
                }
        }

        private companion object {
            const val TAG = "StatementViewModel"
        }
    }
