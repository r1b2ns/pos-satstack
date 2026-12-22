package com.possatstack.app.ui.charge

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.wallet.OnChainWalletEngine
import com.possatstack.app.wallet.WalletNetwork
import com.possatstack.app.wallet.payment.Charge
import com.possatstack.app.wallet.payment.ChargeStatus
import com.possatstack.app.wallet.payment.PaymentOrchestrator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Observes a single charge: renders its payload (address + BIP21 URI)
 * and listens to [PaymentOrchestrator.chargeStatus] for status updates.
 *
 * Invoked by navigation, so the charge id comes from the typed route.
 */
@HiltViewModel
class ChargeDetailsViewModel internal constructor(
    private val orchestrator: PaymentOrchestrator,
    private val walletEngine: OnChainWalletEngine,
    private val chargeCreator: ChargeCreator,
    private val chargeId: String,
    private val now: () -> Long,
) : ViewModel() {
    @Inject
    constructor(
        orchestrator: PaymentOrchestrator,
        walletEngine: OnChainWalletEngine,
        chargeCreator: ChargeCreator,
        savedStateHandle: SavedStateHandle,
    ) : this(
        orchestrator = orchestrator,
        walletEngine = walletEngine,
        chargeCreator = chargeCreator,
        chargeId = savedStateHandle.toRoute<AppDestination.ChargeDetails>().chargeId,
        now = System::currentTimeMillis,
    )

    data class State(
        val charge: Charge? = null,
        val status: ChargeStatus = ChargeStatus.Pending,
        val network: WalletNetwork? = null,
        val isRefreshing: Boolean = false,
        val remainingMs: Long? = null,
        val isRetrying: Boolean = false,
        val problem: ChargeProblem? = null,
    )

    private val _state = MutableStateFlow(State(charge = orchestrator.getCharge(chargeId)))
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val network = runCatching { walletEngine.getNetwork() }.getOrNull()
            _state.update { it.copy(network = network) }
        }
        viewModelScope.launch {
            orchestrator.chargeStatus(chargeId).collectLatest { status ->
                _state.update { it.copy(status = status) }
                if (status is ChargeStatus.Pending) countDown()
            }
        }
    }

    fun cancel() {
        viewModelScope.launch { orchestrator.cancelCharge(chargeId) }
    }

    fun refresh() {
        if (_state.value.isRefreshing) return
        viewModelScope.launch {
            _state.update { it.copy(isRefreshing = true) }
            try {
                orchestrator.refreshCharge(chargeId)
            } finally {
                _state.update { it.copy(isRefreshing = false) }
            }
        }
    }

    fun retry(onCreated: (chargeId: String) -> Unit) {
        val charge = state.value.charge ?: return
        val amount = charge.fiatAmount ?: return
        if (state.value.isRetrying) return
        _state.update { it.copy(isRetrying = true, problem = null) }
        viewModelScope.launch {
            val result = chargeCreator.create(amount, charge.memo)
            _state.update {
                it.copy(isRetrying = false, problem = (result as? ChargeResult.Failed)?.problem)
            }
            if (result is ChargeResult.Created) onCreated(result.charge.id)
        }
    }

    private suspend fun countDown() {
        val expiresAt = state.value.charge?.expiresAtEpochMs ?: return
        while (true) {
            val remaining = (expiresAt - now()).coerceAtLeast(0)
            _state.update { it.copy(remainingMs = remaining) }
            if (remaining == 0L) return
            delay(TICK_MS)
        }
    }

    private companion object {
        const val TICK_MS = 1_000L
    }
}
