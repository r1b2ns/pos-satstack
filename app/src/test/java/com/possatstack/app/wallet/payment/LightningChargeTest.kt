package com.possatstack.app.wallet.payment

import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class LightningChargeTest {
    private val fiveReais = FiatAmount(500, CurrencyCode.BRL)

    private class Fixture(scope: TestScope) {
        private val now = { START_MS + scope.testScheduler.currentTime }
        val onChain = FakeOnChainWalletEngine()
        val lightning = FakeLightningEngine(now = now)
        val rates = FakeExchangeRateProvider(now = now)
        val records = FakeChargeRecordStore()
        val orchestrator =
            DefaultPaymentOrchestrator(
                engine = onChain,
                lightningEngine = lightning,
                rateProvider = rates,
                chargeRecords = records,
                scope = scope.backgroundScope,
                pollIntervalMs = Long.MAX_VALUE,
                now = now,
            )

        suspend fun charge(
            amount: FiatAmount,
            memo: String? = null,
        ) = orchestrator.createCharge(PaymentMethod.Lightning, amount, memo)

        suspend fun status(charge: Charge) = orchestrator.chargeStatus(charge.id).first()
    }

    private fun lightningTest(block: suspend TestScope.(Fixture) -> Unit) =
        runTest {
            val fixture = Fixture(this)
            runCurrent()
            block(fixture)
        }

    private fun Charge.bolt11() = (payload as ChargePayload.LightningInvoice).bolt11

    private fun Charge.received(
        paymentId: String = "payment-1",
        atEpochMs: Long = 42L,
    ) = LightningEvent.PaymentReceived(paymentId, bolt11(), amountSats, atEpochMs)

    private suspend fun assertRateUnavailable(block: suspend () -> Unit): WalletError.RateUnavailable {
        try {
            block()
        } catch (error: WalletError.RateUnavailable) {
            return error
        }
        throw AssertionError("Expected WalletError.RateUnavailable")
    }

    @Test
    fun `creates a pending charge with amount rate and expiry`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais, "Coffee")

            assertEquals(PaymentMethod.Lightning, charge.method)
            assertEquals(893L, charge.amountSats)
            assertEquals(fiveReais, charge.fiatAmount)
            assertEquals(f.rates.current(), charge.rate)
            assertEquals("Coffee", charge.memo)
            assertEquals(START_MS + 600_000L, charge.expiresAtEpochMs)
            assertEquals(
                listOf(FakeLightningEngine.InvoiceRequest(893L, "Coffee", 600)),
                f.lightning.invoiceRequests,
            )
            assertSame(charge, f.orchestrator.getCharge(charge.id))
            assertEquals(ChargeStatus.Pending, f.status(charge))
        }

    @Test
    fun `records what was charged so the sale keeps its value in reais`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais)

            val record = f.records.records.single()
            assertEquals(charge.bolt11(), record.invoice)
            assertEquals(fiveReais, record.fiatAmount)
            assertEquals(charge.rate, record.rate)
            assertEquals(START_MS, record.createdAtEpochMs)
        }

    @Test
    fun `failing to record does not block the charge`() =
        lightningTest { f ->
            f.records.saveFailure = java.io.IOException("disk full")
            assertEquals(ChargeStatus.Pending, f.status(f.charge(fiveReais)))
        }

    @Test
    fun `lists only charges that expired unpaid`() =
        lightningTest { f ->
            val expired = f.charge(fiveReais)
            val paid = f.charge(fiveReais)
            val cancelled = f.charge(fiveReais)
            f.lightning.emit(paid.received())
            f.orchestrator.cancelCharge(cancelled.id)
            assertTrue(f.orchestrator.expiredCharges().isEmpty())

            advanceTimeBy(600_001L)
            assertEquals(listOf(expired), f.orchestrator.expiredCharges())
        }

    @Test
    fun `goes through Detected and then Paid`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais)

            f.lightning.emit(LightningEvent.PaymentDetected(charge.bolt11()))
            runCurrent()
            assertEquals(ChargeStatus.Detected(null), f.status(charge))

            f.lightning.emit(charge.received())
            runCurrent()
            assertEquals(ChargeStatus.Paid("payment-1", 42L), f.status(charge))
        }

    @Test
    fun `repeated and late events do not change a paid charge`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais)
            f.lightning.emit(charge.received())
            f.lightning.emit(charge.received(atEpochMs = 99L))
            f.lightning.emit(LightningEvent.PaymentDetected(charge.bolt11()))
            runCurrent()
            f.orchestrator.cancelCharge(charge.id)
            advanceTimeBy(600_001L)

            assertEquals(ChargeStatus.Paid("payment-1", 42L), f.status(charge))
        }

    @Test
    fun `expires only after ten minutes`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais)
            advanceTimeBy(599_999L)
            runCurrent()
            assertEquals(ChargeStatus.Pending, f.status(charge))
            advanceTimeBy(2L)
            assertEquals(ChargeStatus.Expired, f.status(charge))
        }

    @Test
    fun `payment after expiry still becomes Paid`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais)
            advanceTimeBy(600_001L)
            assertEquals(ChargeStatus.Expired, f.status(charge))

            f.lightning.emit(charge.received())
            runCurrent()
            assertEquals(ChargeStatus.Paid("payment-1", 42L), f.status(charge))
        }

    @Test
    fun `payment after cancel still becomes Paid`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais)
            f.orchestrator.cancelCharge(charge.id)
            advanceTimeBy(600_001L)
            assertEquals(ChargeStatus.Cancelled, f.status(charge))

            f.lightning.emit(charge.received())
            runCurrent()
            assertEquals(ChargeStatus.Paid("payment-1", 42L), f.status(charge))
        }

    @Test
    fun `each open charge receives its own payment`() =
        lightningTest { f ->
            val first = f.charge(fiveReais)
            val second = f.charge(fiveReais)

            f.lightning.emit(second.received("payment-2"))
            runCurrent()
            assertEquals(ChargeStatus.Pending, f.status(first))
            assertEquals(ChargeStatus.Paid("payment-2", 42L), f.status(second))

            f.lightning.emit(first.received("payment-1"))
            runCurrent()
            assertEquals(ChargeStatus.Paid("payment-1", 42L), f.status(first))
        }

    @Test
    fun `unknown invoices and sync events are ignored`() =
        lightningTest { f ->
            val charge = f.charge(fiveReais)
            f.lightning.emit(LightningEvent.PaymentReceived("other", "lnbcother", 1L, 1L))
            f.lightning.emit(LightningEvent.Synced)
            runCurrent()
            assertEquals(ChargeStatus.Pending, f.status(charge))
        }

    @Test
    fun `stale rate is requested again`() =
        lightningTest { f ->
            f.rates.staleResponses = 1
            val charge = f.charge(fiveReais)
            assertEquals(2, f.rates.requestCount)
            assertEquals(START_MS, charge.rate?.fetchedAtEpochMs)
        }

    @Test
    fun `rate that stays stale fails without creating an invoice`() =
        lightningTest { f ->
            f.rates.staleResponses = 2
            assertRateUnavailable { f.charge(fiveReais) }
            assertTrue(f.lightning.invoiceRequests.isEmpty())
        }

    @Test
    fun `rate failure becomes RateUnavailable`() =
        lightningTest { f ->
            val cause = RuntimeException("offline")
            f.rates.failure = cause
            assertSame(cause, assertRateUnavailable { f.charge(fiveReais) }.cause)
        }

    @Test
    fun `non-positive rate becomes RateUnavailable`() =
        lightningTest { f ->
            f.rates.btcPrice = BigDecimal.ZERO
            assertNull(assertRateUnavailable { f.charge(fiveReais) }.cause)
        }

    @Test
    fun `unavailable engine reports its reason`() =
        lightningTest { f ->
            f.lightning.forceUnavailable(LightningUnavailableReason.NO_NETWORK)
            try {
                f.charge(fiveReais)
                fail("Expected WalletError.LightningUnavailable")
            } catch (error: WalletError.LightningUnavailable) {
                assertEquals(LightningUnavailableReason.NO_NETWORK, error.reason)
            }
        }

    @Test
    fun `stopped engine reports NOT_STARTED`() =
        lightningTest { f ->
            f.lightning.stop()
            try {
                f.charge(fiveReais)
                fail("Expected WalletError.LightningUnavailable")
            } catch (error: WalletError.LightningUnavailable) {
                assertEquals(LightningUnavailableReason.NOT_STARTED, error.reason)
            }
        }

    @Test
    fun `zero amount is rejected`() =
        lightningTest { f ->
            try {
                f.charge(FiatAmount(0, CurrencyCode.BRL))
                fail("Expected IllegalArgumentException")
            } catch (error: IllegalArgumentException) {
                assertTrue(error.message!!.contains("> 0"))
            }
        }

    @Test
    fun `Lightning is available only while the engine is ready`() =
        lightningTest { f ->
            f.onChain.hasWalletValue = true
            assertEquals(
                listOf(PaymentMethod.Lightning, PaymentMethod.OnChain),
                f.orchestrator.availableMethods(),
            )
            f.lightning.stop()
            assertEquals(listOf(PaymentMethod.OnChain), f.orchestrator.availableMethods())
        }

    private companion object {
        const val START_MS = 1_700_000_000_000L
    }
}
