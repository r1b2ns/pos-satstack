package com.possatstack.app.ui.send

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.StoreSettings
import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.dollar.spendable
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.lightning.SendQuote
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.lightning.UnsupportedKind
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.rate.FiatConversion
import com.possatstack.app.wallet.send.SendCoordinator
import com.possatstack.app.wallet.send.SendDetails
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.RoundingMode
import javax.inject.Inject

enum class SendStep { READ, AMOUNT, REVIEW }

enum class SendProblem {
    NO_NETWORK,
    STARTING,
    NO_WALLET,
    NO_RATE,
    UNKNOWN_CODE,
    ON_CHAIN,
    SPARK,
    BOLT12,
    EXPIRED,
    WRONG_NETWORK,
    OWN_INVOICE,
    ALREADY_PAID,
    IN_PROGRESS,
    AMOUNT_OUT_OF_RANGE,
    RECIPIENT_UNAVAILABLE,
    REFUND_TOO_HIGH,
    NO_FUNDS,
    OTHER,
}

data class SendReview(
    val quote: SendQuote,
    val recipient: String?,
    val domain: String?,
    val description: String?,
    val amountFiat: FiatAmount?,
    val feeFiat: FiatAmount?,
    val totalFiat: FiatAmount?,
    val balanceAfterSats: Long,
    val rate: ExchangeRate?,
    val dollarsAfter: DollarAmount? = null,
) {
    val missingSats: Long
        get() = (-balanceAfterSats).coerceAtLeast(0)
}

@HiltViewModel
class SendViewModel internal constructor(
    private val sends: SendCoordinator,
    private val engine: LightningEngine,
    private val rates: ExchangeRateProvider,
    private val sales: SalesRepository,
    private val connector: StablecoinConnector,
    settings: StoreSettings,
    route: AppDestination.Send,
) : ViewModel() {
    @Inject
    constructor(
        sends: SendCoordinator,
        engine: LightningEngine,
        rates: ExchangeRateProvider,
        sales: SalesRepository,
        connector: StablecoinConnector,
        settings: StoreSettings,
        savedStateHandle: SavedStateHandle,
    ) : this(sends, engine, rates, sales, connector, settings, savedStateHandle.toRoute<AppDestination.Send>())

    data class State(
        val currency: CurrencyCode,
        val step: SendStep = SendStep.READ,
        val isWorking: Boolean = false,
        val problem: SendProblem? = null,
        val target: SendTarget? = null,
        val entry: Long = 0,
        val isEntryInSats: Boolean = false,
        val rate: ExchangeRate? = null,
        val balanceSats: Long? = null,
        val review: SendReview? = null,
        val isRefund: Boolean = false,
        val refundLimit: FiatAmount? = null,
        val refundLimitSats: Long? = null,
    ) {
        val entrySats: Long?
            get() =
                when {
                    entry == 0L -> null
                    isEntryInSats -> entry
                    else -> rate?.let { FiatConversion.toSats(FiatAmount(entry, currency), it) }
                }

        val canContinue: Boolean
            get() = !isWorking && entrySats != null

        val canSend: Boolean
            get() = !isWorking && review != null && review.missingSats == 0L
    }

    private var input = ""
    private var saleId: String? = route.refundOf

    private val _state =
        MutableStateFlow(
            State(
                currency = settings.profile.value?.currency ?: CurrencyCode.DEFAULT,
                isRefund = route.refundOf != null,
            ),
        )
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        when {
            route.retryOf != null -> retry(route.retryOf)
            route.refundOf != null -> work { loadRefund(route.refundOf) }
        }
    }

    fun onRead(text: String) {
        if (text.isBlank() || text.length > MAX_INPUT_LENGTH) {
            _state.update { it.copy(problem = SendProblem.UNKNOWN_CODE) }
            return
        }
        work { open(text.trim(), previousSats = null) }
    }

    fun appendDigit(digit: Int) {
        require(digit in 0..9) { "digit must be 0..9" }
        setEntry(state.value.entry * 10 + digit)
    }

    fun backspace() = setEntry(state.value.entry / 10)

    fun clearAmount() = setEntry(0)

    fun continueWithAmount() {
        val current = state.value
        val target = current.target ?: return
        val sats = current.entrySats ?: return
        val fiat = if (current.isEntryInSats) null else FiatAmount(current.entry, current.currency)
        work { review(target, sats, isWholeBalance = false, enteredFiat = fiat) }
    }

    fun sendEverything() {
        val target = state.value.target ?: return
        if (state.value.isRefund) return
        work {
            val dollars = connector.spendable().takeIf { it > DollarAmount.ZERO && it >= connector.minimums().dollars }
            val balance = if (dollars == null) engine.balanceSats() else availableSats()
            if (balance <= 0) throw WalletError.AmountOutOfRange
            review(target, balance, isWholeBalance = true, enteredFiat = null, dollars = dollars)
        }
    }

    fun confirm(onStarted: (sendId: String) -> Unit) {
        val current = state.value
        val review = current.review ?: return
        if (!current.canSend) return
        val details =
            SendDetails(
                input = input,
                recipient = review.recipient,
                description = review.description,
                fiatAmount = review.amountFiat,
                rate = review.rate,
                refundOf = saleId,
            )
        work { onStarted(sends.send(review.quote, details)) }
    }

    fun dismissProblem() {
        _state.update { it.copy(problem = null) }
    }

    fun back() {
        _state.update {
            val hasOpenAmount = (it.target as? SendTarget.Invoice)?.amountSats == null
            when {
                it.problem != null -> it.copy(problem = null)
                it.isWorking -> it
                it.step == SendStep.REVIEW && hasOpenAmount -> it.copy(step = SendStep.AMOUNT, review = null)
                else -> it.copy(step = SendStep.READ, target = null, review = null, entry = 0)
            }
        }
    }

    private fun retry(sendId: String) =
        work {
            val record =
                sends.history().firstOrNull { it.id == sendId } ?: throw WalletError.UnsupportedRequest(UNKNOWN)
            saleId = record.refundOf
            record.refundOf?.let { loadRefund(it) }
            open(record.input, previousSats = record.amountSats)
        }

    private suspend fun loadRefund(id: String) {
        val limit = sales.sale(id)?.refundable ?: throw RefundTooHigh()
        val rate = rateOrNull(limit.currency) ?: throw WalletError.RateUnavailable()
        _state.update {
            it.copy(
                currency = limit.currency,
                isRefund = true,
                refundLimit = limit,
                refundLimitSats = FiatConversion.toSats(limit, rate),
                rate = rate,
            )
        }
    }

    private suspend fun open(
        text: String,
        previousSats: Long?,
    ) {
        if (state.value.isRefund && state.value.refundLimit == null) saleId?.let { loadRefund(it) }
        val target = sends.read(text)
        input = text
        val balance = availableSats()
        val rate = rateOrNull()
        _state.update { it.copy(target = target, balanceSats = balance, rate = rate ?: it.rate) }
        val fixedSats = (target as? SendTarget.Invoice)?.amountSats ?: previousSats
        if (fixedSats != null) {
            review(target, fixedSats, isWholeBalance = false, enteredFiat = null)
        } else {
            _state.update {
                it.copy(
                    step = SendStep.AMOUNT,
                    isEntryInSats = it.rate == null,
                    entry = it.refundLimit?.minorUnits ?: 0,
                )
            }
        }
    }

    private suspend fun review(
        target: SendTarget,
        sats: Long,
        isWholeBalance: Boolean,
        enteredFiat: FiatAmount?,
        dollars: DollarAmount? = null,
    ) {
        val rate = state.value.rate
        checkRefund(enteredFiat ?: rate?.let { FiatConversion.toFiat(sats, it) })
        val quote = sends.quote(target, sats, isWholeBalance, dollars)
        val cost = quote.dollars
        val dollarsAfter = cost?.let { connector.balance() - it }
        val address = target as? SendTarget.Address
        val amountFiat = enteredFiat ?: rate?.let { FiatConversion.toFiat(quote.amountSats, it) }
        val feeFiat = rate?.let { FiatConversion.toFiat(quote.feeSats, it) }
        val review =
            SendReview(
                quote = quote,
                recipient = address?.name,
                domain = address?.domain,
                description = target.description,
                amountFiat = amountFiat,
                feeFiat = feeFiat,
                totalFiat =
                    if (amountFiat == null || feeFiat == null) {
                        null
                    } else {
                        FiatAmount(amountFiat.minorUnits + feeFiat.minorUnits, amountFiat.currency)
                    },
                balanceAfterSats =
                    if (cost == null) {
                        engine.balanceSats() - quote.totalSats
                    } else {
                        shareOf(quote.totalSats, checkNotNull(dollarsAfter), cost)
                    },
                rate = rate,
                dollarsAfter = dollarsAfter,
            )
        _state.update { it.copy(step = SendStep.REVIEW, review = review) }
    }

    private fun shareOf(
        totalSats: Long,
        left: DollarAmount,
        cost: DollarAmount,
    ): Long =
        BigDecimal(totalSats)
            .multiply(BigDecimal(left.micros))
            .divide(BigDecimal(cost.micros), 0, RoundingMode.FLOOR)
            .longValueExact()

    private suspend fun availableSats(): Long {
        val dollars = connector.spendable()
        val sats = engine.balanceSats()
        if (dollars == DollarAmount.ZERO) return sats
        val dollarRate = rateOrNull(CurrencyCode.USD) ?: return sats
        return sats + FiatConversion.toSats(dollars, dollarRate)
    }

    private fun checkRefund(amount: FiatAmount?) {
        val current = state.value
        if (!current.isRefund) return
        val limit = current.refundLimit ?: throw RefundTooHigh()
        if (amount == null || amount.currency != limit.currency) throw WalletError.RateUnavailable()
        val slack = limit.minorUnits * REFUND_SLACK_PERCENT / 100 + 1
        if (amount.minorUnits > limit.minorUnits + slack) throw RefundTooHigh()
    }

    private fun setEntry(value: Long) {
        _state.update { current ->
            val limit = current.refundLimit?.minorUnits ?: MAX_ENTRY
            if (current.isWorking || value > limit) current else current.copy(entry = value)
        }
    }

    private suspend fun rateOrNull(currency: CurrencyCode = state.value.currency): ExchangeRate? =
        try {
            rates.rate(currency)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "No exchange rate for this send: ${exception.javaClass.simpleName}")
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
                    if (withTimeoutOrNull(WORK_TIMEOUT_MS) { block() } == null) SendProblem.NO_NETWORK else null
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    AppLogger.warning(TAG, "Send stopped: ${exception.javaClass.simpleName}")
                    exception.toProblem()
                }
            _state.update { it.copy(isWorking = false, problem = problem) }
        }
    }

    private class RefundTooHigh : IllegalStateException("Refund is higher than the sale")

    private fun Throwable.toProblem(): SendProblem =
        when (this) {
            is RefundTooHigh -> SendProblem.REFUND_TOO_HIGH
            is WalletError.InsufficientFunds -> SendProblem.NO_FUNDS
            is WalletError.InvoiceExpired -> SendProblem.EXPIRED
            is WalletError.WrongNetwork -> SendProblem.WRONG_NETWORK
            is WalletError.OwnInvoice -> SendProblem.OWN_INVOICE
            is WalletError.AlreadyPaid -> SendProblem.ALREADY_PAID
            is WalletError.SendInProgress -> SendProblem.IN_PROGRESS
            is WalletError.AmountOutOfRange -> SendProblem.AMOUNT_OUT_OF_RANGE
            is WalletError.RecipientUnavailable -> SendProblem.RECIPIENT_UNAVAILABLE
            is WalletError.RateUnavailable -> SendProblem.NO_RATE
            is WalletError.UnsupportedRequest ->
                when (kind) {
                    UnsupportedKind.ON_CHAIN -> SendProblem.ON_CHAIN
                    UnsupportedKind.SPARK -> SendProblem.SPARK
                    UnsupportedKind.BOLT12 -> SendProblem.BOLT12
                    UnsupportedKind.UNKNOWN -> SendProblem.UNKNOWN_CODE
                }
            is WalletError.LightningUnavailable ->
                when (reason) {
                    LightningUnavailableReason.NOT_STARTED -> SendProblem.STARTING
                    LightningUnavailableReason.NO_WALLET -> SendProblem.NO_WALLET
                    LightningUnavailableReason.NO_NETWORK -> SendProblem.NO_NETWORK
                    LightningUnavailableReason.INVALID_API_KEY,
                    LightningUnavailableReason.SDK_ERROR,
                    -> SendProblem.OTHER
                }
            else -> SendProblem.OTHER
        }

    private companion object {
        const val TAG = "SendViewModel"
        const val MAX_INPUT_LENGTH = 8_000
        const val MAX_ENTRY = 9_999_999L
        const val REFUND_SLACK_PERCENT = 2
        const val START_TIMEOUT_MS = 10_000L
        const val WORK_TIMEOUT_MS = 30_000L
        val UNKNOWN = UnsupportedKind.UNKNOWN
    }
}
