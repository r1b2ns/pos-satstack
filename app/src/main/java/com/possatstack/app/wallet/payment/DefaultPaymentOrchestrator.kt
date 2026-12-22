package com.possatstack.app.wallet.payment

import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.OnChainWalletEngine
import com.possatstack.app.wallet.Txid
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.rate.FiatConversion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Default [PaymentOrchestrator] implementation.
 *
 * For Fase 4 only [PaymentMethod.OnChain] is wired; Lightning and
 * SATSCARD throw until their engines ship in Fase 5.
 *
 * ### Status tracking
 *
 * Each charge gets its own [MutableStateFlow] and a monitor coroutine.
 * The monitor loops every [POLL_INTERVAL_MS]:
 *
 *  1. Triggers an incremental sync via the engine.
 *  2. Fetches the current transaction list.
 *  3. Compares against the txid baseline captured at charge creation.
 *  4. Emits [ChargeStatus.Detected] for an unseen tx with
 *     `receivedSats >= amountSats`, or [ChargeStatus.Confirmed] when the
 *     same tx reaches at least one confirmation. Stops on confirmation.
 *
 * Multi-charge limitation: if two charges have the same amount and a
 * single incoming tx matches both baselines, attribution is
 * deterministic but first-match-wins. POS flow is normally one active
 * charge at a time, so this is acceptable for Fase 4.
 */
@Singleton
class DefaultPaymentOrchestrator internal constructor(
    private val engine: OnChainWalletEngine,
    private val lightningEngine: LightningEngine,
    private val rateProvider: ExchangeRateProvider,
    private val chargeRecords: ChargeRecordStore,
    private val scope: CoroutineScope,
    private val pollIntervalMs: Long,
    private val now: () -> Long = System::currentTimeMillis,
) : PaymentOrchestrator {
    @Inject
    constructor(
        engine: OnChainWalletEngine,
        lightningEngine: LightningEngine,
        rateProvider: ExchangeRateProvider,
        chargeRecords: ChargeRecordStore,
    ) : this(
        engine = engine,
        lightningEngine = lightningEngine,
        rateProvider = rateProvider,
        chargeRecords = chargeRecords,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        pollIntervalMs = DEFAULT_POLL_INTERVAL_MS,
    )

    private val charges = ConcurrentHashMap<String, Charge>()
    private val statuses = ConcurrentHashMap<String, MutableStateFlow<ChargeStatus>>()
    private val monitors = ConcurrentHashMap<String, Job>()
    private val baselines = ConcurrentHashMap<String, Set<String>>()
    private val chargeIdsByInvoice = ConcurrentHashMap<String, String>()

    init {
        scope.launch { lightningEngine.events.collect(::onLightningEvent) }
    }

    override suspend fun availableMethods(): List<PaymentMethod> =
        buildList {
            if (lightningEngine.state.value == LightningEngineState.Ready) add(PaymentMethod.Lightning)
            if (engine.hasWallet()) add(PaymentMethod.OnChain)
        }

    override suspend fun createCharge(
        method: PaymentMethod,
        amount: FiatAmount,
        memo: String?,
    ): Charge {
        require(amount.minorUnits > 0) { "amount must be > 0" }
        return when (method) {
            is PaymentMethod.OnChain -> {
                val rate = freshRate(amount.currency)
                createOnChainCharge(FiatConversion.toSats(amount, rate), memo, amount, rate)
            }
            is PaymentMethod.Lightning -> createLightningCharge(amount, memo)
            is PaymentMethod.BearerCard ->
                throw WalletError.Unknown(UnsupportedOperationException("SATSCARD charges arrive in Fase 5"))
        }
    }

    override fun chargeStatus(chargeId: String): Flow<ChargeStatus> = statuses[chargeId]?.asStateFlow() ?: emptyFlow()

    override fun getCharge(chargeId: String): Charge? = charges[chargeId]

    override fun expiredCharges(): List<Charge> =
        charges.values.filter { statuses[it.id]?.value == ChargeStatus.Expired }

    override suspend fun cancelCharge(chargeId: String) {
        monitors.remove(chargeId)?.cancel()
        statuses[chargeId]?.update { if (it.isSettled()) it else ChargeStatus.Cancelled }
        baselines.remove(chargeId)
        AppLogger.info(TAG, "Charge $chargeId cancelled")
    }

    override suspend fun refreshCharge(chargeId: String) {
        val charge = charges[chargeId] ?: return
        val flow = statuses[chargeId] ?: return
        val baseline = baselines[chargeId] ?: return
        checkOnChainCharge(charge, flow, baseline)
    }

    // ─────────────────────────────────────────────────────────────────────

    private suspend fun createLightningCharge(
        amount: FiatAmount,
        memo: String?,
    ): Charge {
        requireLightningReady()
        val rate = freshRate(amount.currency)
        val amountSats = FiatConversion.toSats(amount, rate)
        val invoice = lightningEngine.createInvoice(amountSats, memo, INVOICE_EXPIRY_SECONDS)

        val id = UUID.randomUUID().toString()
        val charge =
            Charge(
                id = id,
                method = PaymentMethod.Lightning,
                amountSats = amountSats,
                memo = memo,
                payload = ChargePayload.LightningInvoice(invoice.bolt11),
                createdAtEpochMs = now(),
                fiatAmount = amount,
                rate = rate,
                expiresAtEpochMs = invoice.expiresAtEpochMs,
            )

        charges[id] = charge
        statuses[id] = MutableStateFlow(ChargeStatus.Pending)
        chargeIdsByInvoice[invoice.bolt11] = id
        monitors[id] = scope.launch { expireLightningCharge(id, invoice.expiresAtEpochMs) }

        AppLogger.info(TAG, "Lightning charge $id created for $amountSats sat")
        remember(charge, invoice.bolt11, amount, rate)
        return charge
    }

    private suspend fun remember(
        charge: Charge,
        invoice: String,
        amount: FiatAmount,
        rate: ExchangeRate,
    ) {
        try {
            chargeRecords.save(
                ChargeRecord(
                    invoice = invoice,
                    minorUnits = amount.minorUnits,
                    currency = amount.currency.value,
                    btcPrice = rate.btcPrice.toPlainString(),
                    rateSource = rate.source,
                    rateFetchedAtEpochMs = rate.fetchedAtEpochMs,
                    createdAtEpochMs = charge.createdAtEpochMs,
                ),
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Could not record charge ${charge.id}: ${exception.javaClass.simpleName}")
        }
    }

    private fun requireLightningReady() {
        val reason =
            when (val state = lightningEngine.state.value) {
                is LightningEngineState.Ready -> return
                is LightningEngineState.Unavailable -> state.reason
                is LightningEngineState.Stopped,
                is LightningEngineState.Starting,
                -> LightningUnavailableReason.NOT_STARTED
            }
        throw WalletError.LightningUnavailable(reason)
    }

    private suspend fun freshRate(currency: CurrencyCode): ExchangeRate {
        repeat(RATE_ATTEMPTS) {
            val rate = fetchRate(currency)
            if (now() - rate.fetchedAtEpochMs <= MAX_RATE_AGE_MS) return rate
        }
        throw WalletError.RateUnavailable()
    }

    private suspend fun fetchRate(currency: CurrencyCode): ExchangeRate {
        val rate =
            try {
                rateProvider.rate(currency)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: WalletError.RateUnavailable) {
                throw exception
            } catch (exception: Exception) {
                throw WalletError.RateUnavailable(exception)
            }
        if (rate.currency != currency || rate.btcPrice.signum() <= 0) throw WalletError.RateUnavailable()
        return rate
    }

    private suspend fun expireLightningCharge(
        chargeId: String,
        expiresAtEpochMs: Long,
    ) {
        delay(expiresAtEpochMs - now())
        monitors.remove(chargeId)
        statuses[chargeId]?.update { if (it.isOpen()) ChargeStatus.Expired else it }
    }

    private fun onLightningEvent(event: LightningEvent) {
        when (event) {
            is LightningEvent.PaymentDetected ->
                statusForInvoice(event.invoice)?.update {
                    if (it is ChargeStatus.Pending) ChargeStatus.Detected(txid = null) else it
                }
            is LightningEvent.PaymentReceived -> {
                val chargeId = chargeIdsByInvoice[event.invoice] ?: return
                statuses[chargeId]?.update {
                    if (it.isSettled()) it else ChargeStatus.Paid(event.paymentId, event.atEpochMs)
                }
                monitors.remove(chargeId)?.cancel()
            }
            is LightningEvent.PaymentSent,
            is LightningEvent.PaymentSendFailed,
            is LightningEvent.Synced,
            -> Unit
        }
    }

    private fun statusForInvoice(invoice: String): MutableStateFlow<ChargeStatus>? =
        chargeIdsByInvoice[invoice]?.let { statuses[it] }

    private fun ChargeStatus.isOpen(): Boolean = this is ChargeStatus.Pending || this is ChargeStatus.Detected

    private fun ChargeStatus.isSettled(): Boolean = this is ChargeStatus.Paid || this is ChargeStatus.Confirmed

    private suspend fun createOnChainCharge(
        amountSats: Long,
        memo: String?,
        fiatAmount: FiatAmount,
        rate: ExchangeRate,
    ): Charge {
        if (!engine.hasWallet()) throw WalletError.NoWallet

        val address = engine.getNewReceiveAddress()
        val baselineTxids =
            runCatching { engine.getTransactions() }
                .getOrNull().orEmpty()
                .map { it.txid }
                .toSet()

        val id = UUID.randomUUID().toString()
        val charge =
            Charge(
                id = id,
                method = PaymentMethod.OnChain,
                amountSats = amountSats,
                memo = memo,
                payload =
                    ChargePayload.OnChainAddress(
                        address = address,
                        bip21Uri = Bip21.build(address, amountSats, memo),
                    ),
                createdAtEpochMs = now(),
                fiatAmount = fiatAmount,
                rate = rate,
            )

        charges[id] = charge
        baselines[id] = baselineTxids
        statuses[id] = MutableStateFlow(ChargeStatus.Pending)
        monitors[id] = scope.launch { monitorOnChainCharge(id) }

        AppLogger.info(TAG, "Charge $id created for $amountSats sat → ${address.value}")
        return charge
    }

    /**
     * Runs until the charge is cancelled or confirmed. On each tick it
     * triggers a sync and looks for a new tx that pays the charge amount.
     */
    private suspend fun monitorOnChainCharge(chargeId: String) {
        val charge = charges[chargeId] ?: return
        val flow = statuses[chargeId] ?: return
        val baseline = baselines[chargeId] ?: return

        while (true) {
            val confirmed = checkOnChainCharge(charge, flow, baseline)
            if (confirmed) {
                monitors.remove(chargeId)
                return
            }
            delay(pollIntervalMs)
        }
    }

    /**
     * Runs one sync+check cycle. Returns `true` when the charge has been
     * confirmed (so callers can stop polling).
     */
    private suspend fun checkOnChainCharge(
        charge: Charge,
        flow: MutableStateFlow<ChargeStatus>,
        baseline: Set<String>,
    ): Boolean {
        runCatching { engine.sync() }.onFailure { exception ->
            AppLogger.info(TAG, "sync during charge check failed: ${exception.message}")
        }

        val transactions =
            runCatching { engine.getTransactions() }
                .getOrNull().orEmpty()
        val incoming =
            transactions
                .filter { it.txid !in baseline && it.receivedSats >= charge.amountSats }
                .maxByOrNull { it.receivedSats }

        return when {
            incoming == null -> false
            incoming.isConfirmed -> {
                flow.value =
                    ChargeStatus.Confirmed(
                        txid = Txid(incoming.txid),
                        blockHeight = incoming.blockHeight,
                    )
                AppLogger.info(TAG, "Charge ${charge.id} confirmed at block ${incoming.blockHeight}")
                true
            }
            else -> {
                flow.value = ChargeStatus.Detected(Txid(incoming.txid))
                false
            }
        }
    }

    /** Cancel all background monitors. Intended for tests / shutdown hooks. */
    internal fun shutdown() {
        monitors.values.forEach { it.cancel() }
        monitors.clear()
    }

    private companion object {
        const val TAG = "PaymentOrchestrator"
        const val DEFAULT_POLL_INTERVAL_MS = 15_000L
        const val INVOICE_EXPIRY_SECONDS = 600
        const val MAX_RATE_AGE_MS = 5 * 60 * 1_000L
        const val RATE_ATTEMPTS = 2
    }
}
