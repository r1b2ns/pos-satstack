package com.possatstack.app.ui.payout

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.payout.PayoutRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PayoutDetailViewModel internal constructor(
    payouts: PayoutCoordinator,
    payoutId: String,
) : ViewModel() {
    @Inject
    constructor(
        payouts: PayoutCoordinator,
        savedStateHandle: SavedStateHandle,
    ) : this(payouts, savedStateHandle.toRoute<AppDestination.PayoutDetail>().payoutId)

    data class State(val record: PayoutRecord? = null, val isLoading: Boolean = true)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { payouts.history() }
            payouts.records.collect { records ->
                _state.value = State(records.firstOrNull { it.id == payoutId }, isLoading = false)
            }
        }
    }
}
