package com.possatstack.app.ui.send

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payment.FakePaymentOrchestrator
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.fakeSendCoordinator
import com.possatstack.app.wallet.send.sendRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SendViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val engine = FakeLightningEngine()
    private val rates = FakeExchangeRateProvider()
    private val store = FakeSendRecordStore()
    private val charges = FakeChargeRecordStore()
    private val connector = FakeStablecoinConnector()
    private val coordinator = fakeSendCoordinator(engine, store, charges)
    private val sales =
        SalesRepository(engine, FakePaymentOrchestrator(), charges, rates, FakeStoreSettings(), coordinator, connector)
    private val started = mutableListOf<String>()
    private val expiresAt = System.currentTimeMillis() + 600_000L
    private val fixed = SendTarget.Invoice("lnbc100", 100L, "lunch", expiresAt)
    private val open = SendTarget.Invoice("lnbcopen", null, null, expiresAt)

    init {
        engine.addReceived(LightningPayment("sale", "ln-sale", 1_000L, null, System.currentTimeMillis()))
        engine.targets["fixed"] = fixed
        engine.targets["open"] = open
    }

    private fun viewModel(route: AppDestination.Send = AppDestination.Send()) =
        SendViewModel(coordinator, engine, rates, sales, connector, FakeStoreSettings(), route)

    private fun usd(cents: Long) = FiatAmount(cents, CurrencyCode.USD)

    private fun SendViewModel.type(digits: String) = digits.forEach { appendDigit(it.digitToInt()) }

    @Test
    fun `a fixed invoice goes straight to the review`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("fixed")
            advanceUntilIdle()
            val state = viewModel.state.value
            val review = requireNotNull(state.review)
            assertEquals(SendStep.REVIEW, state.step)
            assertEquals(usd(10), review.amountFiat)
            assertEquals(103L, review.quote.totalSats)
            assertEquals(897L, review.balanceAfterSats)
            assertTrue(state.canSend)
        }

    @Test
    fun `confirming sends once and keeps the value in dollars`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("fixed")
            advanceUntilIdle()
            viewModel.confirm { started += it }
            viewModel.confirm { started += it }
            advanceUntilIdle()
            assertEquals(listOf("send-1"), started)
            assertEquals(1, engine.sendCalls.size)
            assertEquals(usd(10), store.records.single().fiatAmount)
            assertEquals("fixed", store.records.single().input)
        }

    @Test
    fun `an open invoice asks for the amount and back keeps it`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("open")
            advanceUntilIdle()
            assertEquals(SendStep.AMOUNT, viewModel.state.value.step)
            assertFalse(viewModel.state.value.canContinue)
            viewModel.type("20")
            viewModel.continueWithAmount()
            advanceUntilIdle()
            assertEquals(200L, viewModel.state.value.review?.quote?.amountSats)
            assertEquals(usd(20), viewModel.state.value.review?.amountFiat)
            viewModel.back()
            assertEquals(SendStep.AMOUNT, viewModel.state.value.step)
            assertEquals(20L, viewModel.state.value.entry)
            viewModel.back()
            assertEquals(SendStep.READ, viewModel.state.value.step)
        }

    @Test
    fun `without a rate the amount is typed in sats`() =
        runTest {
            rates.failure = RuntimeException("offline")
            val viewModel = viewModel()
            viewModel.onRead("open")
            advanceUntilIdle()
            assertTrue(viewModel.state.value.isEntryInSats)
            viewModel.type("150")
            viewModel.continueWithAmount()
            advanceUntilIdle()
            assertEquals(150L, viewModel.state.value.review?.quote?.amountSats)
            assertNull(viewModel.state.value.review?.amountFiat)
            assertTrue(viewModel.state.value.canSend)
        }

    @Test
    fun `a balance that covers the amount but not the fee cannot send`() =
        runTest {
            engine.targets["fixed"] = fixed.copy(amountSats = 999L)
            val viewModel = viewModel()
            viewModel.onRead("fixed")
            advanceUntilIdle()
            assertEquals(2L, viewModel.state.value.review?.missingSats)
            viewModel.confirm { started += it }
            advanceUntilIdle()
            assertTrue(started.isEmpty())
            assertTrue(engine.sendCalls.isEmpty())
        }

    @Test
    fun `sending everything uses the whole balance and nothing more`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("open")
            advanceUntilIdle()
            viewModel.sendEverything()
            advanceUntilIdle()
            val review = requireNotNull(viewModel.state.value.review)
            assertTrue(engine.quotes.single().feeIncluded)
            assertEquals(1_000L, review.quote.totalSats)
            assertEquals(0L, review.balanceAfterSats)
            assertTrue(viewModel.state.value.canSend)
        }

    @Test
    fun `problems are explained and dismissed`() =
        runTest {
            val viewModel = viewModel()
            viewModel.onRead("what")
            advanceUntilIdle()
            assertEquals(SendProblem.UNKNOWN_CODE, viewModel.state.value.problem)
            viewModel.back()
            assertNull(viewModel.state.value.problem)
            engine.callFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
            viewModel.onRead("fixed")
            advanceUntilIdle()
            assertEquals(SendProblem.NO_NETWORK, viewModel.state.value.problem)
            engine.callFailure = null
            engine.forceState(LightningEngineState.Starting)
            viewModel.onRead("fixed")
            advanceTimeBy(5_000L)
            assertTrue(viewModel.state.value.isWorking)
        }

    @Test
    fun `trying again after a failure reads the same request and uses a new id`() =
        runTest {
            engine.onSend = { throw WalletError.SendRejected(WalletError.FeeChanged) }
            val first = viewModel()
            first.onRead("fixed")
            advanceUntilIdle()
            first.confirm { started += it }
            advanceUntilIdle()

            engine.sendFeeSats = 7L
            engine.onSend = { SendState(SendStatus.SENT, 7L) }
            val second = viewModel(AppDestination.Send(retryOf = started.single()))
            advanceUntilIdle()
            assertEquals(107L, second.state.value.review?.quote?.totalSats)
            second.confirm { started += it }
            advanceUntilIdle()
            assertEquals(listOf("send-1", "send-2"), started)
        }

    private suspend fun recordSale(cents: Long) =
        charges.save(ChargeRecord("ln-sale", cents, "USD", "100000", "fake", 0L, 0L))

    @Test
    fun `a refund starts with what is left and uses the rate of today`() =
        runTest {
            recordSale(560L)
            store.records += sendRecord("before", SendStatus.SENT, minorUnits = 60L, refundOf = "sale")
            rates.dollarPrice = java.math.BigDecimal("1000000")
            val viewModel = viewModel(AppDestination.Send(refundOf = "sale"))
            advanceUntilIdle()
            assertEquals(usd(500), viewModel.state.value.refundLimit)
            assertEquals(500L, viewModel.state.value.refundLimitSats)
            viewModel.onRead("open")
            advanceUntilIdle()
            assertEquals(500L, viewModel.state.value.entry)
            viewModel.appendDigit(0)
            assertEquals(500L, viewModel.state.value.entry)
            viewModel.sendEverything()
            viewModel.continueWithAmount()
            advanceUntilIdle()
            viewModel.confirm { started += it }
            advanceUntilIdle()
            val refund = store.records.last()
            assertEquals("sale", refund.refundOf)
            assertEquals(500L, refund.amountSats)
            assertEquals(usd(500), refund.fiatAmount)
            assertNull(sales.sale("sale")?.refundable)
        }

    @Test
    fun `a sale charged in another currency is refunded in that currency`() =
        runTest {
            charges.save(ChargeRecord("ln-sale", 560L, "BRL", "560000", "fake", 0L, 0L))
            val viewModel = viewModel(AppDestination.Send(refundOf = "sale"))
            advanceUntilIdle()
            assertEquals(FiatAmount(560L, CurrencyCode.BRL), viewModel.state.value.refundLimit)
            assertEquals(1_000L, viewModel.state.value.refundLimitSats)
            viewModel.onRead("open")
            advanceUntilIdle()
            viewModel.backspace()
            viewModel.continueWithAmount()
            advanceUntilIdle()
            val review = requireNotNull(viewModel.state.value.review)
            assertEquals(FiatAmount(56L, CurrencyCode.BRL), review.amountFiat)
            assertEquals(100L, review.quote.amountSats)
        }

    @Test
    fun `a refund refuses an invoice above the sale and needs a rate`() =
        runTest {
            recordSale(10L)
            engine.targets["high"] = fixed.copy(amountSats = 130L)
            val viewModel = viewModel(AppDestination.Send(refundOf = "sale"))
            advanceUntilIdle()
            viewModel.onRead("high")
            advanceUntilIdle()
            assertEquals(SendProblem.REFUND_TOO_HIGH, viewModel.state.value.problem)
            viewModel.dismissProblem()
            viewModel.onRead("fixed")
            advanceUntilIdle()
            assertEquals(SendStep.REVIEW, viewModel.state.value.step)

            rates.failure = RuntimeException("offline")
            val offline = viewModel(AppDestination.Send(refundOf = "sale"))
            advanceUntilIdle()
            assertEquals(SendProblem.NO_RATE, offline.state.value.problem)
        }

    @Test
    fun `dollars count as balance and pay for the send`() =
        runTest {
            connector.state.value = DollarState.Available(isOn = true)
            connector.dollars = DollarAmount.ofCents(500L)
            engine.targets["big"] = fixed.copy(amountSats = 3_000L)
            engine.dollarCost = DollarAmount.ofCents(302L)
            val viewModel = viewModel()
            viewModel.onRead("big")
            advanceUntilIdle()
            assertEquals(6_000L, viewModel.state.value.balanceSats)
            val review = requireNotNull(viewModel.state.value.review)
            assertEquals(DollarAmount.ofCents(198L), review.dollarsAfter)
            assertTrue(viewModel.state.value.canSend)
            viewModel.confirm { started += it }
            advanceUntilIdle()
            assertEquals(DollarAmount.ofCents(302L), store.records.single().dollars)
        }

    @Test
    fun `dollars that do not cover the cost turn the send off`() =
        runTest {
            connector.state.value = DollarState.Available(isOn = true)
            connector.dollars = DollarAmount.ofCents(100L)
            engine.dollarCost = DollarAmount.ofCents(101L)
            val viewModel = viewModel()
            viewModel.onRead("fixed")
            advanceUntilIdle()
            assertEquals(2L, viewModel.state.value.review?.missingSats)
            assertFalse(viewModel.state.value.canSend)
        }

    @Test
    fun `sending everything takes the dollars too, unless they are below the minimum`() =
        runTest {
            connector.state.value = DollarState.Available(isOn = true)
            connector.dollars = DollarAmount.ofCents(200L)
            val viewModel = viewModel()
            viewModel.onRead("open")
            advanceUntilIdle()
            viewModel.sendEverything()
            advanceUntilIdle()
            assertEquals(DollarAmount.ofCents(200L), engine.quotes.last().dollars)
            assertEquals(3_000L, engine.quotes.last().amountSats + engine.sendFeeSats)
            assertTrue(viewModel.state.value.canSend)

            connector.dollars = DollarAmount.ofCents(50L)
            viewModel.back()
            viewModel.sendEverything()
            advanceUntilIdle()
            assertNull(engine.quotes.last().dollars)
            assertEquals(1_000L, engine.quotes.last().totalSats)
        }

    @Test
    fun `a wallet without funds is explained`() =
        runTest {
            engine.callFailure = WalletError.InsufficientFunds
            val viewModel = viewModel()
            viewModel.onRead("fixed")
            advanceUntilIdle()
            assertEquals(SendProblem.NO_FUNDS, viewModel.state.value.problem)
        }
}
