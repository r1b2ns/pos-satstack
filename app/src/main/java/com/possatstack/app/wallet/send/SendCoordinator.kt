package com.possatstack.app.wallet.send

import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.SendQuote
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.lightning.SentPayment
import com.possatstack.app.wallet.payment.ChargeRecordStore
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

data class SendDetails(
    val input: String,
    val recipient: String? = null,
    val description: String? = null,
    val fiatAmount: FiatAmount? = null,
    val rate: ExchangeRate? = null,
    val refundOf: String? = null,
)

@Singleton
class SendCoordinator internal constructor(
    private val engine: LightningEngine,
    private val store: SendRecordStore,
    private val charges: ChargeRecordStore,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val newId: () -> String,
) {
    @Inject
    constructor(
        engine: LightningEngine,
        store: SendRecordStore,
        charges: ChargeRecordStore,
    ) : this(
        engine = engine,
        store = store,
        charges = charges,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        now = System::currentTimeMillis,
        newId = { UUID.randomUUID().toString() },
    )

    private val _records = MutableStateFlow<List<SendRecord>>(emptyList())
    val records: StateFlow<List<SendRecord>> = _records.asStateFlow()

    private val mutex = Mutex()
    private val isReconciling = AtomicBoolean(false)
    private val hasStarted = AtomicBoolean(false)
    private var isLoaded = false

    @Volatile
    private var activeId: String? = null

    fun start() {
        if (!hasStarted.compareAndSet(false, true)) return
        scope.launch { engine.events.collect(::onEvent) }
        scope.launch {
            engine.state.filter { it == LightningEngineState.Ready }.collect { reconcileInBackground(isSynced = false) }
        }
    }

    suspend fun read(text: String): SendTarget {
        val target = engine.readRequest(text)
        if (target is SendTarget.Invoice) {
            mutex.withLock { requirePayable(target.bolt11, target.expiresAtEpochMs) }
            when (engine.findSend(null, target.bolt11)?.status) {
                SendStatus.SENT, SendStatus.PENDING -> throw WalletError.AlreadyPaid
                SendStatus.FAILED, null -> Unit
            }
        }
        return target
    }

    suspend fun quote(
        target: SendTarget,
        amountSats: Long,
        feeIncluded: Boolean = false,
        dollars: DollarAmount? = null,
    ): SendQuote {
        if (target is SendTarget.Invoice) {
            mutex.withLock { requirePayable(target.bolt11, target.expiresAtEpochMs) }
        }
        if (target is SendTarget.Address && amountSats !in target.minSats..target.maxSats) {
            throw WalletError.AmountOutOfRange
        }
        return engine.quoteSend(target, amountSats, feeIncluded, dollars)
    }

    suspend fun send(
        quote: SendQuote,
        details: SendDetails,
    ): String =
        mutex.withLock {
            if (activeId != null) throw WalletError.SendInProgress
            requirePayable(quote.invoice, quote.expiresAtEpochMs)
            val record = quote.toRecord(newId(), details)
            store.save(record)
            _records.update { it + record }
            activeId = record.id
            scope.launch { deliver(quote, record.id) }
            record.id
        }

    suspend fun hasPending(): Boolean =
        mutex.withLock {
            load()
            activeId != null || _records.value.any { it.status == SendStatus.PENDING }
        }

    suspend fun history(): List<SendRecord> {
        mutex.withLock { load() }
        val sent =
            try {
                engine.sentPayments()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                AppLogger.warning(TAG, "Could not list sent payments: ${exception.javaClass.simpleName}")
                emptyList()
            }
        val known = _records.value
        val knownIds = known.map { it.id }.toSet()
        val paidFromDollars = known.filter { it.dollars != null && it.status != SendStatus.FAILED }.map { it.invoice }
        return (known + sent.filter { it.id !in knownIds && it.invoice !in paidFromDollars }.map { it.toRecord() })
            .sortedByDescending { it.createdAtEpochMs }
    }

    suspend fun refundsOf(saleIds: Set<String>): Map<String, List<SendRecord>> {
        mutex.withLock { load() }
        return _records.value
            .filter { it.refundOf in saleIds && it.status != SendStatus.FAILED }
            .groupBy { it.refundOf.orEmpty() }
    }

    suspend fun clear() =
        mutex.withLock {
            store.clear()
            _records.value = emptyList()
            isLoaded = true
        }

    private suspend fun load() {
        if (isLoaded) return
        _records.value = store.all()
        isLoaded = true
    }

    private suspend fun requirePayable(
        invoice: String,
        expiresAtEpochMs: Long,
    ) {
        if (expiresAtEpochMs <= now()) throw WalletError.InvoiceExpired
        if (charges.byInvoice().keys.any { it.equals(invoice, ignoreCase = true) }) throw WalletError.OwnInvoice
        load()
        val isRepeated =
            _records.value.any { it.status != SendStatus.FAILED && it.invoice.equals(invoice, ignoreCase = true) }
        if (isRepeated) throw WalletError.AlreadyPaid
    }

    private suspend fun deliver(
        quote: SendQuote,
        id: String,
    ) {
        try {
            val state = engine.send(quote, id)
            settle(id, state)
        } catch (exception: CancellationException) {
            throw exception
        } catch (rejected: WalletError.SendRejected) {
            settle(id, SendState(SendStatus.FAILED), rejected.reason.toFailure())
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Send $id has no answer yet: ${exception.javaClass.simpleName}")
        } finally {
            activeId = null
        }
    }

    private suspend fun onEvent(event: LightningEvent) {
        when (event) {
            is LightningEvent.PaymentSent ->
                settle(
                    recordId(event.paymentId, event.invoice),
                    SendState(SendStatus.SENT, event.feeSats),
                )
            is LightningEvent.PaymentSendFailed ->
                settle(
                    recordId(event.paymentId, event.invoice),
                    SendState(SendStatus.FAILED),
                )
            is LightningEvent.Synced -> reconcileInBackground(isSynced = true)
            is LightningEvent.PaymentDetected, is LightningEvent.PaymentReceived -> Unit
        }
    }

    private suspend fun recordId(
        paymentId: String,
        invoice: String?,
    ): String =
        mutex.withLock {
            load()
            val known = _records.value
            val fromDollars =
                known.lastOrNull { it.dollars != null && it.invoice == invoice && it.status == SendStatus.PENDING }
            if (known.any { it.id == paymentId }) paymentId else fromDollars?.id ?: paymentId
        }

    private fun reconcileInBackground(isSynced: Boolean) {
        scope.launch {
            if (!isReconciling.compareAndSet(false, true)) return@launch
            try {
                reconcile(isSynced)
            } finally {
                isReconciling.set(false)
            }
        }
    }

    private suspend fun reconcile(isSynced: Boolean) {
        mutex.withLock { load() }
        val startedAt = now()
        _records.value
            .filter { it.status == SendStatus.PENDING && it.id != activeId }
            .forEach { record ->
                val state =
                    try {
                        engine.findSend(record.id, record.invoice)
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        AppLogger.warning(TAG, "Could not check send ${record.id}: ${exception.javaClass.simpleName}")
                        return@forEach
                    }
                when {
                    state != null -> settle(record.id, state)
                    isSynced && startedAt - record.createdAtEpochMs >= MIN_AGE_TO_GIVE_UP_MS ->
                        settle(record.id, SendState(SendStatus.FAILED))
                }
            }
    }

    private suspend fun settle(
        id: String,
        state: SendState,
        failure: SendFailure = SendFailure.NOT_DELIVERED,
    ) = mutex.withLock {
        load()
        val current = _records.value.firstOrNull { it.id == id } ?: return@withLock
        if (current.status == SendStatus.SENT) return@withLock
        if (current.status == SendStatus.FAILED && state.status != SendStatus.SENT) return@withLock
        val updated =
            current.copy(
                status = state.status,
                feeSats = state.feeSats?.takeIf { state.status == SendStatus.SENT } ?: current.feeSats,
                failure = if (state.status == SendStatus.FAILED) failure else null,
                updatedAtEpochMs = if (state.status == current.status) current.updatedAtEpochMs else now(),
            )
        if (updated == current) return@withLock
        _records.update { records -> records.map { if (it.id == id) updated else it } }
        try {
            store.save(updated)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Could not record the result of send $id: ${exception.javaClass.simpleName}")
        }
    }

    private fun WalletError.toFailure(): SendFailure =
        when (this) {
            is WalletError.InsufficientFunds -> SendFailure.INSUFFICIENT_FUNDS
            is WalletError.InvoiceExpired -> SendFailure.EXPIRED
            is WalletError.FeeChanged -> SendFailure.FEE_CHANGED
            is WalletError.WrongNetwork -> SendFailure.WRONG_NETWORK
            is WalletError.LightningUnavailable -> SendFailure.WALLET_OFFLINE
            else -> SendFailure.NOT_DELIVERED
        }

    private fun SendQuote.toRecord(
        id: String,
        details: SendDetails,
    ): SendRecord {
        val createdAt = now()
        return SendRecord(
            id = id,
            invoice = invoice,
            input = details.input,
            recipient = details.recipient,
            description = details.description,
            amountSats = amountSats,
            feeSats = feeSats,
            createdAtEpochMs = createdAt,
            updatedAtEpochMs = createdAt,
            minorUnits = details.fiatAmount?.minorUnits,
            currency = details.fiatAmount?.currency?.value,
            btcPrice = details.rate?.btcPrice?.toPlainString(),
            rateSource = details.rate?.source,
            rateFetchedAtEpochMs = details.rate?.fetchedAtEpochMs,
            refundOf = details.refundOf,
            dollarMicros = dollars?.micros,
        )
    }

    private fun SentPayment.toRecord(): SendRecord =
        SendRecord(
            id = id,
            invoice = invoice.orEmpty(),
            input = invoice.orEmpty(),
            recipient = null,
            description = description,
            amountSats = amountSats,
            feeSats = feeSats,
            createdAtEpochMs = atEpochMs,
            updatedAtEpochMs = atEpochMs,
            status = status,
        )

    private companion object {
        const val TAG = "SendCoordinator"
        const val MIN_AGE_TO_GIVE_UP_MS = 60_000L
    }
}
