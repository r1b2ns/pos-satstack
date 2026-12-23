package com.possatstack.app.ui.charge

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payment.FakePaymentOrchestrator
import com.possatstack.app.wallet.payment.PaymentMethod
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.send.fakeSendCoordinator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChargeViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val orchestrator = FakePaymentOrchestrator()
    private val engine = FakeLightningEngine()
    private val rates = FakeExchangeRateProvider()
    private val records = FakeChargeRecordStore()
    private val settings = FakeStoreSettings()

    private fun newViewModel() =
        ChargeViewModel(
            ChargeCreator(orchestrator, engine),
            rates,
            SalesRepository(
                engine,
                orchestrator,
                records,
                rates,
                settings,
                fakeSendCoordinator(engine),
                FakeStablecoinConnector(),
            ),
            settings,
        )

    private fun ChargeViewModel.type(digits: String) = digits.forEach { appendDigit(it.digitToInt()) }

    private fun ChargeViewModel.cents() = state.value.amount.minorUnits

    private fun usd(cents: Long) = FiatAmount(cents, CurrencyCode.USD)

    private fun failWith(error: Exception) {
        orchestrator.createChargeResult = Result.failure(error)
    }

    @Test
    fun `digits enter as cents`() {
        val viewModel = newViewModel()
        viewModel.type("0500")
        assertEquals(usd(500), viewModel.state.value.amount)
    }

    @Test
    fun `digits above the limit are ignored`() {
        val viewModel = newViewModel()
        viewModel.type("99999999")
        assertEquals(9_999_999L, viewModel.cents())
    }

    @Test
    fun `backspace drops the last digit and stops at zero`() {
        val viewModel = newViewModel()
        viewModel.type("12")
        viewModel.backspace()
        assertEquals(1L, viewModel.cents())
        viewModel.backspace()
        viewModel.backspace()
        assertEquals(0L, viewModel.cents())
    }

    @Test
    fun `clear resets the amount`() {
        val viewModel = newViewModel()
        viewModel.type("42")
        viewModel.clearAmount()
        assertEquals(0L, viewModel.cents())
        assertFalse(viewModel.state.value.canCharge)
    }

    @Test
    fun `shows the estimate in sats`() =
        runTest {
            val viewModel = newViewModel()
            viewModel.type("500")
            advanceUntilIdle()
            assertEquals(5_000L, viewModel.state.value.estimatedSats)
            viewModel.clearAmount()
            assertNull(viewModel.state.value.estimatedSats)
        }

    @Test
    fun `works without a rate for the estimate`() =
        runTest {
            rates.failure = RuntimeException("offline")
            val viewModel = newViewModel()
            viewModel.type("500")
            advanceUntilIdle()
            assertNull(viewModel.state.value.estimatedSats)
            assertTrue(viewModel.state.value.canCharge)
        }

    @Test
    fun `creates a lightning charge and resets the keypad`() =
        runTest {
            val viewModel = newViewModel()
            viewModel.type("500")
            viewModel.setMemo("  Coffee ")
            var createdId: String? = null
            viewModel.createCharge { createdId = it }
            advanceUntilIdle()

            assertEquals(listOf(Triple(PaymentMethod.Lightning, usd(500), "Coffee")), orchestrator.createRequests)
            assertNotNull(createdId)
            assertEquals(0L, viewModel.cents())
            assertEquals("", viewModel.state.value.memo)
            assertFalse(viewModel.state.value.isCreating)
        }

    @Test
    fun `an empty description is not sent`() =
        runTest {
            val viewModel = newViewModel()
            viewModel.type("5")
            viewModel.setMemo("   ")
            viewModel.createCharge { }
            advanceUntilIdle()
            assertNull(orchestrator.createRequests.single().third)
        }

    @Test
    fun `zero does not create a charge`() =
        runTest {
            newViewModel().createCharge { error("should not be called") }
            advanceUntilIdle()
            assertEquals(0, orchestrator.createCount)
        }

    @Test
    fun `tapping twice creates one charge`() =
        runTest {
            engine.forceState(LightningEngineState.Starting)
            val viewModel = newViewModel()
            viewModel.type("5")
            viewModel.createCharge { }
            viewModel.createCharge { }
            engine.forceState(LightningEngineState.Ready)
            advanceUntilIdle()
            assertEquals(1, orchestrator.createCount)
        }

    @Test
    fun `waits for the engine that is still starting`() =
        runTest {
            engine.forceState(LightningEngineState.Starting)
            val viewModel = newViewModel()
            viewModel.type("5")
            viewModel.createCharge { }
            runCurrent()
            assertEquals(0, orchestrator.createCount)
            assertTrue(viewModel.state.value.isCreating)

            engine.forceState(LightningEngineState.Ready)
            advanceUntilIdle()
            assertEquals(1, orchestrator.createCount)
        }

    @Test
    fun `no network keeps the amount and can be retried`() =
        runTest {
            failWith(WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK))
            val viewModel = newViewModel()
            viewModel.type("500")
            viewModel.createCharge { error("should not be called") }
            advanceUntilIdle()
            assertEquals(ChargeProblem.NO_NETWORK, viewModel.state.value.problem)
            assertEquals(500L, viewModel.cents())

            orchestrator.createChargeResult = null
            var createdId: String? = null
            viewModel.createCharge { createdId = it }
            advanceUntilIdle()
            assertNotNull(createdId)
            assertNull(viewModel.state.value.problem)
        }

    @Test
    fun `each failure becomes its own problem`() =
        runTest {
            val expected =
                mapOf(
                    WalletError.LightningUnavailable(LightningUnavailableReason.NOT_STARTED) to ChargeProblem.STARTING,
                    WalletError.LightningUnavailable(LightningUnavailableReason.NO_WALLET) to ChargeProblem.NO_WALLET,
                    WalletError.LightningUnavailable(LightningUnavailableReason.INVALID_API_KEY) to
                        ChargeProblem.INVALID_API_KEY,
                    WalletError.LightningUnavailable(LightningUnavailableReason.SDK_ERROR) to ChargeProblem.OTHER,
                    WalletError.RateUnavailable() to ChargeProblem.NO_RATE,
                    WalletError.RateUnavailable(
                        WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK),
                    ) to ChargeProblem.NO_NETWORK,
                    WalletError.RateUnavailable(
                        WalletError.LightningUnavailable(LightningUnavailableReason.SDK_ERROR),
                    ) to ChargeProblem.NO_RATE,
                    RuntimeException("boom") to ChargeProblem.OTHER,
                )
            expected.forEach { (error, problem) ->
                failWith(error)
                val viewModel = newViewModel()
                viewModel.type("5")
                viewModel.createCharge { }
                advanceUntilIdle()
                assertEquals(problem, viewModel.state.value.problem)
                viewModel.dismissProblem()
                assertNull(viewModel.state.value.problem)
            }
        }

    @Test
    fun `sales today follow the payments`() =
        runTest {
            val viewModel = newViewModel()
            advanceUntilIdle()
            assertEquals(usd(0), viewModel.state.value.todayTotal)

            val now = System.currentTimeMillis()
            records.save(ChargeRecord("ln-1", 500L, "USD", "100000", "fake", now, now))
            engine.emit(LightningEvent.PaymentReceived("payment-1", "ln-1", 893L, now))
            advanceUntilIdle()
            assertEquals(usd(500), viewModel.state.value.todayTotal)
        }
}
