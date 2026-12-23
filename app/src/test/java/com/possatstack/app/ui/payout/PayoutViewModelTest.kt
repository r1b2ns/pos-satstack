package com.possatstack.app.ui.payout

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.payout.FakePayoutConnector
import com.possatstack.app.wallet.payout.FakePayoutRecordStore
import com.possatstack.app.wallet.payout.FakePayoutRoute
import com.possatstack.app.wallet.payout.PayoutNetwork
import com.possatstack.app.wallet.payout.PayoutSource
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.payout.payoutRecord
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PayoutViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val connector = FakePayoutConnector()
    private val dollars = FakeStablecoinConnector(dollars = DollarAmount(5_123_456L))
    private val engine = FakeLightningEngine()
    private val store = FakePayoutRecordStore()
    private val payouts = fakePayoutCoordinator(connector, dollars, engine, store)
    private val polygon = FakePayoutRoute()
    private val tron = FakePayoutRoute(network = PayoutNetwork.TRON, minimum = DollarAmount.ofCents(500L))
    private val started = mutableListOf<String>()

    init {
        connector.routes["0xabc"] = listOf(polygon, tron)
    }

    private fun viewModel() =
        PayoutViewModel(connector, payouts, dollars, engine, FakeExchangeRateProvider(), FakeStoreSettings())

    private fun PayoutViewModel.type(digits: String) = digits.forEach { appendDigit(it.digitToInt()) }

    private fun receive(sats: Long) = engine.addReceived(LightningPayment("a", "ln-a", sats, null, 0L))

    @Test
    fun `asks for the network, the amount and then pays once`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead(" 0xabc ")
            advanceUntilIdle()
            assertEquals(PayoutStep.ROUTE, viewModel.state.value.step)
            assertTrue(connector.quotes.isEmpty())
            viewModel.choose(polygon)
            viewModel.type("300")
            assertTrue(viewModel.state.value.canContinue)
            viewModel.continueWithAmount()
            advanceUntilIdle()
            val quote = requireNotNull(viewModel.state.value.quote)
            assertEquals(3_000_000L, quote.amountIn)
            assertEquals(PayoutSource.DOLLARS, quote.source)
            assertEquals(FiatAmount(1_658L, CurrencyCode.BRL), viewModel.state.value.receivesFiat)
            assertTrue(connector.payCalls.isEmpty())
            viewModel.confirm { started += it }
            viewModel.confirm { started += it }
            advanceUntilIdle()
            assertEquals(1, connector.payCalls.size)
            assertEquals(listOf("payout-1"), started)
            assertEquals(PayoutStatus.DELIVERING, store.records.single().status)
        }

    @Test
    fun `amounts outside the limits do not continue`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("0xabc")
            advanceUntilIdle()
            viewModel.choose(tron)
            viewModel.type("499")
            assertTrue(viewModel.state.value.isBelowMinimum)
            assertFalse(viewModel.state.value.canContinue)
            viewModel.clearAmount()
            viewModel.type("513")
            assertTrue(viewModel.state.value.isAboveBalance)
            viewModel.continueWithAmount()
            advanceUntilIdle()
            assertTrue(connector.quotes.isEmpty())
        }

    @Test
    fun `taking everything leaves no dollar behind`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("0xabc")
            advanceUntilIdle()
            viewModel.choose(polygon)
            viewModel.takeAll()
            advanceUntilIdle()
            assertEquals(5_123_456L, viewModel.state.value.quote?.amountIn)
        }

    @Test
    fun `without dollars it takes from bitcoin`() =
        runTest {
            dollars.dollars = DollarAmount.ofCents(10L)
            receive(3_000L)
            val viewModel = viewModel()
            viewModel.onRead("0xabc")
            advanceUntilIdle()
            assertEquals(DollarAmount.ofCents(300L), viewModel.state.value.funds?.available)
            viewModel.choose(polygon)
            viewModel.type("200")
            viewModel.continueWithAmount()
            advanceUntilIdle()
            assertEquals(2_000L, viewModel.state.value.quote?.amountIn)
            assertEquals(PayoutSource.BITCOIN, viewModel.state.value.quote?.source)
            viewModel.back()
            viewModel.takeAll()
            advanceUntilIdle()
            assertEquals(3_000L, viewModel.state.value.quote?.amountIn)
        }

    @Test
    fun `problems are explained before anything moves`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("hello")
            advanceUntilIdle()
            assertEquals(PayoutProblem.UNKNOWN_ADDRESS, viewModel.state.value.problem)
            viewModel.dismissProblem()

            viewModel.onRead("0xabc")
            advanceUntilIdle()
            viewModel.choose(polygon)
            viewModel.type("300")
            connector.failure = WalletError.UnsafeAddress
            viewModel.continueWithAmount()
            advanceUntilIdle()
            assertEquals(PayoutProblem.UNSAFE_ADDRESS, viewModel.state.value.problem)
            connector.failure = null

            dollars.dollars = DollarAmount.ZERO
            val poor = viewModel()
            poor.onRead("0xabc")
            advanceUntilIdle()
            assertEquals(PayoutProblem.NO_FUNDS, poor.state.value.problem)
        }

    @Test
    fun `an expired quote is not paid and can be updated`() =
        runTest {
            connector.validForMs = 0L
            val viewModel = viewModel()
            viewModel.onRead("0xabc")
            advanceUntilIdle()
            viewModel.choose(polygon)
            viewModel.type("300")
            viewModel.continueWithAmount()
            advanceUntilIdle()
            viewModel.confirm { started += it }
            advanceUntilIdle()
            assertEquals(PayoutProblem.QUOTE_EXPIRED, viewModel.state.value.problem)
            assertTrue(connector.payCalls.isEmpty())
            connector.validForMs = 60_000L
            viewModel.dismissProblem()
            viewModel.refreshQuote()
            advanceUntilIdle()
            assertEquals(2, connector.quotes.size)
            assertEquals(3_000_000L, viewModel.state.value.quote?.amountIn)
            viewModel.confirm { started += it }
            advanceUntilIdle()
            assertEquals(1, started.size)
        }

    @Test
    fun `a withdrawal without an answer blocks a new one`() =
        runTest {
            store.records += payoutRecord("old")
            val viewModel = viewModel()
            viewModel.onRead("0xabc")
            advanceUntilIdle()
            assertEquals(PayoutProblem.IN_PROGRESS, viewModel.state.value.problem)
        }

    @Test
    fun `back walks the steps`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("0xabc")
            advanceUntilIdle()
            viewModel.choose(polygon)
            viewModel.back()
            assertEquals(PayoutStep.ROUTE, viewModel.state.value.step)
            viewModel.back()
            assertEquals(PayoutStep.ADDRESS, viewModel.state.value.step)
            assertNull(viewModel.state.value.funds)
        }
}
