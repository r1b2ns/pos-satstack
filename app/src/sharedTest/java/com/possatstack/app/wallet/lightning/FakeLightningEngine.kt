package com.possatstack.app.wallet.lightning

import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeLightningEngine(
    initialState: LightningEngineState = LightningEngineState.Ready,
    private val now: () -> Long = System::currentTimeMillis,
) : LightningEngine {
    data class Quote(
        val target: SendTarget,
        val feeIncluded: Boolean,
        override val invoice: String,
        override val amountSats: Long,
        override val feeSats: Long,
        override val expiresAtEpochMs: Long,
        override val dollars: DollarAmount? = null,
    ) : SendQuote

    data class InvoiceRequest(val amountSats: Long, val memo: String?, val expirySeconds: Int)

    private val _state = MutableStateFlow(initialState)
    override val state: StateFlow<LightningEngineState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<LightningEvent>(extraBufferCapacity = 64)
    override val events: SharedFlow<LightningEvent> = _events.asSharedFlow()

    override val lastSyncedAtEpochMs = MutableStateFlow<Long?>(null)

    val subscriberCount: StateFlow<Int> = _events.subscriptionCount
    val invoiceRequests = mutableListOf<InvoiceRequest>()
    val lifecycleCalls = mutableListOf<String>()
    var wipeFailure: Exception? = null
    var callFailure: Exception? = null
    var expiryOverrideMs: Long? = null
    private val received = mutableListOf<LightningPayment>()

    val targets = mutableMapOf<String, SendTarget>()
    val quotes = mutableListOf<Quote>()
    val sendCalls = mutableListOf<Pair<SendQuote, String>>()
    val sendStates = mutableMapOf<String, SendState>()
    var sent = listOf<SentPayment>()
    var sendFeeSats = 3L
    var convertedSats = 0L
    var dollarCost: DollarAmount? = null
    var findFailure: Exception? = null
    var onSend: suspend (id: String) -> SendState = { SendState(SendStatus.SENT, sendFeeSats) }

    suspend fun emit(event: LightningEvent) {
        if (event is LightningEvent.PaymentReceived && received.none { it.id == event.paymentId }) {
            received += LightningPayment(event.paymentId, event.invoice, event.amountSats, null, event.atEpochMs)
        }
        _events.emit(event)
    }

    fun forceUnavailable(reason: LightningUnavailableReason) {
        _state.value = LightningEngineState.Unavailable(reason)
    }

    fun forceState(state: LightningEngineState) {
        _state.value = state
    }

    fun addReceived(payment: LightningPayment) {
        received += payment
    }

    override suspend fun start() {
        lifecycleCalls += "start"
        _state.value = LightningEngineState.Ready
    }

    override suspend fun stop() {
        _state.value = LightningEngineState.Stopped
    }

    override suspend fun createInvoice(
        amountSats: Long,
        memo: String?,
        expirySeconds: Int,
    ): LightningInvoice {
        callFailure?.let { throw it }
        invoiceRequests += InvoiceRequest(amountSats, memo, expirySeconds)
        return LightningInvoice(
            bolt11 = "lnbcfake${invoiceRequests.size}",
            amountSats = amountSats,
            expiresAtEpochMs = now() + (expiryOverrideMs ?: (expirySeconds * 1_000L)),
        )
    }

    override suspend fun balanceSats(): Long {
        callFailure?.let { throw it }
        return received.sumOf { it.amountSats } - convertedSats
    }

    override suspend fun receivedSince(epochMs: Long): List<LightningPayment> {
        callFailure?.let { throw it }
        return received.filter { it.atEpochMs >= epochMs }
    }

    override suspend fun readRequest(text: String): SendTarget {
        callFailure?.let { throw it }
        return targets[text] ?: throw WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)
    }

    override suspend fun quoteSend(
        target: SendTarget,
        amountSats: Long,
        feeIncluded: Boolean,
        dollars: DollarAmount?,
    ): SendQuote {
        callFailure?.let { throw it }
        val invoice = target as? SendTarget.Invoice
        return Quote(
            target = target,
            feeIncluded = feeIncluded,
            invoice = invoice?.bolt11 ?: "lnbc-address-${quotes.size + 1}",
            amountSats = if (feeIncluded) amountSats - sendFeeSats else amountSats,
            feeSats = sendFeeSats,
            expiresAtEpochMs = invoice?.expiresAtEpochMs ?: (now() + 60_000L),
            dollars = dollars ?: dollarCost,
        ).also { quotes += it }
    }

    override suspend fun send(
        quote: SendQuote,
        id: String,
    ): SendState {
        sendCalls += quote to id
        return onSend(id)
    }

    override suspend fun findSend(
        id: String?,
        invoice: String,
    ): SendState? {
        findFailure?.let { throw it }
        return id?.let { sendStates[it] } ?: sendStates[invoice]
    }

    override suspend fun sentPayments(): List<SentPayment> {
        callFailure?.let { throw it }
        return sent
    }

    override suspend fun wipe() {
        lifecycleCalls += "wipe"
        wipeFailure?.let { throw it }
        stop()
        received.clear()
    }
}
