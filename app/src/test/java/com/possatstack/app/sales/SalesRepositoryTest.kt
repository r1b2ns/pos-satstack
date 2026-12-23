package com.possatstack.app.sales

import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.ChargeStatus
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payment.FakePaymentOrchestrator
import com.possatstack.app.wallet.payment.PaymentMethod
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.fakeSendCoordinator
import com.possatstack.app.wallet.send.sendRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId

class SalesRepositoryTest {
    private val engine = FakeLightningEngine()
    private val orchestrator = FakePaymentOrchestrator()
    private val records = FakeChargeRecordStore()
    private val rates = FakeExchangeRateProvider()
    private val sends = FakeSendRecordStore()
    private val connector = FakeStablecoinConnector()
    private val repository =
        SalesRepository(
            engine = engine,
            orchestrator = orchestrator,
            records = records,
            rates = rates,
            settings = FakeStoreSettings(),
            sends = fakeSendCoordinator(engine, sends),
            connector = connector,
            now = { NOW },
            zone = { ZoneId.of("America/Sao_Paulo") },
        )

    private fun usd(cents: Long) = FiatAmount(cents, CurrencyCode.USD)

    private fun receive(
        id: String,
        at: Long = NOW,
        sats: Long = 893L,
        memo: String? = null,
    ) = engine.addReceived(LightningPayment(id, "ln-$id", sats, memo, at))

    private suspend fun record(
        id: String,
        cents: Long,
    ) = records.save(ChargeRecord("ln-$id", cents, "USD", "100000", "fake", NOW, NOW))

    @Test
    fun `a sale keeps the value charged even when the rate changes`() =
        runTest {
            receive("a", memo = "Coffee")
            record("a", 500L)
            rates.dollarPrice = BigDecimal("120000")

            val sale = repository.today().sales.single()
            assertEquals(usd(500), sale.fiatAmount)
            assertEquals(BigDecimal("100000"), sale.rate?.btcPrice)
            assertEquals("Coffee", sale.memo)
            assertFalse(sale.isFiatEstimated)
            assertEquals(0, rates.requestCount)
        }

    @Test
    fun `the day starts at local midnight`() =
        runTest {
            receive("yesterday", at = MIDNIGHT - 1)
            receive("first", at = MIDNIGHT)
            receive("last", at = NOW)
            listOf("yesterday", "first", "last").forEach { record(it, 500L) }

            val day = repository.today()
            assertEquals(listOf("last", "first"), day.sales.map { it.id })
            assertEquals(2, day.paidCount)
            assertEquals(usd(1_000), day.total)
        }

    @Test
    fun `a payment without a record is estimated with the current rate`() =
        runTest {
            receive("a", sats = 1_000L)
            val sale = repository.today().sales.single()
            assertTrue(sale.isFiatEstimated)
            assertEquals(usd(100), sale.fiatAmount)
        }

    @Test
    fun `the total is unknown when a payment has no value in dollars`() =
        runTest {
            receive("a")
            record("a", 500L)
            receive("b")
            rates.failure = RuntimeException("offline")
            val day = repository.today()
            assertNull(day.total)
            assertEquals(2, day.paidCount)
        }

    @Test
    fun `a sale charged in reais keeps its value and stays out of a total in dollars`() =
        runTest {
            receive("a")
            record("a", 500L)
            receive("old")
            records.save(ChargeRecord("ln-old", 500L, "BRL", "560000", "fake", NOW, NOW))
            assertEquals(FiatAmount(500L, CurrencyCode.BRL), repository.sale("old")?.fiatAmount)
            assertNull(repository.today().total)
        }

    @Test
    fun `expired charges are listed but not counted`() =
        runTest {
            orchestrator.createdAtEpochMs = NOW - 1
            val expired = orchestrator.createCharge(PaymentMethod.Lightning, usd(300), "Tea")
            orchestrator.emitStatus(expired.id, ChargeStatus.Expired)
            receive("a")
            record("a", 500L)

            val day = repository.today()
            assertEquals(listOf(SaleStatus.PAID, SaleStatus.EXPIRED), day.sales.map { it.status })
            assertEquals(usd(500), day.total)
            assertEquals(1, day.paidCount)
            assertEquals(day.sales.last(), repository.sale(expired.id))
        }

    @Test
    fun `an empty day totals zero`() =
        runTest {
            assertEquals(SalesDay(emptyList(), 0, usd(0)), repository.today())
        }

    @Test
    fun `balance works without a rate`() =
        runTest {
            receive("a", sats = 1_000L)
            assertEquals(LightningBalance(1_000L, usd(100), DollarAmount.ZERO), repository.balance())
            rates.failure = RuntimeException("offline")
            assertEquals(LightningBalance(1_000L, null, DollarAmount.ZERO), repository.balance())
        }

    @Test
    fun `balance adds dollars, and survives without them`() =
        runTest {
            receive("a", sats = 1_000L)
            connector.dollars = DollarAmount.ofCents(200L)
            val balance = repository.balance()
            assertEquals(LightningBalance(1_000L, usd(100 + 200), DollarAmount.ofCents(200L)), balance)
            assertFalse(balance.isEmpty)
            connector.goOffline()
            assertEquals(LightningBalance(1_000L, usd(100), null), repository.balance())
        }

    @Test
    fun `an engine failure reaches the caller`() =
        runTest {
            engine.callFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NOT_STARTED)
            try {
                repository.today()
                fail("Expected WalletError.LightningUnavailable")
            } catch (error: WalletError.LightningUnavailable) {
                assertEquals(LightningUnavailableReason.NOT_STARTED, error.reason)
            }
        }

    private fun refund(
        id: String,
        cents: Long,
        status: SendStatus = SendStatus.SENT,
    ) {
        sends.records += sendRecord(id, status, minorUnits = cents, refundOf = "a")
    }

    @Test
    fun `a partial refund leaves the rest available and does not change the day total`() =
        runTest {
            receive("a")
            record("a", 500L)
            refund("r1", 200L)
            val day = repository.today()
            val sale = day.sales.single()
            assertEquals(SaleRefund(usd(200), isFull = false, isPending = false), sale.refund)
            assertEquals(usd(300), sale.refundable)
            assertEquals(usd(500), day.total)
        }

    @Test
    fun `a full refund cannot be repeated, even while it is in progress`() =
        runTest {
            receive("a")
            record("a", 500L)
            refund("r1", 200L)
            refund("r2", 296L, SendStatus.PENDING)
            val sale = repository.today().sales.single()
            assertEquals(SaleRefund(usd(496), isFull = true, isPending = true), sale.refund)
            assertNull(sale.refundable)
        }

    @Test
    fun `a refund that failed does not count`() =
        runTest {
            receive("a")
            record("a", 500L)
            refund("r1", 500L, SendStatus.FAILED)
            val sale = repository.today().sales.single()
            assertNull(sale.refund)
            assertEquals(usd(500), sale.refundable)
        }

    @Test
    fun `a sale from another day opens with what was recorded and is never estimated`() =
        runTest {
            val lastWeek = NOW - 7 * 86_400_000L
            receive("recorded", at = lastWeek)
            record("recorded", 600L)
            receive("unknown", at = lastWeek)
            assertTrue(repository.today().sales.isEmpty())
            assertEquals(usd(600L), repository.sale("recorded")?.fiatAmount)
            val unknown = requireNotNull(repository.sale("unknown"))
            assertNull(unknown.fiatAmount)
            assertFalse(unknown.isFiatEstimated)
            assertNull(repository.sale("missing"))
        }

    private companion object {
        val MIDNIGHT = Instant.parse("2026-12-22T03:00:00Z").toEpochMilli()
        val NOW = Instant.parse("2026-12-22T18:33:00Z").toEpochMilli()
    }
}
