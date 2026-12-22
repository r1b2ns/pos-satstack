package com.possatstack.app.wallet.lightning.breez

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.BuildConfig
import com.possatstack.app.PosApplication
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.payment.ChargePayload
import com.possatstack.app.wallet.payment.ChargeStatus
import com.possatstack.app.wallet.payment.DefaultPaymentOrchestrator
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payment.PaymentMethod
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RealPaymentManualTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun chargeIsPaidByAnotherWallet() =
        runBlocking {
            val cents = InstrumentationRegistry.getArguments().getString("realPaymentCents")?.toLongOrNull()
            assumeTrue("needs -e realPaymentCents <cents>", cents != null)
            assumeTrue("needs a mainnet build", BuildConfig.LIGHTNING_NETWORK == "mainnet")

            val application =
                InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PosApplication
            val engine = application.lightningEngine as BreezLightningEngine
            engine.start()
            val state =
                withTimeout(CONNECT_TIMEOUT_MS) {
                    engine.state.first {
                        it == LightningEngineState.Ready || it is LightningEngineState.Unavailable
                    }
                }
            assertEquals(LightningEngineState.Ready, state)
            val balanceBefore = engine.balanceSats()

            val orchestrator =
                DefaultPaymentOrchestrator(
                    engine = FakeOnChainWalletEngine(),
                    lightningEngine = engine,
                    rateProvider = BreezExchangeRateProvider(engine),
                    chargeRecords = FakeChargeRecordStore(),
                    scope = scope,
                    pollIntervalMs = Long.MAX_VALUE,
                )
            val charge =
                orchestrator.createCharge(
                    PaymentMethod.Lightning,
                    FiatAmount(requireNotNull(cents), CurrencyCode.BRL),
                    "pos-satstack",
                )
            Log.i(TAG, "balance before $balanceBefore")
            Log.i(TAG, "amount ${charge.amountSats} rate ${charge.rate?.btcPrice}")
            Log.i(TAG, "INVOICE ${(charge.payload as ChargePayload.LightningInvoice).bolt11}")

            val final =
                orchestrator.chargeStatus(charge.id)
                    .onEach { Log.i(TAG, "status $it") }
                    .first { it is ChargeStatus.Paid || it is ChargeStatus.Expired }
            assertTrue("invoice was not paid: $final", final is ChargeStatus.Paid)

            val paid = final as ChargeStatus.Paid
            val received = engine.receivedSince(charge.createdAtEpochMs - CLOCK_MARGIN_MS)
            val payment = received.single { it.id == paid.paymentId }
            Log.i(TAG, "payment ${payment.amountSats} sats, balance after ${engine.balanceSats()}")
            assertEquals(charge.amountSats, payment.amountSats)
            assertEquals(balanceBefore + charge.amountSats, engine.balanceSats())
        }

    private companion object {
        const val TAG = "RealPayment"
        const val CONNECT_TIMEOUT_MS = 90_000L
        const val CLOCK_MARGIN_MS = 60_000L
    }
}
