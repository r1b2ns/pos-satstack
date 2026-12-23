package com.possatstack.app.wallet.payout

import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AutoPayoutsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 10_000_000L
    private val engine = FakeLightningEngine()
    private val connector = FakePayoutConnector { now }
    private val dollars =
        FakeStablecoinConnector(DollarState.Available(isOn = true), DollarAmount(25_123_456L))
    private val delivered = payoutRecord("old", PayoutStatus.DELIVERED)
    private val payoutStore = FakePayoutRecordStore().apply { records += delivered }
    private val ruleStore = FakeAutoPayoutRuleStore()
    private val threshold = DollarAmount.ofCents(2_000L)

    init {
        connector.routes[delivered.address] = listOf(FakePayoutRoute(PayoutNetwork.BASE), FakePayoutRoute())
        connector.onPay = { PayoutState(PayoutStatus.DELIVERED) }
    }

    private fun TestScope.start(): AutoPayouts {
        val payouts = fakePayoutCoordinator(connector, dollars, engine, payoutStore, backgroundScope) { now }
        return fakeAutoPayouts(
            connector = connector,
            payouts = payouts,
            dollars = dollars,
            engine = engine,
            store = ruleStore,
            scope = backgroundScope,
            now = { now },
        ).also { it.start() }
    }

    private fun rule(createdAt: Long = 0L) =
        AutoPayoutRule(delivered.address, delivered.network, delivered.asset, threshold.micros, createdAt)

    private suspend fun TestScope.sync() {
        runCurrent()
        engine.emit(LightningEvent.Synced)
        runCurrent()
    }

    @Test
    fun `it is off until someone turns it on`() =
        runTest {
            val auto = start()
            sync()
            assertNull(auto.rule.value)
            assertTrue(connector.quotes.isEmpty())
        }

    @Test
    fun `above the threshold everything goes to the chosen destination`() =
        runTest {
            val auto = start()
            auto.turnOn(delivered.destination, threshold)
            sync()
            val quote = connector.payCalls.single().first
            assertEquals(25_123_456L, quote.amountIn)
            assertEquals(delivered.address, quote.address)
            assertEquals(PayoutNetwork.POLYGON, quote.route.network)
            assertTrue(payoutStore.records.last().isAutomatic)
        }

    @Test
    fun `below the threshold or with the option off nothing leaves`() =
        runTest {
            ruleStore.rule = rule()
            dollars.dollars = DollarAmount(19_999_999L)
            start()
            sync()
            dollars.dollars = DollarAmount(25_000_000L)
            dollars.state.value = DollarState.Available(isOn = false)
            sync()
            assertTrue(connector.quotes.isEmpty())
        }

    @Test
    fun `only a destination that already received can be chosen`() =
        runTest {
            val auto = start()
            val unknown = delivered.destination.copy(network = PayoutNetwork.BASE)
            assertTrue(runCatching { auto.turnOn(unknown, threshold) }.isFailure)
            assertTrue(runCatching { auto.turnOn(delivered.destination, DollarAmount.ofCents(100L)) }.isFailure)
            assertNull(ruleStore.rule)
            assertNull(auto.rule.value)
        }

    @Test
    fun `an expensive withdrawal waits`() =
        runTest {
            ruleStore.rule = rule()
            connector.fee = DollarAmount.ofCents(143L)
            val auto = start()
            sync()
            assertTrue(connector.payCalls.isEmpty())
            assertTrue(auto.isCostTooHigh.value)
            connector.fee = DollarAmount.ofCents(4L)
            sync()
            assertEquals(1, connector.payCalls.size)
            assertFalse(auto.isCostTooHigh.value)
        }

    @Test
    fun `it waits an hour between withdrawals`() =
        runTest {
            ruleStore.rule = rule()
            start()
            sync()
            sync()
            assertEquals(1, connector.payCalls.size)
            now += AutoPayouts.PAUSE_BETWEEN_MS
            sync()
            assertEquals(2, connector.payCalls.size)
        }

    @Test
    fun `an open withdrawal holds the next one`() =
        runTest {
            ruleStore.rule = rule()
            connector.onPay = { PayoutState(PayoutStatus.DELIVERING) }
            start()
            sync()
            now += 5 * AutoPayouts.PAUSE_BETWEEN_MS
            sync()
            assertEquals(1, connector.payCalls.size)
        }

    @Test
    fun `it pauses when the money came back or keeps failing`() =
        runTest {
            fun automatic(
                id: String,
                status: PayoutStatus,
            ) = payoutRecord(id, status, createdAt = 5L).copy(isAutomatic = true)
            val failures = List(3) { automatic("f$it", PayoutStatus.FAILED) }
            assertNull(rule().pauseReason(failures.take(2)))
            assertEquals(AutoPayoutPause.FAILING, rule().pauseReason(failures))
            assertEquals(
                AutoPayoutPause.NOT_CONFIRMED,
                rule().pauseReason(listOf(automatic("u", PayoutStatus.UNCONFIRMED))),
            )
            assertNull(rule(createdAt = 6L).pauseReason(failures))

            ruleStore.rule = rule()
            payoutStore.records += automatic("r", PayoutStatus.REFUNDED)
            start()
            sync()
            assertTrue(connector.payCalls.isEmpty())
        }

    @Test
    fun `turning off during a quote keeps the money`() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val slow =
                object : PayoutConnector by connector {
                    override suspend fun routes(address: String): List<PayoutRoute> {
                        gate.await()
                        return connector.routes(address)
                    }
                }
            ruleStore.rule = rule()
            val payouts = fakePayoutCoordinator(connector, dollars, engine, payoutStore, backgroundScope) { now }
            val auto =
                fakeAutoPayouts(
                    slow,
                    payouts,
                    dollars = dollars,
                    engine = engine,
                    store = ruleStore,
                    scope = backgroundScope,
                )
            auto.start()
            sync()
            val turningOff = launch { auto.turnOff() }
            runCurrent()
            gate.complete(Unit)
            turningOff.join()
            runCurrent()
            assertEquals(1, connector.quotes.size)
            assertTrue(connector.payCalls.isEmpty())
            assertNull(ruleStore.rule)
        }

    @Test
    fun `the rule survives a restart and is cleared from disk`() =
        runTest {
            val file = File(folder.root, "rule.json")
            FileAutoPayoutRuleStore(file).save(rule())
            assertEquals(rule(), FileAutoPayoutRuleStore(file).load())
            FileAutoPayoutRuleStore(file).clear()
            assertNull(FileAutoPayoutRuleStore(file).load())
        }
}
