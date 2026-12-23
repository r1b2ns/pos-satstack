package com.possatstack.app.wallet.lightning.breez

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import breez_sdk_spark.Config
import breez_sdk_spark.ProxyConfig
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.WalletNetwork
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.signer.FakeSignerSecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bitcoindevkit.Mnemonic
import org.bitcoindevkit.WordCount
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class BreezLightningEngineRegtestTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val root =
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "breez-${UUID.randomUUID()}")

    private fun newEngine(
        network: String = "regtest",
        adjustConfig: (Config) -> Config = { it },
    ): BreezLightningEngine {
        val store = FakeSignerSecretStore()
        store.preload(Mnemonic(WordCount.WORDS12).toString().toCharArray(), WalletNetwork.SIGNET)
        return BreezLightningEngine(
            store,
            SparkBreezConnector(adjustConfig),
            BreezSettings.of(network, "", root),
            scope,
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        root.deleteRecursively()
    }

    @Test
    fun connectsSyncsCreatesInvoiceAndWipes() =
        runBlocking {
            val engine = newEngine()
            val synced = scope.async { engine.events.first { it == LightningEvent.Synced } }
            val startedAt = System.currentTimeMillis()
            engine.start()
            withTimeout(TIMEOUT_MS) { engine.state.first { it == LightningEngineState.Ready } }
            Log.i(TAG, "ready in ${System.currentTimeMillis() - startedAt} ms")
            withTimeout(TIMEOUT_MS) { synced.await() }
            Log.i(TAG, "synced in ${System.currentTimeMillis() - startedAt} ms")

            assertEquals(0L, engine.balanceSats())
            assertTrue(engine.receivedSince(0L).isEmpty())
            val invoice = engine.createInvoice(893L, "coffee", 600)
            Log.i(TAG, "invoice ${invoice.bolt11}")
            assertTrue(invoice.bolt11, invoice.bolt11.startsWith("lnbcrt8930n1"))

            engine.wipe()
            assertFalse(root.exists())
            assertEquals(LightningEngineState.Stopped, engine.state.value)
        }

    @Test
    fun readsTheRateInDollars() =
        runBlocking {
            val engine = newEngine()
            engine.start()
            withTimeout(TIMEOUT_MS) { engine.state.first { it == LightningEngineState.Ready } }
            val rate = BreezExchangeRateProvider(engine).rate(CurrencyCode.USD)
            Log.i(TAG, "USD rate ${rate.btcPrice}")
            assertTrue(rate.btcPrice.signum() > 0)
            engine.wipe()
        }

    @Test
    fun mainnetWithoutKeyIsReportedAsInvalidKey() =
        runBlocking {
            val engine = newEngine(network = "mainnet")
            engine.start()
            val state = withTimeout(TIMEOUT_MS) { engine.state.first { it != LightningEngineState.Starting } }
            assertEquals(LightningEngineState.Unavailable(LightningUnavailableReason.INVALID_API_KEY), state)
            engine.wipe()
        }

    @Test
    fun unreachableNetworkIsReportedAsNoNetwork() =
        runBlocking {
            val engine = newEngine { it.copy(proxy = ProxyConfig("127.0.0.1", 1u, null, null)) }
            engine.start()
            val state = withTimeout(TIMEOUT_MS) { engine.state.first { it != LightningEngineState.Starting } }
            Log.i(TAG, "offline state $state")
            val reason =
                if (state is LightningEngineState.Unavailable) {
                    state.reason
                } else {
                    runCatching { engine.createInvoice(1L, null, 600) }
                        .exceptionOrNull()
                        .let { (it as WalletError.LightningUnavailable).reason }
                }
            assertEquals(LightningUnavailableReason.NO_NETWORK, reason)
            engine.wipe()
        }

    private companion object {
        const val TAG = "BreezRegtest"
        const val TIMEOUT_MS = 90_000L
    }
}
