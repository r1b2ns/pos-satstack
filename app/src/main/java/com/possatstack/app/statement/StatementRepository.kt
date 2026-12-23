package com.possatstack.app.statement

import com.possatstack.app.store.StoreSettings
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.dollar.balanceOrNull
import com.possatstack.app.wallet.history.BalanceChange
import com.possatstack.app.wallet.history.MovementAmount
import com.possatstack.app.wallet.history.MovementKind
import com.possatstack.app.wallet.history.MovementStatus
import com.possatstack.app.wallet.history.WalletHistory
import com.possatstack.app.wallet.history.WalletMovement
import com.possatstack.app.wallet.history.balanceChange
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.payment.ChargeRecordStore
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.payout.PayoutRecord
import com.possatstack.app.wallet.payout.PayoutSource
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.send.SendCoordinator
import com.possatstack.app.wallet.send.SendRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class StatementPeriod(val days: Long?) { TODAY(1), WEEK(7), MONTH(30), ALL(null) }

enum class EntryType { SALE, RECEIPT, SEND, REFUND, CONVERSION, CONVERSION_RETURNED, PAYOUT, OTHER }

enum class EntryStatus { DONE, PENDING, RETURNED, UNCONFIRMED }

data class StatementEntry(
    val id: String,
    val type: EntryType,
    val status: EntryStatus,
    val isIncoming: Boolean,
    val amount: MovementAmount,
    val atEpochMs: Long,
    val fiat: FiatAmount? = null,
    val description: String? = null,
    val movement: WalletMovement? = null,
    val sendId: String? = null,
    val payout: PayoutRecord? = null,
)

data class StatementTotal(
    val fiat: FiatAmount? = null,
    val dollars: DollarAmount = DollarAmount.ZERO,
    val sats: Long = 0,
) {
    val isEmpty: Boolean
        get() = (fiat == null || fiat.minorUnits == 0L) && dollars == DollarAmount.ZERO && sats == 0L
}

data class Statement(
    val entries: List<StatementEntry>,
    val balance: BalanceChange,
    val received: StatementTotal,
    val sent: StatementTotal,
    val costs: StatementTotal,
    val unexplained: BalanceChange?,
)

@Singleton
class StatementRepository internal constructor(
    private val history: WalletHistory,
    private val engine: LightningEngine,
    private val dollars: StablecoinConnector,
    private val charges: ChargeRecordStore,
    private val sends: SendCoordinator,
    private val payouts: PayoutCoordinator,
    private val settings: StoreSettings,
    private val now: () -> Long,
    private val zone: () -> ZoneId,
) {
    @Inject
    constructor(
        history: WalletHistory,
        engine: LightningEngine,
        dollars: StablecoinConnector,
        charges: ChargeRecordStore,
        sends: SendCoordinator,
        payouts: PayoutCoordinator,
        settings: StoreSettings,
    ) : this(
        history = history,
        engine = engine,
        dollars = dollars,
        charges = charges,
        sends = sends,
        payouts = payouts,
        settings = settings,
        now = System::currentTimeMillis,
        zone = ZoneId::systemDefault,
    )

    val changes: Flow<Unit> =
        merge(history.changes, sends.records.drop(1).map { }, payouts.records.drop(1).map { })

    val isStarting: Boolean
        get() = engine.state.value.let { it == LightningEngineState.Starting || it == LightningEngineState.Stopped }

    suspend fun load(period: StatementPeriod): Statement {
        val since = since(period)
        val movements = history.movements(since)
        val entries = entries(movements, since)
        val balance = BalanceChange(engine.balanceSats(), dollars.balanceOrNull() ?: DollarAmount.ZERO)
        return Statement(
            entries = entries,
            balance = balance,
            received = total(entries.filter { it.isReceived() }.map { it.fiat to it.amount }),
            sent = total(entries.filter { it.isSent() }.map { it.fiat to it.amount }),
            costs = total(entries.flatMap { it.costs() }.map { null to it }),
            unexplained = if (period == StatementPeriod.ALL) unexplained(movements, balance) else null,
        )
    }

    suspend fun entry(id: String): StatementEntry? = entries(history.movements(0), 0).firstOrNull { it.id == id }

    private suspend fun entries(
        movements: List<WalletMovement>,
        since: Long,
    ): List<StatementEntry> {
        val charged = charges.byInvoice()
        val sent = sends.history()
        val withdrawals = payouts.history()
        val usedSends = mutableSetOf<String>()
        val usedPayouts = mutableSetOf<String>()
        val fromWallet =
            movements.filter { it.status != MovementStatus.FAILED }.map { movement ->
                val payout = withdrawals.firstOrNull { it.id !in usedPayouts && it.matches(movement) }
                val send = if (payout == null) sent.matching(movement) else null
                payout?.let { usedPayouts += it.id }
                send?.let { usedSends += it.id }
                when {
                    payout != null -> payout.toEntry(movement)
                    send != null -> send.toEntry(movement)
                    else -> movement.toEntry(charged[movement.invoice]?.fiatAmount)
                }
            }
        val waitingSends =
            sent.filter { it.id !in usedSends && it.status == SendStatus.PENDING && it.createdAtEpochMs >= since }
        val waitingPayouts =
            withdrawals.filter {
                it.id !in usedPayouts && it.status != PayoutStatus.FAILED && it.createdAtEpochMs >= since
            }
        return (fromWallet + waitingSends.map { it.toEntry(null) } + waitingPayouts.map { it.toEntry(null) })
            .sortedByDescending { it.atEpochMs }
    }

    private fun List<SendRecord>.matching(movement: WalletMovement): SendRecord? {
        if (movement.isIncoming || movement.kind == MovementKind.PAYOUT) return null
        val same = filter { it.id == movement.id || (movement.invoice != null && it.invoice == movement.invoice) }
        return same.firstOrNull { it.status != SendStatus.FAILED && it.hasDetails() }
            ?: same.firstOrNull { it.status != SendStatus.FAILED }
    }

    private fun SendRecord.hasDetails(): Boolean = fiatAmount != null || refundOf != null || dollars != null

    private fun PayoutRecord.matches(movement: WalletMovement): Boolean {
        if (movement.isIncoming || movement.kind == MovementKind.CONVERSION) return false
        if (movement.id == id || movement.reference == reference) return true
        val isUntracked = movement.kind == MovementKind.SPARK_SENT && source == PayoutSource.DOLLARS
        return isUntracked && movement.amount == MovementAmount.Dollar(DollarAmount(amountIn)) &&
            movement.atEpochMs - createdAtEpochMs in -CLOCK_SLACK_MS..UNTRACKED_WINDOW_MS
    }

    private fun WalletMovement.toEntry(fiat: FiatAmount?): StatementEntry =
        StatementEntry(
            id = id,
            type =
                when (kind) {
                    MovementKind.LIGHTNING_RECEIVED -> EntryType.SALE
                    MovementKind.SPARK_RECEIVED, MovementKind.ONCHAIN_RECEIVED -> EntryType.RECEIPT
                    MovementKind.LIGHTNING_SENT, MovementKind.SPARK_SENT, MovementKind.ONCHAIN_SENT -> EntryType.SEND
                    MovementKind.CONVERSION -> EntryType.CONVERSION
                    MovementKind.CONVERSION_RETURNED -> EntryType.CONVERSION_RETURNED
                    MovementKind.PAYOUT -> EntryType.PAYOUT
                    MovementKind.OTHER -> EntryType.OTHER
                },
            status = if (status == MovementStatus.PENDING) EntryStatus.PENDING else EntryStatus.DONE,
            isIncoming = isIncoming,
            amount = amount,
            atEpochMs = atEpochMs,
            fiat = fiat,
            description = description,
            movement = this,
        )

    private fun SendRecord.toEntry(movement: WalletMovement?): StatementEntry =
        StatementEntry(
            id = movement?.id ?: id,
            type = if (refundOf == null) EntryType.SEND else EntryType.REFUND,
            status = if (status == SendStatus.PENDING) EntryStatus.PENDING else EntryStatus.DONE,
            isIncoming = false,
            amount = movement?.amount ?: MovementAmount.Bitcoin(amountSats),
            atEpochMs = movement?.atEpochMs ?: createdAtEpochMs,
            fiat = fiatAmount,
            description = recipient ?: description,
            movement = movement,
            sendId = id,
        )

    private fun PayoutRecord.toEntry(movement: WalletMovement?): StatementEntry =
        StatementEntry(
            id = movement?.id ?: id,
            type = EntryType.PAYOUT,
            status =
                when (status) {
                    PayoutStatus.PENDING, PayoutStatus.DELIVERING, PayoutStatus.REFUNDING -> EntryStatus.PENDING
                    PayoutStatus.DELIVERED -> EntryStatus.DONE
                    PayoutStatus.REFUNDED -> EntryStatus.RETURNED
                    PayoutStatus.UNCONFIRMED, PayoutStatus.FAILED -> EntryStatus.UNCONFIRMED
                },
            isIncoming = false,
            amount =
                movement?.amount
                    ?: when (source) {
                        PayoutSource.DOLLARS -> MovementAmount.Dollar(DollarAmount(amountIn))
                        PayoutSource.BITCOIN -> MovementAmount.Bitcoin(amountIn)
                    },
            atEpochMs = movement?.atEpochMs ?: createdAtEpochMs,
            movement = movement,
            payout = this,
        )

    private fun StatementEntry.isReceived(): Boolean =
        isIncoming && type != EntryType.CONVERSION && type != EntryType.CONVERSION_RETURNED

    private fun StatementEntry.isSent(): Boolean =
        !isIncoming && type != EntryType.CONVERSION && type != EntryType.CONVERSION_RETURNED

    private fun StatementEntry.costs(): List<MovementAmount> =
        listOfNotNull(
            movement?.fee,
            payout?.takeIf { status == EntryStatus.DONE }?.let { MovementAmount.Dollar(it.cost) },
        ) + movement?.conversion?.fees.orEmpty()

    private fun total(parts: List<Pair<FiatAmount?, MovementAmount>>): StatementTotal {
        val currency = settings.profile.value?.currency ?: CurrencyCode.BRL
        var minorUnits = 0L
        var change = BalanceChange()
        parts.forEach { (fiat, amount) ->
            when {
                fiat != null && fiat.currency == currency -> minorUnits += fiat.minorUnits
                amount is MovementAmount.Bitcoin -> change += BalanceChange(sats = amount.sats)
                amount is MovementAmount.Dollar -> change += BalanceChange(dollars = amount.amount)
            }
        }
        return StatementTotal(FiatAmount(minorUnits, currency).takeIf { minorUnits > 0 }, change.dollars, change.sats)
    }

    private fun unexplained(
        movements: List<WalletMovement>,
        balance: BalanceChange,
    ): BalanceChange? {
        if (movements.any { it.status == MovementStatus.PENDING }) return null
        val explained = movements.fold(BalanceChange()) { sum, movement -> sum + movement.balanceChange }
        return (balance - explained).takeIf { it != BalanceChange() }
    }

    private fun since(period: StatementPeriod): Long {
        val days = period.days ?: return 0
        val zoneId = zone()
        return Instant.ofEpochMilli(now()).atZone(zoneId).toLocalDate().minusDays(days - 1)
            .atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    private companion object {
        const val CLOCK_SLACK_MS = 120_000L
        const val UNTRACKED_WINDOW_MS = 600_000L
    }
}
