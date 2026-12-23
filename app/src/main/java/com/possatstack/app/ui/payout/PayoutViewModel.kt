package com.possatstack.app.ui.payout

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.store.StoreSettings
import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.dollar.balanceOrNull
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.payout.PayoutConnector
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.payout.PayoutQuote
import com.possatstack.app.wallet.payout.PayoutRoute
import com.possatstack.app.wallet.payout.PayoutSource
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.rate.FiatConversion
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

enum class PayoutStep { ADDRESS, ROUTE, AMOUNT, REVIEW }

enum class PayoutProblem {
    NO_NETWORK,
    NO_RATE,
    NO_FUNDS,
    UNKNOWN_ADDRESS,
    UNSAFE_ADDRESS,
    ROUTE_UNAVAILABLE,
    TOO_SMALL,
    QUOTE_EXPIRED,
    IN_PROGRESS,
    OTHER,
}

data class PayoutFunds(
    val source: PayoutSource,
    val available: DollarAmount,
    val sats: Long,
    val dollarRate: ExchangeRate?,
)

@HiltViewModel
class PayoutViewModel
    @Inject
    constructor(
        private val connector: PayoutConnector,
        private val payouts: PayoutCoordinator,
        private val dollars: StablecoinConnector,
        private val engine: LightningEngine,
        private val rates: ExchangeRateProvider,
        private val settings: StoreSettings,
    ) : ViewModel() {
        data class State(
            val step: PayoutStep = PayoutStep.ADDRESS,
            val isWorking: Boolean = false,
            val problem: PayoutProblem? = null,
            val address: String = "",
            val routes: List<PayoutRoute> = emptyList(),
            val route: PayoutRoute? = null,
            val funds: PayoutFunds? = null,
            val entryCents: Long = 0,
            val quote: PayoutQuote? = null,
            val receivesFiat: FiatAmount? = null,
        ) {
            val entry: DollarAmount
                get() = DollarAmount.ofCents(entryCents)

            val isBelowMinimum: Boolean
                get() = entryCents > 0 && route != null && entry < route.minimum

            val isAboveBalance: Boolean
                get() = funds != null && entry > funds.available

            val canContinue: Boolean
                get() = !isWorking && entryCents > 0 && !isBelowMinimum && !isAboveBalance

            val canTakeAll: Boolean
                get() = !isWorking && funds != null && route != null && funds.available >= route.minimum
        }

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state.asStateFlow()

        private var amountIn = 0L

        fun onRead(text: String) {
            if (text.isBlank() || text.length > MAX_INPUT_LENGTH) {
                _state.update { it.copy(problem = PayoutProblem.UNKNOWN_ADDRESS) }
                return
            }
            work {
                if (payouts.hasPending()) throw WalletError.SendInProgress
                val address = text.trim()
                val all = connector.routes(address)
                val funds = funds()
                val routes = all.filter { funds.source in it.sources }
                if (routes.isEmpty()) throw WalletError.RouteUnavailable
                _state.update {
                    it.copy(step = PayoutStep.ROUTE, address = address, routes = routes, funds = funds, route = null)
                }
            }
        }

        fun choose(route: PayoutRoute) {
            if (route !in state.value.routes) return
            _state.update { it.copy(step = PayoutStep.AMOUNT, route = route, entryCents = 0) }
        }

        fun appendDigit(digit: Int) {
            require(digit in 0..9) { "digit must be 0..9" }
            setEntry(state.value.entryCents * 10 + digit)
        }

        fun backspace() = setEntry(state.value.entryCents / 10)

        fun clearAmount() = setEntry(0)

        fun continueWithAmount() {
            val current = state.value
            val funds = current.funds ?: return
            if (!current.canContinue) return
            work {
                review(
                    when (funds.source) {
                        PayoutSource.DOLLARS -> current.entry.micros
                        PayoutSource.BITCOIN ->
                            FiatConversion.toSats(
                                FiatAmount(current.entryCents, CurrencyCode.USD),
                                funds.dollarRate ?: throw WalletError.RateUnavailable(),
                            ).coerceAtMost(funds.sats)
                    },
                )
            }
        }

        fun takeAll() {
            if (!state.value.canTakeAll) return
            work {
                val funds = funds()
                if (funds.source != state.value.funds?.source) throw WalletError.InsufficientFunds
                _state.update { it.copy(funds = funds) }
                review(if (funds.source == PayoutSource.DOLLARS) funds.available.micros else funds.sats)
            }
        }

        fun refreshQuote() = work { review(amountIn) }

        fun confirm(onStarted: (payoutId: String) -> Unit) {
            val quote = state.value.quote ?: return
            work { onStarted(payouts.pay(quote)) }
        }

        fun dismissProblem() = _state.update { it.copy(problem = null) }

        fun back() {
            _state.update {
                when {
                    it.problem != null -> it.copy(problem = null)
                    it.isWorking -> it
                    it.step == PayoutStep.REVIEW -> it.copy(step = PayoutStep.AMOUNT, quote = null)
                    it.step == PayoutStep.AMOUNT -> it.copy(step = PayoutStep.ROUTE, route = null)
                    else -> State()
                }
            }
        }

        private suspend fun review(amount: Long) {
            val current = state.value
            val route = current.route ?: return
            val funds = current.funds ?: return
            val quote = connector.quote(current.address, route, funds.source, amount)
            amountIn = amount
            _state.update {
                it.copy(
                    step = PayoutStep.REVIEW,
                    quote = quote,
                    receivesFiat = fiatOf(quote.receives, funds.dollarRate),
                )
            }
        }

        private suspend fun funds(): PayoutFunds {
            val kept = dollars.balanceOrNull() ?: DollarAmount.ZERO
            val rate = rateOrNull(CurrencyCode.USD)
            val sats = engine.balanceSats()
            if (kept >= SMALLEST) return PayoutFunds(PayoutSource.DOLLARS, kept, sats, rate)
            if (sats == 0L) throw WalletError.InsufficientFunds
            val price = rate ?: throw WalletError.RateUnavailable()
            val value = DollarAmount.ofCents(FiatConversion.toFiat(sats, price).minorUnits)
            if (value < SMALLEST) throw WalletError.InsufficientFunds
            return PayoutFunds(PayoutSource.BITCOIN, value, sats, price)
        }

        private suspend fun fiatOf(
            amount: DollarAmount,
            dollarRate: ExchangeRate?,
        ): FiatAmount? {
            val rate = rateOrNull(settings.profile.value?.currency ?: CurrencyCode.BRL) ?: return null
            return dollarRate?.let { FiatConversion.toFiat(amount, it, rate) }
        }

        private fun setEntry(cents: Long) {
            _state.update { if (it.isWorking || cents > MAX_ENTRY) it else it.copy(entryCents = cents) }
        }

        private suspend fun rateOrNull(currency: CurrencyCode): ExchangeRate? =
            try {
                rates.rate(currency)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                null
            }

        private fun work(block: suspend () -> Unit) {
            if (state.value.isWorking) return
            _state.update { it.copy(isWorking = true, problem = null) }
            viewModelScope.launch {
                val problem =
                    try {
                        withTimeoutOrNull(START_TIMEOUT_MS) {
                            engine.state.first {
                                it != LightningEngineState.Starting && it != LightningEngineState.Stopped
                            }
                        }
                        if (withTimeoutOrNull(WORK_TIMEOUT_MS) { block() } == null) PayoutProblem.NO_NETWORK else null
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        AppLogger.warning(TAG, "Payout stopped: ${exception.javaClass.simpleName}")
                        exception.toProblem()
                    }
                _state.update { it.copy(isWorking = false, problem = problem) }
            }
        }

        private fun Throwable.toProblem(): PayoutProblem =
            when (this) {
                is WalletError.UnsupportedRequest -> PayoutProblem.UNKNOWN_ADDRESS
                is WalletError.UnsafeAddress -> PayoutProblem.UNSAFE_ADDRESS
                is WalletError.RouteUnavailable -> PayoutProblem.ROUTE_UNAVAILABLE
                is WalletError.AmountOutOfRange -> PayoutProblem.TOO_SMALL
                is WalletError.InsufficientFunds -> PayoutProblem.NO_FUNDS
                is WalletError.QuoteExpired -> PayoutProblem.QUOTE_EXPIRED
                is WalletError.SendInProgress -> PayoutProblem.IN_PROGRESS
                is WalletError.RateUnavailable -> PayoutProblem.NO_RATE
                is WalletError.LightningUnavailable ->
                    when (reason) {
                        LightningUnavailableReason.NO_NETWORK -> PayoutProblem.NO_NETWORK
                        else -> PayoutProblem.OTHER
                    }
                else -> PayoutProblem.OTHER
            }

        private companion object {
            const val TAG = "PayoutViewModel"
            const val MAX_INPUT_LENGTH = 500
            const val MAX_ENTRY = 9_999_999L
            const val START_TIMEOUT_MS = 10_000L
            const val WORK_TIMEOUT_MS = 30_000L
            val SMALLEST = DollarAmount.ofCents(80L)
        }
    }
