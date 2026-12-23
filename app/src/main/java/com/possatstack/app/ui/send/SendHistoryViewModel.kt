package com.possatstack.app.ui.send

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.wallet.send.SendCoordinator
import com.possatstack.app.wallet.send.SendRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SendHistoryViewModel
    @Inject
    constructor(sends: SendCoordinator) : ViewModel() {
        data class State(val records: List<SendRecord> = emptyList(), val isLoading: Boolean = true)

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state.asStateFlow()

        init {
            viewModelScope.launch {
                sends.records.collectLatest { known ->
                    val history =
                        try {
                            sends.history()
                        } catch (exception: CancellationException) {
                            throw exception
                        } catch (exception: Exception) {
                            known
                        }
                    _state.value = State(history, isLoading = false)
                }
            }
        }
    }
