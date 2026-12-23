package com.possatstack.app.statement

import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.history.BalanceChange
import com.possatstack.app.wallet.history.FakeWalletHistory
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.history.MovementKind
import com.possatstack.app.wallet.history.MovementStatus
import com.possatstack.app.wallet.history.micros
import com.possatstack.app.wallet.history.movement
import com.possatstack.app.wallet.history.sats
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payout.FakePayoutRecordStore
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.payout.payoutRecord
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.sendRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatementRepositoryTest {
    private val history = FakeWalletHistory()
    private val engine = FakeLightningEngine()
    private val dollars = FakeStablecoinConnector(DollarState.Available(isOn = true))
    private val charges = FakeChargeRecordStore()
    private val sends = FakeSendRecordStore()
    private val payouts = FakePayoutRecordStore()
    private val repository =
        fakeStatementRepository(history, engine, dollars, charges, sends, payouts, now = { NOW })

    private suspend fun charge(
        id: String,
        cents: Long,
    ) = charges.save(ChargeRecord("lnbc-$id", cents, "USD", "100000", "fake", NOW, NOW))

    private suspend fun all() = repository.load(StatementPeriod.ALL)

    @Test
    fun `sales use the value charged and conversions are neither in nor out`() =
        runTest {
            charge("a", 600L)
            val conversion = MovementConversion(sats(1_000L), micros(500_000L), listOf(sats(3L)))
            history.movements += movement("a", conversion = conversion)
            history.movements += movement("b", amount = sats(200L))
            history.movements +=
                movement("c", MovementKind.CONVERSION, micros(900_000L), conversion = conversion)
            val statement = all()
            assertEquals(StatementTotal(DollarAmount.ofCents(600L), sats = 200L), statement.received)
            assertTrue(statement.sent.isEmpty)
            assertEquals(StatementTotal(sats = 6L), statement.costs)
            assertEquals(
                setOf(EntryType.SALE, EntryType.CONVERSION),
                statement.entries.map { it.type }.toSet(),
            )
        }

    @Test
    fun `sales and dollars received are one sum and a sale charged in reais counts in sats`() =
        runTest {
            charge("a", 600L)
            charges.save(ChargeRecord("lnbc-old", 560L, "BRL", "560000", "fake", NOW, NOW))
            history.movements += movement("a", amount = sats(6_000L))
            history.movements += movement("old", amount = sats(1_000L))
            history.movements += movement("d", MovementKind.SPARK_RECEIVED, micros(1_250_000L))
            assertEquals(StatementTotal(DollarAmount.ofCents(725L), sats = 1_000L), all().received)
        }

    @Test
    fun `a send from dollars appears once with the value in dollars`() =
        runTest {
            val record = sendRecord("record", SendStatus.SENT, "lnbc-x", minorUnits = 1_000L)
            sends.records += record.copy(dollarMicros = 1L)
            history.movements += movement("x", MovementKind.LIGHTNING_SENT, fee = sats(4L))
            val statement = all()
            val entry = statement.entries.single()
            assertEquals("record", entry.sendId)
            assertEquals(StatementTotal(DollarAmount.ofCents(1_000L)), statement.sent)
            assertEquals(StatementTotal(sats = 4L), statement.costs)
        }

    @Test
    fun `a refund is not a common send`() =
        runTest {
            sends.records += sendRecord("x", SendStatus.SENT, minorUnits = 600L, refundOf = "sale")
            history.movements += movement("x", MovementKind.LIGHTNING_SENT)
            assertEquals(EntryType.REFUND, all().entries.single().type)
        }

    @Test
    fun `a withdrawal uses the state of its record`() =
        runTest {
            payouts.records += payoutRecord("p", PayoutStatus.REFUNDED)
            history.movements += movement("w", MovementKind.PAYOUT, micros(5_000_000L), reference = "quote-p")
            val entry = all().entries.single()
            assertEquals(EntryType.PAYOUT, entry.type)
            assertEquals(EntryStatus.RETURNED, entry.status)
        }

    @Test
    fun `a withdrawal without details in the wallet is still recognized`() =
        runTest {
            payouts.records += payoutRecord("p", PayoutStatus.UNCONFIRMED, createdAt = NOW)
            history.movements += movement("w", MovementKind.SPARK_SENT, micros(5_000_000L), at = NOW + 1_000L)
            history.movements += movement("other", MovementKind.SPARK_SENT, micros(4_000_000L), at = NOW + 1_000L)
            val entries = all().entries.associateBy { it.id }
            assertEquals(EntryStatus.UNCONFIRMED, entries.getValue("w").status)
            assertEquals(EntryType.SEND, entries.getValue("other").type)
        }

    @Test
    fun `what has no answer yet appears and what failed does not`() =
        runTest {
            sends.records += sendRecord("waiting", SendStatus.PENDING)
            sends.records += sendRecord("failed", SendStatus.FAILED)
            payouts.records += payoutRecord("p-failed", PayoutStatus.FAILED)
            history.movements += movement("m", MovementKind.LIGHTNING_SENT, status = MovementStatus.FAILED)
            val entry = all().entries.single()
            assertEquals("waiting", entry.id)
            assertEquals(EntryStatus.PENDING, entry.status)
        }

    @Test
    fun `the movements explain the balance`() =
        runTest {
            engine.addReceived(LightningPayment("a", "lnbc-a", 1_000L, null, 0L))
            history.movements += movement("a")
            assertNull(all().unexplained)
            dollars.dollars = DollarAmount(10_000L)
            assertEquals(BalanceChange(0L, DollarAmount(10_000L)), all().unexplained)
            assertNull(repository.load(StatementPeriod.MONTH).unexplained)
            history.movements += movement("p", status = MovementStatus.PENDING)
            assertNull(all().unexplained)
        }

    @Test
    fun `periods start at midnight of the shop`() =
        runTest {
            history.movements += movement("today", at = MIDNIGHT)
            history.movements += movement("yesterday", at = MIDNIGHT - 1)
            history.movements += movement("week", at = MIDNIGHT - 6 * DAY)
            history.movements += movement("old", at = MIDNIGHT - 40 * DAY)
            assertEquals(1, repository.load(StatementPeriod.TODAY).entries.size)
            assertEquals(3, repository.load(StatementPeriod.WEEK).entries.size)
            assertEquals(3, repository.load(StatementPeriod.MONTH).entries.size)
            assertEquals(4, all().entries.size)
            assertEquals("old", repository.entry("old")?.id)
        }

    private companion object {
        const val DAY = 86_400_000L
        const val MIDNIGHT = 1_798_081_200_000L
        const val NOW = MIDNIGHT + 10 * 3_600_000L
    }
}
