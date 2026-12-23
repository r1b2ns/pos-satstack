package com.possatstack.app.wallet.lightning.breez

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import breez_sdk_spark.Network
import breez_sdk_spark.SdkEvent
import com.possatstack.app.BuildConfig
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.lightning.LightningEngineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bitcoindevkit.Mnemonic
import org.bitcoindevkit.WordCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class RealDollarManualTest {
    private class Access(private val session: BreezSession) : BreezAccess {
        override val state = MutableStateFlow<LightningEngineState>(LightningEngineState.Ready)
        override val sdkEvents = MutableSharedFlow<SdkEvent>()

        override suspend fun <T> useSession(block: suspend (BreezSession) -> T): T = block(session)
    }

    @Test
    fun anEmptyThrowawayWalletReadsLimitsAndSwitchesTheOption() =
        runBlocking {
            assumeTrue("needs -e realDollar true", argument("realDollar") == "true")
            assumeTrue("needs a mainnet build", BuildConfig.LIGHTNING_NETWORK == "mainnet")
            val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "throwaway-dollar")
            folder.deleteRecursively()
            val settings = BreezSettings(Network.MAINNET, BuildConfig.BREEZ_API_KEY, folder)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val phrase = Mnemonic(WordCount.WORDS12).toString().toCharArray()
            val session = SparkBreezConnector().connect(settings, phrase) { }
            try {
                val rates = BreezExchangeRateProvider({ session.fiatRates() }, System::currentTimeMillis)
                val connector = BreezStablecoinConnector(Access(session), rates, Network.MAINNET, scope)
                withTimeout(30_000L) { connector.state.first { it == DollarState.Available(isOn = false) } }
                assertEquals(DollarAmount.ZERO, connector.balance())
                val minimums = connector.minimums()
                Log.i(TAG, "minimums: ${minimums.sats} sats, ${minimums.dollars.micros} micros")
                assertTrue(minimums.sats in 1..10_000)
                assertFalse(connector.quoteActivation().convertsNow)

                connector.activate()
                assertEquals(BreezDollar.LABEL, session.stableLabel())
                connector.deactivate()
                assertEquals(null, session.stableLabel())
            } finally {
                scope.cancel()
                session.disconnect()
                folder.deleteRecursively()
            }
        }

    private fun argument(name: String): String? = InstrumentationRegistry.getArguments().getString(name)

    private companion object {
        const val TAG = "RealDollar"
    }
}
