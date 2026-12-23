package com.possatstack.app.wallet.payout

import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.dollar.balanceOrNull
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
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

@Singleton
class PayoutCoordinator internal constructor(
    private val connector: PayoutConnector,
    private val dollars: StablecoinConnector,
    private val engine: LightningEngine,
    private val store: PayoutRecordStore,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val newId: () -> String,
) {
    @Inject
    constructor(
        connector: PayoutConnector,
        dollars: StablecoinConnector,
        engine: LightningEngine,
        store: PayoutRecordStore,
    ) : this(
        connector = connector,
        dollars = dollars,
        engine = engine,
        store = store,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        now = System::currentTimeMillis,
        newId = { UUID.randomUUID().toString() },
    )

    private val _records = MutableStateFlow<List<PayoutRecord>>(emptyList())
    val records: StateFlow<List<PayoutRecord>> = _records.asStateFlow()

    private val mutex = Mutex()
    private val isReconciling = AtomicBoolean(false)
    private val hasStarted = AtomicBoolean(false)
    private var isLoaded = false

    @Volatile
    private var activeId: String? = null

    fun start() {
        if (!hasStarted.compareAndSet(false, true)) return
        scope.launch { connector.changes.collect { reconcileInBackground(isSynced = false) } }
        scope.launch {
            engine.events.filter { it == LightningEvent.Synced }.collect { reconcileInBackground(isSynced = true) }
        }
        scope.launch {
            engine.state.filter { it == LightningEngineState.Ready }.collect { reconcileInBackground(isSynced = false) }
        }
    }

    suspend fun pay(
        quote: PayoutQuote,
        isAutomatic: Boolean = false,
    ): String =
        mutex.withLock {
            load()
            if (activeId != null || _records.value.any { it.status == PayoutStatus.PENDING }) {
                throw WalletError.SendInProgress
            }
            if (quote.expiresAtEpochMs <= now()) throw WalletError.QuoteExpired
            val record = quote.toRecord(newId(), dollars.balanceOrNull() ?: DollarAmount.ZERO, isAutomatic)
            store.save(record)
            _records.update { it + record }
            activeId = record.id
            scope.launch { deliver(quote, record.id) }
            record.id
        }

    suspend fun hasPending(): Boolean =
        mutex.withLock {
            load()
            activeId != null || _records.value.any { it.status == PayoutStatus.PENDING }
        }

    suspend fun history(): List<PayoutRecord> {
        mutex.withLock { load() }
        return _records.value.sortedByDescending { it.createdAtEpochMs }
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

    private suspend fun deliver(
        quote: PayoutQuote,
        id: String,
    ) {
        try {
            settle(id, connector.pay(quote, id))
        } catch (exception: CancellationException) {
            throw exception
        } catch (rejected: WalletError.SendRejected) {
            settle(id, PayoutState(PayoutStatus.FAILED), rejected.reason.toFailure())
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Payout $id has no answer yet: ${exception.javaClass.simpleName}")
        } finally {
            activeId = null
        }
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
            .filter { !it.status.isFinal && it.id != activeId }
            .forEach { record ->
                try {
                    val state = connector.find(record)
                    when {
                        state != null -> settle(record.id, state)
                        record.status == PayoutStatus.PENDING && isSynced && record.isPastItsTime(startedAt) ->
                            settle(record.id, giveUp(record), PayoutFailure.NOT_SENT)
                    }
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    AppLogger.warning(TAG, "Could not check payout ${record.id}: ${exception.javaClass.simpleName}")
                }
            }
    }

    private fun PayoutRecord.isPastItsTime(at: Long): Boolean =
        at >= maxOf(expiresAtEpochMs, createdAtEpochMs) + MIN_AGE_TO_GIVE_UP_MS

    private suspend fun giveUp(record: PayoutRecord): PayoutState {
        val hasDollarsMissing =
            record.source == PayoutSource.DOLLARS && dollars.balance().micros < record.dollarsBeforeMicros
        return PayoutState(if (hasDollarsMissing) PayoutStatus.UNCONFIRMED else PayoutStatus.FAILED)
    }

    private suspend fun settle(
        id: String,
        state: PayoutState,
        failure: PayoutFailure = PayoutFailure.NOT_SENT,
    ) = mutex.withLock {
        load()
        val current = _records.value.firstOrNull { it.id == id } ?: return@withLock
        if (current.status.isFinal) return@withLock
        if (state.status == PayoutStatus.PENDING && current.status != PayoutStatus.PENDING) return@withLock
        val updated =
            current.copy(
                status = state.status,
                failure = if (state.status == PayoutStatus.FAILED) failure else null,
                deliveredMicros = state.delivered?.micros ?: current.deliveredMicros,
                transaction = state.transaction ?: current.transaction,
                updatedAtEpochMs = if (state.status == current.status) current.updatedAtEpochMs else now(),
            )
        if (updated == current) return@withLock
        _records.update { records -> records.map { if (it.id == id) updated else it } }
        try {
            store.save(updated)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Could not record the result of payout $id: ${exception.javaClass.simpleName}")
        }
    }

    private fun WalletError.toFailure(): PayoutFailure =
        when (this) {
            is WalletError.InsufficientFunds -> PayoutFailure.INSUFFICIENT_FUNDS
            is WalletError.QuoteExpired -> PayoutFailure.QUOTE_EXPIRED
            is WalletError.AmountOutOfRange -> PayoutFailure.TOO_SMALL
            is WalletError.RouteUnavailable -> PayoutFailure.ROUTE_UNAVAILABLE
            is WalletError.LightningUnavailable -> PayoutFailure.OFFLINE
            else -> PayoutFailure.NOT_SENT
        }

    private fun PayoutQuote.toRecord(
        id: String,
        dollarsBefore: DollarAmount,
        isAutomatic: Boolean,
    ): PayoutRecord {
        val createdAt = now()
        return PayoutRecord(
            id = id,
            reference = reference,
            address = address,
            network = route.network,
            asset = route.asset,
            source = source,
            amountIn = amountIn,
            receivesMicros = receives.micros,
            costMicros = cost.micros,
            dollarsBeforeMicros = dollarsBefore.micros,
            createdAtEpochMs = createdAt,
            updatedAtEpochMs = createdAt,
            expiresAtEpochMs = expiresAtEpochMs,
            isAutomatic = isAutomatic,
        )
    }

    private companion object {
        const val TAG = "PayoutCoordinator"
        const val MIN_AGE_TO_GIVE_UP_MS = 60_000L
    }
}
