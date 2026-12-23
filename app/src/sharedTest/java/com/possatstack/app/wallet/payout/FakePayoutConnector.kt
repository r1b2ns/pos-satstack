package com.possatstack.app.wallet.payout

import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.UnsupportedKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow

data class FakePayoutRoute(
    override val network: PayoutNetwork = PayoutNetwork.POLYGON,
    override val asset: PayoutAsset = PayoutAsset.USDT,
    override val sources: Set<PayoutSource> = PayoutSource.entries.toSet(),
    override val minimum: DollarAmount = DollarAmount.ofCents(80L),
) : PayoutRoute

data class FakePayoutQuote(
    override val route: PayoutRoute = FakePayoutRoute(),
    override val address: String = "0xabc",
    override val source: PayoutSource = PayoutSource.DOLLARS,
    override val amountIn: Long = 5_000_000L,
    override val receives: DollarAmount = DollarAmount(4_980_000L),
    override val cost: DollarAmount = DollarAmount(20_000L),
    override val expiresAtEpochMs: Long = Long.MAX_VALUE / 2,
    override val reference: String = "quote-1",
) : PayoutQuote

class FakePayoutConnector(private val now: () -> Long = System::currentTimeMillis) : PayoutConnector {
    override val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val routes = mutableMapOf<String, List<PayoutRoute>>()
    val quotes = mutableListOf<PayoutQuote>()
    val payCalls = mutableListOf<Pair<PayoutQuote, String>>()
    val found = mutableMapOf<String, PayoutState>()
    var fee = DollarAmount.ofCents(4L)
    var satsPerDollar = 1_000L
    var validForMs = 60_000L
    var failure: Exception? = null
    var findFailure: Exception? = null
    var onPay: suspend (id: String) -> PayoutState = { PayoutState(PayoutStatus.DELIVERING) }

    override suspend fun routes(address: String): List<PayoutRoute> {
        failure?.let { throw it }
        return routes[address] ?: throw WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)
    }

    override suspend fun quote(
        address: String,
        route: PayoutRoute,
        source: PayoutSource,
        amountIn: Long,
    ): PayoutQuote {
        failure?.let { throw it }
        val micros = if (source == PayoutSource.DOLLARS) amountIn else amountIn * 1_000_000 / satsPerDollar
        return FakePayoutQuote(
            route = route,
            address = address,
            source = source,
            amountIn = amountIn,
            receives = DollarAmount(micros) - fee,
            cost = fee,
            expiresAtEpochMs = now() + validForMs,
            reference = "quote-${quotes.size + 1}",
        ).also { quotes += it }
    }

    override suspend fun pay(
        quote: PayoutQuote,
        id: String,
    ): PayoutState {
        payCalls += quote to id
        return onPay(id)
    }

    override suspend fun find(record: PayoutRecord): PayoutState? {
        findFailure?.let { throw it }
        return found[record.id]
    }
}

class FakePayoutRecordStore : PayoutRecordStore {
    val records = mutableListOf<PayoutRecord>()
    var saveFailure: Exception? = null

    override suspend fun save(record: PayoutRecord) {
        saveFailure?.let { throw it }
        records.removeAll { it.id == record.id }
        records += record
    }

    override suspend fun all(): List<PayoutRecord> = records.toList()

    override suspend fun clear() = records.clear()
}

fun fakePayoutCoordinator(
    connector: PayoutConnector = FakePayoutConnector(),
    dollars: StablecoinConnector = FakeStablecoinConnector(),
    engine: LightningEngine = FakeLightningEngine(),
    store: PayoutRecordStore = FakePayoutRecordStore(),
    scope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined),
    now: () -> Long = System::currentTimeMillis,
): PayoutCoordinator {
    var count = 0
    return PayoutCoordinator(connector, dollars, engine, store, scope, now) { "payout-${++count}" }
}

fun payoutRecord(
    id: String,
    status: PayoutStatus = PayoutStatus.PENDING,
    source: PayoutSource = PayoutSource.DOLLARS,
    createdAt: Long = 0L,
    expiresAt: Long = 0L,
    dollarsBefore: Long = 5_000_000L,
) = PayoutRecord(
    id = id,
    reference = "quote-$id",
    address = "0x1111111111111111111111111111111111111111",
    network = PayoutNetwork.POLYGON,
    asset = PayoutAsset.USDT,
    source = source,
    amountIn = 5_000_000L,
    receivesMicros = 4_980_000L,
    costMicros = 20_000L,
    dollarsBeforeMicros = dollarsBefore,
    createdAtEpochMs = createdAt,
    updatedAtEpochMs = createdAt,
    expiresAtEpochMs = expiresAt,
    status = status,
)
