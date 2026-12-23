package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.SdkEvent
import breez_sdk_spark.SdkException
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.WalletNetwork
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningInvoice
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.signer.FakeSignerSecretStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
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
import java.math.BigInteger

@OptIn(ExperimentalCoroutinesApi::class)
class BreezLightningEngineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val connector = FakeBreezConnector()
    private val store =
        FakeSignerSecretStore().apply { preload("seed words".toCharArray(), WalletNetwork.SIGNET) }

    private fun TestScope.newEngine() =
        BreezLightningEngine(
            secretStore = store,
            connector = connector,
            settings = BreezSettings.of("regtest", "", folder.root.resolve("breez")),
            scope = backgroundScope,
            now = { 1_000L },
        )

    private fun unavailable(reason: LightningUnavailableReason) = LightningEngineState.Unavailable(reason)

    private suspend fun expectUnavailable(
        reason: LightningUnavailableReason,
        block: suspend () -> Unit,
    ) {
        try {
            block()
            fail("expected LightningUnavailable")
        } catch (error: WalletError.LightningUnavailable) {
            assertEquals(reason, error.reason)
        }
    }

    @Test
    fun `starts with the stored seed and clears it from memory`() =
        runTest {
            val engine = newEngine()
            engine.start()
            assertEquals(LightningEngineState.Starting, engine.state.value)
            runCurrent()
            assertEquals(LightningEngineState.Ready, engine.state.value)
            assertEquals(listOf("seed words"), connector.connectedWith)
            assertTrue(connector.mnemonicArrays.single().all { it == Char(0) })
        }

    @Test
    fun `starting twice connects once`() =
        runTest {
            val engine = newEngine()
            engine.start()
            engine.start()
            runCurrent()
            engine.start()
            runCurrent()
            assertEquals(1, connector.connectedWith.size)
        }

    @Test
    fun `without a wallet waits for the next start`() =
        runTest {
            store.wipe()
            val engine = newEngine()
            engine.start()
            advanceTimeBy(120_000L)
            assertEquals(unavailable(LightningUnavailableReason.NO_WALLET), engine.state.value)
            assertTrue(connector.connectedWith.isEmpty())

            store.saveMnemonic("other".toCharArray(), WalletNetwork.SIGNET)
            engine.start()
            runCurrent()
            assertEquals(LightningEngineState.Ready, engine.state.value)
        }

    @Test
    fun `no network is retried every fifteen seconds`() =
        runTest {
            connector.failures += SdkException.NetworkException("offline")
            connector.failures += SdkException.NetworkException("offline")
            val engine = newEngine()
            engine.start()
            runCurrent()
            assertEquals(unavailable(LightningUnavailableReason.NO_NETWORK), engine.state.value)
            expectUnavailable(LightningUnavailableReason.NO_NETWORK) { engine.createInvoice(1L, null, 600) }
            advanceTimeBy(15_001L)
            assertEquals(2, connector.connectedWith.size)
            advanceTimeBy(15_001L)
            assertEquals(LightningEngineState.Ready, engine.state.value)
        }

    @Test
    fun `hanging connection counts as no network`() =
        runTest {
            connector.hang = true
            val engine = newEngine()
            engine.start()
            advanceTimeBy(60_001L)
            assertEquals(unavailable(LightningUnavailableReason.NO_NETWORK), engine.state.value)
        }

    @Test
    fun `invalid key is not retried`() =
        runTest {
            connector.failures += SdkException.Generic("Missing Breez API key")
            val engine = newEngine()
            engine.start()
            advanceTimeBy(120_000L)
            assertEquals(unavailable(LightningUnavailableReason.INVALID_API_KEY), engine.state.value)
            assertEquals(1, connector.connectedWith.size)
        }

    @Test
    fun `creates an invoice that expires counting from the request`() =
        runTest {
            val engine = newEngine()
            engine.start()
            runCurrent()
            assertEquals(
                LightningInvoice("lnbcrt-893-coffee-600", 893L, 601_000L),
                engine.createInvoice(893L, "coffee", 600),
            )
            assertEquals(42L, engine.balanceSats())
        }

    @Test
    fun `invoice failure is mapped and the engine stays usable`() =
        runTest {
            val engine = newEngine()
            engine.start()
            runCurrent()
            connector.session.failure = SdkException.NetworkException("offline")
            expectUnavailable(LightningUnavailableReason.NO_NETWORK) { engine.createInvoice(1L, null, 600) }
            connector.session.failure = null
            engine.createInvoice(1L, null, 600)
            assertEquals(LightningEngineState.Ready, engine.state.value)
        }

    @Test
    fun `calls before start say it is not started`() =
        runTest {
            expectUnavailable(LightningUnavailableReason.NOT_STARTED) { newEngine().balanceSats() }
        }

    @Test
    fun `forwards events and survives one it cannot read`() =
        runTest {
            val engine = newEngine()
            val seen = mutableListOf<LightningEvent>()
            backgroundScope.launch { engine.events.collect { seen += it } }
            engine.start()
            runCurrent()

            val unreadable = breezPayment().copy(amount = BigInteger.TWO.pow(80))
            connector.onEvent(SdkEvent.PaymentSucceeded(unreadable))
            connector.onEvent(SdkEvent.PaymentSucceeded(breezPayment()))
            runCurrent()
            assertEquals(
                listOf(LightningEvent.PaymentReceived("payment-1", "lnbcrt1", 893L, 1_700_000_000_000L)),
                seen,
            )
        }

    @Test
    fun `keeps the time of the last sync until it stops`() =
        runTest {
            val engine = newEngine()
            engine.start()
            runCurrent()
            assertNull(engine.lastSyncedAtEpochMs.value)
            connector.onEvent(SdkEvent.Synced)
            assertEquals(1_000L, engine.lastSyncedAtEpochMs.value)
            engine.stop()
            assertNull(engine.lastSyncedAtEpochMs.value)
        }

    @Test
    fun `history is asked in seconds and drops what is not lightning`() =
        runTest {
            connector.session.payments = listOf(breezPayment(), breezPayment(id = "2", details = null))
            val engine = newEngine()
            engine.start()
            runCurrent()
            assertEquals(listOf("payment-1"), engine.receivedSince(5_999L).map { it.id })
            assertEquals(5L, connector.session.receivedSinceArg)
        }

    @Test
    fun `wipe disconnects, deletes the files and the next start uses the new seed`() =
        runTest {
            val engine = newEngine()
            engine.start()
            runCurrent()
            assertTrue(folder.root.resolve("breez/regtest").exists())
            connector.session.disconnectFailure = SdkException.Generic("stuck")

            engine.wipe()
            assertEquals(1, connector.session.disconnectCount)
            assertFalse(folder.root.resolve("breez").exists())
            assertEquals(LightningEngineState.Stopped, engine.state.value)

            store.saveMnemonic("new seed".toCharArray(), WalletNetwork.SIGNET)
            engine.start()
            runCurrent()
            assertEquals(listOf("seed words", "new seed"), connector.connectedWith)
        }

    @Test
    fun `wipe offline does not wait for a disconnect that hangs`() =
        runTest {
            val released = CompletableDeferred<Unit>()
            connector.session.beforeDisconnect = { released.await() }
            val engine = newEngine()
            engine.start()
            runCurrent()

            engine.wipe()
            assertEquals(5_000L, currentTime)
            assertFalse(folder.root.resolve("breez").exists())
            assertEquals(LightningEngineState.Stopped, engine.state.value)

            folder.root.resolve("breez/regtest").mkdirs()
            released.complete(Unit)
            runCurrent()
            assertFalse(folder.root.resolve("breez").exists())
        }

    @Test
    fun `a new connection waits for the old one to end`() =
        runTest {
            val released = CompletableDeferred<Unit>()
            connector.session.beforeDisconnect = { released.await() }
            val engine = newEngine()
            engine.start()
            runCurrent()

            engine.stop()
            engine.start()
            advanceTimeBy(61_000L)
            assertEquals(1, connector.connectedWith.size)
            assertEquals(unavailable(LightningUnavailableReason.NO_NETWORK), engine.state.value)

            released.complete(Unit)
            advanceTimeBy(15_000L)
            assertEquals(2, connector.connectedWith.size)
            assertEquals(LightningEngineState.Ready, engine.state.value)
        }

    @Test
    fun `stopping twice while disconnecting never disconnects twice`() =
        runTest {
            connector.session.beforeDisconnect = { CompletableDeferred<Unit>().await() }
            val engine = newEngine()
            engine.start()
            runCurrent()
            engine.stop()
            engine.wipe()
            assertEquals(1, connector.session.disconnectCount)
            assertFalse(folder.root.resolve("breez").exists())
        }

    @Test
    fun `stop cancels the retries`() =
        runTest {
            connector.failures += SdkException.NetworkException("offline")
            val engine = newEngine()
            engine.start()
            runCurrent()
            engine.stop()
            advanceTimeBy(60_000L)
            assertEquals(1, connector.connectedWith.size)
            assertEquals(LightningEngineState.Stopped, engine.state.value)
        }
}
