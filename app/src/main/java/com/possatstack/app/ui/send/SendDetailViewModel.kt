package com.possatstack.app.ui.send

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.send.SendCoordinator
import com.possatstack.app.wallet.send.SendRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SendDetailViewModel internal constructor(
    private val sends: SendCoordinator,
    private val sendId: String,
    private val now: () -> Long,
) : ViewModel() {
    @Inject
    constructor(
        sends: SendCoordinator,
        savedStateHandle: SavedStateHandle,
    ) : this(sends, savedStateHandle.toRoute<AppDestination.SendDetail>().sendId, System::currentTimeMillis)

    data class State(
        val record: SendRecord? = null,
        val isLoading: Boolean = true,
        val isSlow: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val found = sends.records.value.firstOrNull { it.id == sendId } ?: findInHistory()
            _state.value = State(record = found, isLoading = false)
            if (found == null) return@launch
            launch { warnWhenSlow(found) }
            sends.records.collect { records ->
                records.firstOrNull { it.id == sendId }?.let { record -> _state.update { it.copy(record = record) } }
            }
        }
    }

    private suspend fun findInHistory(): SendRecord? =
        runCatching { sends.history() }.getOrNull()?.firstOrNull { it.id == sendId }

    private suspend fun warnWhenSlow(record: SendRecord) {
        if (record.status != SendStatus.PENDING) return
        delay((record.createdAtEpochMs + SLOW_AFTER_MS - now()).coerceIn(0, SLOW_AFTER_MS))
        _state.update { it.copy(isSlow = true) }
    }

    private companion object {
        const val SLOW_AFTER_MS = 30_000L
    }
}
