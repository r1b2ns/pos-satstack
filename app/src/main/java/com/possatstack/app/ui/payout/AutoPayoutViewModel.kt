package com.possatstack.app.ui.payout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.payout.AutoPayoutPause
import com.possatstack.app.wallet.payout.AutoPayoutRule
import com.possatstack.app.wallet.payout.AutoPayouts
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.payout.PayoutDestination
import com.possatstack.app.wallet.payout.pauseReason
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AutoPayoutViewModel
    @Inject
    constructor(
        private val autoPayouts: AutoPayouts,
        private val payouts: PayoutCoordinator,
    ) : ViewModel() {
        data class State(
            val isLoading: Boolean = true,
            val isWorking: Boolean = false,
            val hasFailed: Boolean = false,
            val rule: AutoPayoutRule? = null,
            val pause: AutoPayoutPause? = null,
            val isCostTooHigh: Boolean = false,
            val destinations: List<PayoutDestination> = emptyList(),
            val destination: PayoutDestination? = null,
            val threshold: DollarAmount = THRESHOLDS.first(),
        ) {
            val canTurnOn: Boolean
                get() = !isWorking && rule == null && destination != null
        }

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state.asStateFlow()

        init {
            viewModelScope.launch {
                attempt {
                    autoPayouts.load()
                    val destinations = autoPayouts.destinations()
                    _state.update { it.copy(destinations = destinations, destination = destinations.singleOrNull()) }
                }
                combine(autoPayouts.rule, payouts.records, autoPayouts.isCostTooHigh) { rule, records, isCostTooHigh ->
                    Triple(rule, rule?.pauseReason(records), isCostTooHigh)
                }.collect { (rule, pause, isCostTooHigh) ->
                    _state.update {
                        it.copy(isLoading = false, rule = rule, pause = pause, isCostTooHigh = isCostTooHigh)
                    }
                }
            }
        }

        fun chooseDestination(destination: PayoutDestination) = _state.update { it.copy(destination = destination) }

        fun chooseThreshold(threshold: DollarAmount) = _state.update { it.copy(threshold = threshold) }

        fun turnOn() {
            val current = state.value
            val destination = current.destination ?: return
            if (!current.canTurnOn) return
            work { autoPayouts.turnOn(destination, current.threshold) }
        }

        fun turnOff() = work { autoPayouts.turnOff() }

        private fun work(block: suspend () -> Unit) {
            if (state.value.isWorking) return
            _state.update { it.copy(isWorking = true, hasFailed = false) }
            viewModelScope.launch {
                attempt(block)
                _state.update { it.copy(isWorking = false) }
            }
        }

        private suspend fun attempt(block: suspend () -> Unit) {
            try {
                block()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                AppLogger.warning(TAG, "Automatic withdrawal not changed: ${exception.javaClass.simpleName}")
                _state.update { it.copy(hasFailed = true) }
            }
        }

        companion object {
            private const val TAG = "AutoPayoutViewModel"
            val THRESHOLDS = listOf(2_000L, 5_000L, 10_000L).map(DollarAmount::ofCents)
        }
    }
