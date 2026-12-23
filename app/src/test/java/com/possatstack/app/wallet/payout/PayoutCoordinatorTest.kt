package com.possatstack.app.wallet.payout

import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PayoutCoordinatorTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var now = 1_000L
    private val engine = FakeLightningEngine()
    private val connector = FakePayoutConnector { now }
    private val dollars = FakeStablecoinConnector(dollars = DollarAmount(5_000_000L))
    private val store = FakePayoutRecordStore()
    private val quote = FakePayoutQuote()

    private fun TestScope.coordinator() =
        fakePayoutCoordinator(connector, dollars, engine, store, backgroundScope) { now }

    private fun PayoutCoordinator.record(id: String = "payout-1") = records.value.single { it.id == id }

    private suspend fun expect(
        error: WalletError,
        block: suspend () -> Unit,
    ) {
        try {
            block()
            fail("expected $error")
        } catch (actual: WalletError) {
            assertEquals(error, actual)
        }
    }

    @Test
    fun `the record is on disk before any money moves`() =
        runTest {
            var savedBefore: List<PayoutRecord> = emptyList()
            connector.onPay = {
                savedBefore = store.records.toList()
                PayoutState(PayoutStatus.DELIVERING)
            }
            val coordinator = coordinator()
            coordinator.pay(quote)
            runCurrent()
            assertEquals("quote-1", savedBefore.single().reference)
            assertEquals(5_000_000L, savedBefore.single().dollarsBeforeMicros)
            assertEquals(PayoutStatus.PENDING, savedBefore.single().status)
            assertEquals(PayoutStatus.DELIVERING, coordinator.record().status)
            assertFalse(coordinator.hasPending())
        }

    @Test
    fun `nothing is paid when the record cannot be saved or the quote expired`() =
        runTest {
            store.saveFailure = IOException("disk full")
            val coordinator = coordinator()
            try {
                coordinator.pay(quote)
                fail("expected the disk failure")
            } catch (_: IOException) {
                assertFalse(coordinator.hasPending())
            }
            store.saveFailure = null
            expect(WalletError.QuoteExpired) { coordinator.pay(quote.copy(expiresAtEpochMs = now)) }
            runCurrent()
            assertTrue(connector.payCalls.isEmpty())
        }

    @Test
    fun `without an answer it stays in progress and blocks another withdrawal`() =
        runTest {
            connector.onPay = { throw WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK) }
            val coordinator = coordinator()
            coordinator.pay(quote)
            runCurrent()
            assertEquals(PayoutStatus.PENDING, coordinator.record().status)
            expect(WalletError.SendInProgress) { coordinator.pay(quote) }
            assertEquals(1, connector.payCalls.size)
        }

    @Test
    fun `two taps make one withdrawal`() =
        runTest {
            val answer = CompletableDeferred<PayoutState>()
            connector.onPay = { answer.await() }
            val coordinator = coordinator()
            val taps = List(2) { async { runCatching { coordinator.pay(quote) } } }
            runCurrent()
            assertEquals(1, taps.count { it.await().isSuccess })
            answer.complete(PayoutState(PayoutStatus.DELIVERING))
            runCurrent()
            assertEquals(1, connector.payCalls.size)
        }

    @Test
    fun `a clear refusal fails with its reason and allows a new one`() =
        runTest {
            connector.onPay = { throw WalletError.SendRejected(WalletError.QuoteExpired) }
            val coordinator = coordinator()
            coordinator.pay(quote)
            runCurrent()
            assertEquals(PayoutFailure.QUOTE_EXPIRED, coordinator.record().failure)
            assertEquals("payout-2", coordinator.pay(quote))
        }

    @Test
    fun `after the app dies it looks for the withdrawal and never repeats it`() =
        runTest {
            store.records += payoutRecord("old")
            connector.found["old"] = PayoutState(PayoutStatus.DELIVERING)
            val coordinator = coordinator()
            coordinator.start()
            runCurrent()
            assertEquals(PayoutStatus.DELIVERING, coordinator.record("old").status)

            connector.found["old"] = PayoutState(PayoutStatus.DELIVERED, DollarAmount(4_970_000L), "0xhash")
            connector.changes.emit(Unit)
            runCurrent()
            assertEquals(4_970_000L, coordinator.record("old").receives.micros)
            assertEquals("0xhash", store.records.single().transaction)
            assertTrue(connector.payCalls.isEmpty())
        }

    @Test
    fun `gives up only after a sync, past the quote and with the money still here`() =
        runTest {
            store.records += payoutRecord("old", createdAt = 1_000L, expiresAt = 50_000L)
            val coordinator = coordinator()
            coordinator.start()
            now = 200_000L
            connector.changes.emit(Unit)
            runCurrent()
            assertEquals(PayoutStatus.PENDING, coordinator.record("old").status)
            now = 109_999L
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(PayoutStatus.PENDING, coordinator.record("old").status)
            now = 110_000L
            connector.findFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(PayoutStatus.PENDING, coordinator.record("old").status)
            connector.findFailure = null
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(PayoutStatus.FAILED, coordinator.record("old").status)
        }

    @Test
    fun `missing dollars never look like a failed withdrawal`() =
        runTest {
            store.records += payoutRecord("old")
            dollars.dollars = DollarAmount(10_000L)
            now = 1_000_000L
            val coordinator = coordinator()
            coordinator.start()
            runCurrent()
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(PayoutStatus.UNCONFIRMED, coordinator.record("old").status)
            assertNull(coordinator.record("old").failure)
            connector.found["old"] = PayoutState(PayoutStatus.DELIVERED)
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(PayoutStatus.DELIVERED, coordinator.record("old").status)
        }

    @Test
    fun `records survive a restart`() =
        runTest {
            val file = folder.root.resolve("payouts.json")
            val record = payoutRecord("a")
            FilePayoutRecordStore(file).save(record)
            FilePayoutRecordStore(file).save(record.copy(status = PayoutStatus.DELIVERED))
            assertEquals(listOf(record.copy(status = PayoutStatus.DELIVERED)), FilePayoutRecordStore(file).all())
        }
}
