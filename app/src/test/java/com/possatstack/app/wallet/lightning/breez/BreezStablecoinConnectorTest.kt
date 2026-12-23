package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionDetails
import breez_sdk_spark.ConversionEstimate
import breez_sdk_spark.ConversionOptions
import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.ConversionType
import breez_sdk_spark.Network
import breez_sdk_spark.SdkEvent
import breez_sdk_spark.SdkException
import breez_sdk_spark.StableBalanceConversionKind
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.balanceOrNull
import com.possatstack.app.wallet.dollar.isOn
import com.possatstack.app.wallet.dollar.spendable
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger

@OptIn(ExperimentalCoroutinesApi::class)
class BreezStablecoinConnectorTest {
    private class FakeAccess : BreezAccess {
        val session = FakeBreezSession()
        override val state = MutableStateFlow<LightningEngineState>(LightningEngineState.Ready)
        override val sdkEvents = MutableSharedFlow<SdkEvent>(extraBufferCapacity = 8)

        override suspend fun <T> useSession(block: suspend (BreezSession) -> T): T = block(session)
    }

    private val access = FakeAccess()
    private val session = access.session

    private fun TestScope.connector(network: Network = Network.MAINNET) =
        BreezStablecoinConnector(access, FakeExchangeRateProvider(), network, backgroundScope)
            .also { runCurrent() }

    private fun estimate(
        amountIn: Long,
        amountOut: Long,
    ) = ConversionEstimate(
        options = ConversionOptions(ConversionType.FromBitcoin, null, null),
        amountIn = BigInteger.valueOf(amountIn),
        amountOut = BigInteger.valueOf(amountOut),
        fee = BigInteger.ONE,
        amountAdjustment = null,
    )

    @Test
    fun `starts off and reads back what the wallet remembers`() =
        runTest {
            assertEquals(DollarState.Available(isOn = false), connector().state.value)
            session.label = "USDB"
            assertEquals(DollarState.Available(isOn = true), connector().state.value)
            assertTrue(session.labels.isEmpty())
        }

    @Test
    fun `follows the engine and never works outside mainnet`() =
        runTest {
            val connector = connector()
            access.state.value = LightningEngineState.Stopped
            runCurrent()
            assertEquals(DollarState.Unavailable, connector.state.value)

            access.state.value = LightningEngineState.Ready
            val regtest = connector(Network.REGTEST)
            assertEquals(DollarState.Unavailable, regtest.state.value)
            assertNull(regtest.balanceOrNull())
            try {
                regtest.activate()
                fail("expected a refusal")
            } catch (_: WalletError.LightningUnavailable) {
                assertTrue(session.labels.isEmpty())
            }
        }

    @Test
    fun `switches the setting only when asked`() =
        runTest {
            val connector = connector()
            connector.activate()
            assertTrue(connector.state.value.isOn)
            connector.deactivate()
            assertFalse(connector.state.value.isOn)
            assertEquals(listOf("USDB", null), session.labels)

            session.failure = SdkException.NetworkException("offline")
            try {
                connector.activate()
                fail("expected the network failure")
            } catch (_: SdkException.NetworkException) {
                assertFalse(connector.state.value.isOn)
            }
        }

    @Test
    fun `quotes turning on without switching anything`() =
        runTest {
            session.conversion = estimate(amountIn = 40L, amountOut = 38_000L)
            val quote = connector().quoteActivation()
            assertEquals(42L, quote.balanceSats)
            assertEquals(30L, quote.minimumSats)
            assertTrue(quote.convertsNow)
            assertEquals(DollarAmount(39_900L), quote.receives)
            assertTrue(session.labels.isEmpty())
            assertTrue(session.sendRequests.isEmpty())
        }

    @Test
    fun `quotes turning off, and small dollars stay behind`() =
        runTest {
            session.tokens = BigInteger.valueOf(2_000_000L)
            session.conversion = estimate(amountIn = 1_960_000L, amountOut = 1_950L)
            val quote = connector().quoteDeactivation()
            assertEquals(1_989L, quote.receivesSats)
            assertFalse(quote.leavesDollarsBehind)

            session.tokens = BigInteger.valueOf(500_000L)
            val small = connector().quoteDeactivation()
            assertNull(small.receivesSats)
            assertTrue(small.leavesDollarsBehind)
        }

    @Test
    fun `a missing estimate does not hide the quote`() =
        runTest {
            session.prepareFailure = SdkException.Generic("no liquidity")
            val quote = connector().quoteActivation()
            assertTrue(quote.convertsNow)
            assertNull(quote.receives)
        }

    @Test
    fun `a failed conversion shows until another one completes`() =
        runTest {
            val connector = connector()
            connector.activate()
            access.sdkEvents.emit(
                SdkEvent.StableBalanceConversionFailed(StableBalanceConversionKind.AUTO_CONVERT, "boom", 30UL),
            )
            runCurrent()
            assertEquals(DollarState.Available(isOn = true, isFailing = true), connector.state.value)
            access.sdkEvents.emit(SdkEvent.PaymentSucceeded(breezPayment()))
            runCurrent()
            assertEquals(DollarState.Available(isOn = true, isFailing = true), connector.state.value)
            val converted =
                breezPayment().copy(conversionDetails = ConversionDetails(ConversionStatus.COMPLETED, emptyList()))
            access.sdkEvents.emit(SdkEvent.PaymentMetadataUpdated(converted))
            runCurrent()
            assertEquals(DollarState.Available(isOn = true), connector.state.value)
        }

    @Test
    fun `dollars are only spendable while the option is on`() =
        runTest {
            session.tokens = BigInteger.valueOf(2_000_000L)
            val connector = connector()
            assertEquals(DollarAmount.ZERO, connector.spendable())
            connector.activate()
            assertEquals(DollarAmount(2_000_000L), connector.spendable())
        }
}
