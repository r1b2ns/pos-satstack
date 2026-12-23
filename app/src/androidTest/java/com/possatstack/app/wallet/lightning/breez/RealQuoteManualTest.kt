package com.possatstack.app.wallet.lightning.breez

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.BuildConfig
import com.possatstack.app.PosApplication
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.lightning.UnsupportedKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test

class RealQuoteManualTest {
    @Test
    fun readsAndQuotesWithoutSending() =
        runBlocking {
            assumeTrue("needs -e realQuote true", argument("realQuote") == "true")
            assumeTrue("needs a mainnet build", BuildConfig.LIGHTNING_NETWORK == "mainnet")
            val application =
                InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PosApplication
            val engine = application.lightningEngine
            engine.start()
            withTimeout(60_000L) { engine.state.first { it == LightningEngineState.Ready } }
            val balance = engine.balanceSats()

            listOf(50L, 250L, 10_000L).forEach { sats ->
                val invoice = engine.createInvoice(sats, "quote only", 600)
                val target = engine.readRequest("lightning:${invoice.bolt11}") as SendTarget.Invoice
                assertEquals(sats, target.amountSats)
                assertEquals(invoice.bolt11, target.bolt11)
                assertEquals("quote only", target.description)
                assertNull(engine.findSend("00000000-0000-4000-8000-000000000000", target.bolt11))
                val quote = engine.quoteSend(target, sats, feeIncluded = false)
                assertEquals(sats, quote.amountSats)
                Log.i(TAG, "fee for $sats sats: ${quote.feeSats}")
            }

            expectUnsupported(UnsupportedKind.UNKNOWN) { engine.readRequest("hello") }
            expectUnsupported(UnsupportedKind.ON_CHAIN) { engine.readRequest(GENESIS_ADDRESS) }
            Log.i(TAG, "sent payments: ${engine.sentPayments().size}, balance: $balance")
            assertEquals(balance, engine.balanceSats())
        }

    private fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

    private suspend fun expectUnsupported(
        kind: UnsupportedKind,
        block: suspend () -> Unit,
    ) {
        try {
            block()
            fail("expected $kind")
        } catch (error: WalletError.UnsupportedRequest) {
            assertEquals(kind, error.kind)
        }
    }

    private companion object {
        const val TAG = "RealQuote"
        const val GENESIS_ADDRESS = "1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa"
    }
}
