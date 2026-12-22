package com.possatstack.app.wallet.payment

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LightningChargeDeviceTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lightning = FakeLightningEngine()
    private val orchestrator =
        DefaultPaymentOrchestrator(
            engine = FakeOnChainWalletEngine(),
            lightningEngine = lightning,
            rateProvider = FakeExchangeRateProvider(),
            chargeRecords = FakeChargeRecordStore(),
            scope = scope,
            pollIntervalMs = Long.MAX_VALUE,
        )

    @After
    fun tearDown() {
        scope.cancel()
    }

    private suspend fun charge() =
        orchestrator.createCharge(PaymentMethod.Lightning, FiatAmount(500, CurrencyCode.BRL), null)

    private suspend fun awaitStatus(
        charge: Charge,
        expected: ChargeStatus,
    ) = withTimeout(TIMEOUT_MS) {
        orchestrator.chargeStatus(charge.id).first { it == expected }
    }

    @Test
    fun chargeInReaisIsPaid() =
        runBlocking {
            withTimeout(TIMEOUT_MS) { lightning.subscriberCount.first { it > 0 } }
            val charge = charge()
            assertEquals(893L, charge.amountSats)
            val invoice = (charge.payload as ChargePayload.LightningInvoice).bolt11

            lightning.emit(LightningEvent.PaymentDetected(invoice))
            awaitStatus(charge, ChargeStatus.Detected(null))
            lightning.emit(LightningEvent.PaymentReceived("payment-1", invoice, 893L, 42L))
            awaitStatus(charge, ChargeStatus.Paid("payment-1", 42L))
            Unit
        }

    @Test
    fun chargeExpiresOnTheDeviceClock() =
        runBlocking {
            lightning.expiryOverrideMs = 500L
            awaitStatus(charge(), ChargeStatus.Expired)
            Unit
        }

    private companion object {
        const val TIMEOUT_MS = 5_000L
    }
}
