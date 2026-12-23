package com.possatstack.app.wallet.send

import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.lightning.SentPayment
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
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
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class SendCoordinatorTest {
    private var now = 1_000L
    private val engine = FakeLightningEngine(now = { now })
    private val store = FakeSendRecordStore()
    private val charges = FakeChargeRecordStore()
    private val target = SendTarget.Invoice("lnbc1", 100L, "lunch", 600_000L)
    private val details = SendDetails(input = "lnbc1")

    private fun TestScope.coordinator() = fakeSendCoordinator(engine, store, charges, backgroundScope) { now }

    private suspend fun SendCoordinator.pay(invoice: String = "lnbc1"): String =
        send(quote(target.copy(bolt11 = invoice), 100L), details)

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

    private fun SendCoordinator.record(id: String = "send-1") = records.value.single { it.id == id }

    @Test
    fun `the record is on disk before the engine is called`() =
        runTest {
            var savedBeforeSending: List<SendRecord> = emptyList()
            engine.onSend = {
                savedBeforeSending = store.records.toList()
                SendState(SendStatus.SENT, 3L)
            }
            val coordinator = coordinator()
            val id = coordinator.pay()
            runCurrent()
            assertEquals(listOf(id), savedBeforeSending.map { it.id })
            assertEquals(SendStatus.PENDING, savedBeforeSending.single().status)
            assertEquals(SendStatus.SENT, store.records.single().status)
            assertEquals(id, engine.sendCalls.single().second)
        }

    @Test
    fun `nothing is sent when the record cannot be saved`() =
        runTest {
            store.saveFailure = IOException("disk full")
            val coordinator = coordinator()
            try {
                coordinator.pay()
                fail("expected the disk failure")
            } catch (exception: IOException) {
                assertEquals("disk full", exception.message)
            }
            runCurrent()
            assertTrue(engine.sendCalls.isEmpty())
            assertFalse(coordinator.hasPending())
        }

    @Test
    fun `an error without an answer keeps the send in progress and blocks the invoice`() =
        runTest {
            engine.onSend = { throw WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK) }
            val coordinator = coordinator()
            coordinator.pay()
            runCurrent()
            assertEquals(SendStatus.PENDING, coordinator.record().status)
            assertTrue(coordinator.hasPending())
            expect(WalletError.AlreadyPaid) { coordinator.pay("LNBC1") }
        }

    @Test
    fun `a rejected send fails with its reason and a new try gets a new id`() =
        runTest {
            engine.onSend = { throw WalletError.SendRejected(WalletError.FeeChanged) }
            val coordinator = coordinator()
            coordinator.pay()
            runCurrent()
            assertEquals(SendFailure.FEE_CHANGED, coordinator.record().failure)
            engine.onSend = { SendState(SendStatus.SENT, 3L) }
            assertEquals("send-2", coordinator.pay())
            runCurrent()
            assertEquals(listOf("send-1", "send-2"), engine.sendCalls.map { it.second })
        }

    @Test
    fun `two taps make one send`() =
        runTest {
            val answer = CompletableDeferred<SendState>()
            engine.onSend = { answer.await() }
            val coordinator = coordinator()
            val quote = coordinator.quote(target, 100L)
            val first = async { runCatching { coordinator.send(quote, details) } }
            val second = async { runCatching { coordinator.send(quote, details) } }
            runCurrent()
            assertEquals(1, listOf(first.await(), second.await()).count { it.isSuccess })
            expect(WalletError.SendInProgress) { coordinator.pay("lnbc2") }
            answer.complete(SendState(SendStatus.SENT, 3L))
            runCurrent()
            assertEquals(1, engine.sendCalls.size)
        }

    @Test
    fun `after the app dies it checks the send and never repeats it`() =
        runTest {
            store.records += sendRecord("old", SendStatus.PENDING, invoice = "lnbc1")
            engine.sendStates["old"] = SendState(SendStatus.SENT, 5L)
            val coordinator = coordinator()
            coordinator.start()
            runCurrent()
            assertEquals(SendStatus.SENT, coordinator.record("old").status)
            assertEquals(5L, coordinator.record("old").feeSats)
            assertTrue(engine.sendCalls.isEmpty())
            assertFalse(coordinator.hasPending())
        }

    @Test
    fun `a send nobody knows fails only after a sync and some time`() =
        runTest {
            store.records += sendRecord("old", SendStatus.PENDING, createdAt = 1_000L)
            now = 100_000L
            val coordinator = coordinator()
            coordinator.start()
            runCurrent()
            assertEquals(SendStatus.PENDING, coordinator.record("old").status)

            now = 30_000L
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(SendStatus.PENDING, coordinator.record("old").status)

            now = 61_000L
            engine.findFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(SendStatus.PENDING, coordinator.record("old").status)

            engine.findFailure = null
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(SendStatus.FAILED, coordinator.record("old").status)
        }

    @Test
    fun `a sync does not judge the send that is still running`() =
        runTest {
            engine.onSend = { CompletableDeferred<SendState>().await() }
            val coordinator = coordinator()
            coordinator.start()
            coordinator.pay()
            runCurrent()
            now += 120_000L
            engine.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(SendStatus.PENDING, coordinator.record().status)
        }

    @Test
    fun `events settle a send, and sent is final`() =
        runTest {
            engine.onSend = { SendState(SendStatus.PENDING, 3L) }
            val coordinator = coordinator()
            coordinator.start()
            coordinator.pay()
            runCurrent()
            engine.emit(LightningEvent.PaymentSent("other", 1L))
            engine.emit(LightningEvent.PaymentSendFailed("send-1"))
            runCurrent()
            assertEquals(SendFailure.NOT_DELIVERED, coordinator.record().failure)
            engine.emit(LightningEvent.PaymentSent("send-1", 2L))
            engine.emit(LightningEvent.PaymentSendFailed("send-1"))
            runCurrent()
            assertEquals(SendStatus.SENT, coordinator.record().status)
            assertNull(coordinator.record().failure)
            assertEquals(2L, store.records.single().feeSats)
        }

    @Test
    fun `refuses expired, own and already paid invoices`() =
        runTest {
            charges.records += ChargeRecord("lnbcmine", 1L, "BRL", "1", "fake", 0L, 0L)
            engine.targets["old"] = target.copy(expiresAtEpochMs = now)
            engine.targets["mine"] = target.copy(bolt11 = "LNBCMINE")
            engine.targets["paid"] = target.copy(bolt11 = "lnbcpaid")
            engine.targets["failed"] = target.copy(bolt11 = "lnbcfailed")
            engine.sendStates["lnbcpaid"] = SendState(SendStatus.SENT)
            engine.sendStates["lnbcfailed"] = SendState(SendStatus.FAILED)
            val coordinator = coordinator()
            expect(WalletError.InvoiceExpired) { coordinator.read("old") }
            expect(WalletError.OwnInvoice) { coordinator.read("mine") }
            expect(WalletError.AlreadyPaid) { coordinator.read("paid") }
            assertEquals("lnbcfailed", (coordinator.read("failed") as SendTarget.Invoice).bolt11)
        }

    @Test
    fun `an invoice that expires on the review screen is not sent`() =
        runTest {
            val coordinator = coordinator()
            val quote = coordinator.quote(target, 100L)
            now = 600_000L
            expect(WalletError.InvoiceExpired) { coordinator.send(quote, details) }
            assertTrue(store.records.isEmpty())
        }

    @Test
    fun `an address only takes amounts inside its limits`() =
        runTest {
            val address = SendTarget.Address("a@b.c", "a@b.c", "b.c", 10L, 20L)
            val coordinator = coordinator()
            expect(WalletError.AmountOutOfRange) { coordinator.quote(address, 9L) }
            expect(WalletError.AmountOutOfRange) { coordinator.quote(address, 21L) }
            assertEquals(20L, coordinator.quote(address, 20L).amountSats)
        }

    @Test
    fun `history adds what the wallet knows and the app does not`() =
        runTest {
            store.records += sendRecord("a", SendStatus.SENT, createdAt = 5L)
            engine.sent =
                listOf(
                    SentPayment("a", null, 100L, 3L, SendStatus.SENT, null, 5L),
                    SentPayment("restored", "ln", 40L, 1L, SendStatus.SENT, "rent", 9L),
                )
            val coordinator = coordinator()
            assertEquals(listOf("restored", "a"), coordinator.history().map { it.id })
            engine.callFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
            assertEquals(listOf("a"), coordinator.history().map { it.id })
        }

    @Test
    fun `a send paid from dollars is settled by its invoice and listed once`() =
        runTest {
            engine.dollarCost = DollarAmount.ofCents(10L)
            engine.onSend = { SendState(SendStatus.PENDING, 3L) }
            val coordinator = coordinator()
            coordinator.start()
            coordinator.pay()
            runCurrent()
            assertEquals(100_000L, store.records.single().dollarMicros)
            engine.emit(LightningEvent.PaymentSent("sdk-id", 2L, "other"))
            runCurrent()
            assertEquals(SendStatus.PENDING, coordinator.record().status)
            engine.emit(LightningEvent.PaymentSent("sdk-id", 2L, "lnbc1"))
            runCurrent()
            assertEquals(SendStatus.SENT, coordinator.record().status)
            engine.sent = listOf(SentPayment("sdk-id", "lnbc1", 100L, 2L, SendStatus.SENT, null, 5L))
            assertEquals(listOf("send-1"), coordinator.history().map { it.id })
        }
}
