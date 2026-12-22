package com.possatstack.app.ui.charge

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.store.StoreSettings
import com.possatstack.app.wallet.payment.Charge
import com.possatstack.app.wallet.payment.ChargeStatus
import com.possatstack.app.wallet.payment.PaymentOrchestrator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ChargePaidViewModel internal constructor(
    orchestrator: PaymentOrchestrator,
    settings: StoreSettings,
    chargeId: String,
) : ViewModel() {
    @Inject
    constructor(
        orchestrator: PaymentOrchestrator,
        settings: StoreSettings,
        savedStateHandle: SavedStateHandle,
    ) : this(orchestrator, settings, savedStateHandle.toRoute<AppDestination.ChargePaid>().chargeId)

    data class State(
        val charge: Charge?,
        val storeName: String?,
        val paidAtEpochMs: Long? = null,
    )

    private val _state =
        MutableStateFlow(State(orchestrator.getCharge(chargeId), settings.profile.value?.name))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            orchestrator.chargeStatus(chargeId).filterIsInstance<ChargeStatus.Paid>().collect { paid ->
                _state.update { it.copy(paidAtEpochMs = paid.atEpochMs) }
            }
        }
    }
}
