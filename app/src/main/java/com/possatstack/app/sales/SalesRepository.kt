package com.possatstack.app.sales

import com.possatstack.app.store.StoreSettings
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.dollar.balanceOrNull
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.lightning.KeptIn
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.payment.Charge
import com.possatstack.app.wallet.payment.ChargePayload
import com.possatstack.app.wallet.payment.ChargeRecordStore
import com.possatstack.app.wallet.payment.PaymentOrchestrator
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.rate.FiatConversion
import com.possatstack.app.wallet.send.SendCoordinator
import com.possatstack.app.wallet.send.SendRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class SaleStatus { PAID, EXPIRED }

data class SaleRefund(val amount: FiatAmount, val isFull: Boolean, val isPending: Boolean)

data class Sale(
    val id: String,
    val status: SaleStatus,
    val amountSats: Long,
    val fiatAmount: FiatAmount?,
    val isFiatEstimated: Boolean,
    val rate: ExchangeRate?,
    val memo: String?,
    val atEpochMs: Long,
    val refund: SaleRefund? = null,
    val keptIn: KeptIn? = null,
    val conversion: MovementConversion? = null,
) {
    val refundable: FiatAmount?
        get() {
            val charged = fiatAmount?.takeIf { status == SaleStatus.PAID } ?: return null
            if (refund == null) return charged
            if (refund.isFull) return null
            return FiatAmount(charged.minorUnits - refund.amount.minorUnits, charged.currency)
        }
}

data class SalesDay(
    val sales: List<Sale>,
    val paidCount: Int,
    val total: FiatAmount?,
)

data class LightningBalance(val sats: Long, val fiat: FiatAmount?, val dollars: DollarAmount? = null) {
    val isEmpty: Boolean
        get() = sats == 0L && (dollars == null || dollars == DollarAmount.ZERO)
}

@Singleton
class SalesRepository internal constructor(
    private val engine: LightningEngine,
    private val orchestrator: PaymentOrchestrator,
    private val records: ChargeRecordStore,
    private val rates: ExchangeRateProvider,
    private val settings: StoreSettings,
    private val sends: SendCoordinator,
    private val connector: StablecoinConnector,
    private val now: () -> Long,
    private val zone: () -> ZoneId,
) {
    @Inject
    constructor(
        engine: LightningEngine,
        orchestrator: PaymentOrchestrator,
        records: ChargeRecordStore,
        rates: ExchangeRateProvider,
        settings: StoreSettings,
        sends: SendCoordinator,
        connector: StablecoinConnector,
    ) : this(
        engine = engine,
        orchestrator = orchestrator,
        records = records,
        rates = rates,
        settings = settings,
        sends = sends,
        connector = connector,
        now = System::currentTimeMillis,
        zone = ZoneId::systemDefault,
    )

    val changes: Flow<Unit> =
        merge(
            engine.state.filter { it == LightningEngineState.Ready }.map { },
            engine.events.filter { it !is LightningEvent.PaymentDetected }.map { },
            sends.records.drop(1).map { },
            connector.state.drop(1).map { },
        )

    val isStarting: Boolean
        get() = engine.state.value.let { it == LightningEngineState.Starting || it == LightningEngineState.Stopped }

    suspend fun today(): SalesDay = salesSince(startOfDay(), isEstimating = true)

    private suspend fun salesSince(
        since: Long,
        isEstimating: Boolean,
    ): SalesDay {
        val payments = engine.receivedSince(since)
        val recorded = records.byInvoice()
        val refunds = sends.refundsOf(payments.map { it.id }.toSet())
        val rate = if (!isEstimating || payments.all { it.invoice in recorded }) null else rateOrNull()
        val paid =
            payments.map { payment ->
                val record = recorded[payment.invoice]
                val fiatAmount = record?.fiatAmount ?: rate?.let { FiatConversion.toFiat(payment.amountSats, it) }
                Sale(
                    id = payment.id,
                    status = SaleStatus.PAID,
                    amountSats = payment.amountSats,
                    fiatAmount = fiatAmount,
                    isFiatEstimated = record == null && isEstimating,
                    rate = record?.rate ?: rate,
                    memo = payment.memo?.takeIf { it.isNotBlank() },
                    atEpochMs = payment.atEpochMs,
                    refund = refundOf(fiatAmount, refunds[payment.id].orEmpty()),
                    keptIn = payment.keptIn,
                    conversion = payment.conversion,
                )
            }
        val paidInvoices = payments.mapNotNull { it.invoice }.toSet()
        val expired =
            orchestrator.expiredCharges()
                .filter { it.createdAtEpochMs >= since && it.invoice() !in paidInvoices }
                .map { it.toExpiredSale() }
        return SalesDay(
            sales = (paid + expired).sortedByDescending { it.atEpochMs },
            paidCount = paid.size,
            total = total(paid),
        )
    }

    suspend fun sale(id: String): Sale? =
        today().sales.firstOrNull { it.id == id }
            ?: salesSince(0, isEstimating = false).sales.firstOrNull { it.id == id }

    val isDollarFailing: Boolean
        get() = (connector.state.value as? DollarState.Available)?.let { it.isOn && it.isFailing } ?: false

    suspend fun balance(): LightningBalance {
        val sats = engine.balanceSats()
        val dollars = connector.balanceOrNull()
        return LightningBalance(sats, fiatBalance(sats, dollars), dollars)
    }

    private suspend fun fiatBalance(
        sats: Long,
        dollars: DollarAmount?,
    ): FiatAmount? {
        val rate = rateOrNull() ?: return null
        val inBitcoin = FiatConversion.toFiat(sats, rate)
        if (dollars == null || dollars == DollarAmount.ZERO) return inBitcoin
        val dollarRate = rateOrNull(CurrencyCode.USD) ?: return null
        val inDollars = FiatConversion.toFiat(dollars, dollarRate, rate)
        return FiatAmount(inBitcoin.minorUnits + inDollars.minorUnits, rate.currency)
    }

    private fun total(paid: List<Sale>): FiatAmount? {
        val amounts = paid.map { it.fiatAmount ?: return null }
        val currency = currency()
        if (amounts.any { it.currency != currency }) return null
        return FiatAmount(amounts.sumOf { it.minorUnits }, currency)
    }

    private fun refundOf(
        charged: FiatAmount?,
        sends: List<SendRecord>,
    ): SaleRefund? {
        if (charged == null || sends.isEmpty()) return null
        val refunded =
            sends.mapNotNull { it.fiatAmount }.filter { it.currency == charged.currency }.sumOf { it.minorUnits }
        val missing = charged.minorUnits - refunded
        return SaleRefund(
            amount = FiatAmount(refunded, charged.currency),
            isFull = missing * FULL_REFUND_DIVISOR <= charged.minorUnits,
            isPending = sends.any { it.status == SendStatus.PENDING },
        )
    }

    private suspend fun rateOrNull(currency: CurrencyCode = currency()): ExchangeRate? =
        try {
            rates.rate(currency)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            null
        }

    private fun currency(): CurrencyCode = settings.profile.value?.currency ?: CurrencyCode.DEFAULT

    private fun startOfDay(): Long {
        val zoneId = zone()
        return Instant.ofEpochMilli(now()).atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    private fun Charge.invoice(): String? = (payload as? ChargePayload.LightningInvoice)?.bolt11

    private fun Charge.toExpiredSale() =
        Sale(
            id = id,
            status = SaleStatus.EXPIRED,
            amountSats = amountSats,
            fiatAmount = fiatAmount,
            isFiatEstimated = false,
            rate = rate,
            memo = memo,
            atEpochMs = createdAtEpochMs,
        )

    private companion object {
        const val FULL_REFUND_DIVISOR = 100L
    }
}
