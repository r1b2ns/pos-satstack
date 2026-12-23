package com.possatstack.app.ui.dollar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.store.StoreSettings
import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.dollar.ActivationQuote
import com.possatstack.app.wallet.dollar.DeactivationQuote
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.dollar.isOn
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.rate.FiatConversion
import com.possatstack.app.wallet.send.SendCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class DollarProblem { OFFLINE, SEND_IN_PROGRESS, NOT_CHANGED }

@HiltViewModel
class DollarViewModel
    @Inject
    constructor(
        private val connector: StablecoinConnector,
        private val engine: LightningEngine,
        private val rates: ExchangeRateProvider,
        private val sends: SendCoordinator,
        private val payouts: PayoutCoordinator,
        private val settings: StoreSettings,
    ) : ViewModel() {
        data class State(
            val status: DollarState,
            val isBackupConfirmed: Boolean,
            val isLoading: Boolean = true,
            val isWorking: Boolean = false,
            val problem: DollarProblem? = null,
            val dollars: DollarAmount = DollarAmount.ZERO,
            val dollarsFiat: FiatAmount? = null,
            val waitingSats: Long = 0,
            val minimumSats: Long = 0,
            val minimumFiat: FiatAmount? = null,
            val activation: ActivationQuote? = null,
            val deactivation: DeactivationQuote? = null,
        ) {
            val canTurnOn: Boolean
                get() =
                    status is DollarState.Available && !status.isOn && isBackupConfirmed && activation != null &&
                        !isWorking

            val isConverting: Boolean
                get() = status.isOn && minimumSats > 0 && waitingSats >= minimumSats
        }

        private val _state = MutableStateFlow(State(connector.state.value, settings.isBackupConfirmed.value))
        val state: StateFlow<State> = _state.asStateFlow()

        private var loadJob: Job? = null

        init {
            viewModelScope.launch {
                connector.state.collect { status ->
                    _state.update { it.copy(status = status, deactivation = null) }
                    refresh()
                }
            }
            viewModelScope.launch {
                settings.isBackupConfirmed.collect { confirmed ->
                    _state.update { it.copy(isBackupConfirmed = confirmed) }
                }
            }
            viewModelScope.launch {
                engine.events.filter { it !is LightningEvent.PaymentDetected }.collect { refresh() }
            }
        }

        fun refresh() {
            loadJob?.cancel()
            loadJob =
                viewModelScope.launch {
                    val isLoaded = attempt(DollarProblem.OFFLINE) { load() }
                    _state.update {
                        it.copy(
                            isLoading = false,
                            problem = if (isLoaded && it.problem == DollarProblem.OFFLINE) null else it.problem,
                        )
                    }
                }
        }

        fun askToTurnOff() =
            work(DollarProblem.OFFLINE) {
                val quote = connector.quoteDeactivation()
                _state.update { it.copy(deactivation = quote) }
            }

        fun keepOn() = _state.update { it.copy(deactivation = null, problem = null) }

        fun confirm() {
            val current = state.value
            val isTurningOff = current.status.isOn && current.deactivation != null
            if (!isTurningOff && !current.canTurnOn) return
            work(DollarProblem.NOT_CHANGED) {
                if (sends.hasPending() || payouts.hasPending()) {
                    _state.update { it.copy(problem = DollarProblem.SEND_IN_PROGRESS) }
                } else if (isTurningOff) {
                    connector.deactivate()
                } else {
                    connector.activate()
                }
            }
        }

        private suspend fun load() {
            if (connector.state.value is DollarState.Unavailable) return
            val dollars = connector.balance()
            val activation = if (connector.state.value.isOn) null else connector.quoteActivation()
            val minimumSats = activation?.minimumSats ?: connector.minimums().sats
            val waitingSats = activation?.balanceSats ?: engine.balanceSats()
            val rate = rateOrNull(settings.profile.value?.currency ?: CurrencyCode.BRL)
            val dollarRate = rateOrNull(CurrencyCode.USD)
            _state.update {
                it.copy(
                    dollars = dollars,
                    dollarsFiat =
                        if (rate == null || dollarRate == null) {
                            null
                        } else {
                            FiatConversion.toFiat(dollars, dollarRate, rate)
                        },
                    waitingSats = waitingSats,
                    minimumSats = minimumSats,
                    minimumFiat = rate?.let { current -> FiatConversion.toFiat(minimumSats, current) },
                    activation = activation,
                )
            }
        }

        private suspend fun rateOrNull(currency: CurrencyCode): ExchangeRate? =
            try {
                rates.rate(currency)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                null
            }

        private fun work(
            problem: DollarProblem,
            block: suspend () -> Unit,
        ) {
            if (state.value.isWorking) return
            _state.update { it.copy(isWorking = true, problem = null) }
            viewModelScope.launch {
                attempt(problem, block)
                _state.update { it.copy(isWorking = false) }
            }
        }

        private suspend fun attempt(
            problem: DollarProblem,
            block: suspend () -> Unit,
        ): Boolean =
            try {
                block()
                true
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                AppLogger.warning(TAG, "Dollar action stopped: ${exception.javaClass.simpleName}")
                _state.update { it.copy(problem = problem) }
                false
            }

        private companion object {
            const val TAG = "DollarViewModel"
        }
    }
