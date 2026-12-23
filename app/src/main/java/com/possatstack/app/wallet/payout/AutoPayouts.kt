package com.possatstack.app.wallet.payout

import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.dollar.spendable
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.send.SendCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

enum class AutoPayoutPause { NOT_CONFIRMED, RETURNED, FAILING }

@Singleton
class AutoPayouts internal constructor(
    private val connector: PayoutConnector,
    private val payouts: PayoutCoordinator,
    private val sends: SendCoordinator,
    private val dollars: StablecoinConnector,
    private val engine: LightningEngine,
    private val store: AutoPayoutRuleStore,
    private val scope: CoroutineScope,
    private val now: () -> Long,
) {
    @Inject
    constructor(
        connector: PayoutConnector,
        payouts: PayoutCoordinator,
        sends: SendCoordinator,
        dollars: StablecoinConnector,
        engine: LightningEngine,
        store: AutoPayoutRuleStore,
    ) : this(
        connector = connector,
        payouts = payouts,
        sends = sends,
        dollars = dollars,
        engine = engine,
        store = store,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        now = System::currentTimeMillis,
    )

    private val _rule = MutableStateFlow<AutoPayoutRule?>(null)
    val rule: StateFlow<AutoPayoutRule?> = _rule.asStateFlow()

    private val _isCostTooHigh = MutableStateFlow(false)
    val isCostTooHigh: StateFlow<Boolean> = _isCostTooHigh.asStateFlow()

    private val mutex = Mutex()
    private val hasStarted = AtomicBoolean(false)
    private var isLoaded = false

    fun start() {
        if (!hasStarted.compareAndSet(false, true)) return
        scope.launch { engine.events.filter { it == LightningEvent.Synced }.collect { runInBackground() } }
        scope.launch { engine.state.filter { it == LightningEngineState.Ready }.collect { runInBackground() } }
    }

    suspend fun load() = mutex.withLock { loadRule() }

    suspend fun destinations(): List<PayoutDestination> =
        payouts.history()
            .filter { it.status == PayoutStatus.DELIVERED }
            .map { it.destination }
            .distinct()

    suspend fun turnOn(
        destination: PayoutDestination,
        threshold: DollarAmount,
    ) {
        require(threshold >= SMALLEST_THRESHOLD) { "threshold is too small" }
        require(destination in destinations()) { "destination has no delivered withdrawal" }
        mutex.withLock {
            val rule =
                AutoPayoutRule(
                    address = destination.address,
                    network = destination.network,
                    asset = destination.asset,
                    thresholdMicros = threshold.micros,
                    createdAtEpochMs = now(),
                )
            store.save(rule)
            isLoaded = true
            _isCostTooHigh.value = false
            _rule.value = rule
        }
        runInBackground()
    }

    suspend fun turnOff() {
        _rule.value = null
        mutex.withLock {
            isLoaded = true
            _rule.value = null
            _isCostTooHigh.value = false
            store.clear()
        }
    }

    private fun runInBackground() {
        scope.launch {
            try {
                mutex.withLock { run() }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                AppLogger.warning(TAG, "Automatic withdrawal stopped: ${exception.javaClass.simpleName}")
            }
        }
    }

    private suspend fun run() {
        loadRule()
        val rule = _rule.value ?: return
        val records = payouts.history()
        if (records.any { !it.status.isFinal } || rule.pauseReason(records) != null || isTooSoon(rule, records)) return
        if (sends.hasPending()) return
        val balance = dollars.spendable()
        if (balance < rule.threshold) return
        val quote = withTimeoutOrNull(QUOTE_TIMEOUT_MS) { quote(rule, balance) } ?: return
        _isCostTooHigh.value = quote.costPercent > HIGHEST_COST_PERCENT
        if (_isCostTooHigh.value || _rule.value != rule) return
        payouts.pay(quote, isAutomatic = true)
    }

    private suspend fun quote(
        rule: AutoPayoutRule,
        balance: DollarAmount,
    ): PayoutQuote? {
        val route =
            connector.routes(rule.address).firstOrNull {
                it.network == rule.network && it.asset == rule.asset && PayoutSource.DOLLARS in it.sources
            } ?: return null
        if (balance < route.minimum) return null
        return connector.quote(rule.address, route, PayoutSource.DOLLARS, balance.micros)
    }

    private fun isTooSoon(
        rule: AutoPayoutRule,
        records: List<PayoutRecord>,
    ): Boolean {
        val last = records.automaticSince(rule).maxOfOrNull { it.createdAtEpochMs } ?: return false
        return now() - last in 0 until PAUSE_BETWEEN_MS
    }

    private suspend fun loadRule() {
        if (isLoaded) return
        _rule.value = store.load()
        isLoaded = true
    }

    companion object {
        private const val TAG = "AutoPayouts"
        private const val QUOTE_TIMEOUT_MS = 30_000L
        internal const val PAUSE_BETWEEN_MS = 60 * 60 * 1_000L
        const val HIGHEST_COST_PERCENT = 3.0
        val SMALLEST_THRESHOLD = DollarAmount.ofCents(2_000L)
    }
}

private const val FAILURES_TO_PAUSE = 3
private val RETURNED_STATUSES = setOf(PayoutStatus.REFUNDING, PayoutStatus.REFUNDED)

val PayoutRecord.destination: PayoutDestination
    get() = PayoutDestination(address, network, asset)

private fun List<PayoutRecord>.automaticSince(rule: AutoPayoutRule): List<PayoutRecord> =
    filter { it.isAutomatic && it.createdAtEpochMs >= rule.createdAtEpochMs }

fun AutoPayoutRule.pauseReason(records: List<PayoutRecord>): AutoPayoutPause? {
    val own = records.automaticSince(this).sortedByDescending { it.createdAtEpochMs }
    val latest = own.take(FAILURES_TO_PAUSE)
    return when {
        own.any { it.status == PayoutStatus.UNCONFIRMED } -> AutoPayoutPause.NOT_CONFIRMED
        own.any { it.status in RETURNED_STATUSES } -> AutoPayoutPause.RETURNED
        latest.size == FAILURES_TO_PAUSE && latest.all { it.status == PayoutStatus.FAILED } -> AutoPayoutPause.FAILING
        else -> null
    }
}
