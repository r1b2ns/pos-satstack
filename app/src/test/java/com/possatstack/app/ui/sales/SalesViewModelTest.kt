package com.possatstack.app.ui.sales

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payment.FakePaymentOrchestrator
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.send.fakeSendCoordinator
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
class SalesViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val engine = FakeLightningEngine()
    private val rates = FakeExchangeRateProvider()
    private val connector = FakeStablecoinConnector()
    private val repository =
        SalesRepository(
            engine,
            FakePaymentOrchestrator(),
            FakeChargeRecordStore(),
            rates,
            FakeStoreSettings(),
            fakeSendCoordinator(engine),
            connector,
        )

    private fun received(
        id: String,
        ageMs: Long = 0L,
    ) = LightningEvent.PaymentReceived(id, "ln-$id", 1_000L, System.currentTimeMillis() - ageMs)

    @Test
    fun `a payment updates balance total and list`() =
        runTest {
            val viewModel = SalesViewModel(repository)
            advanceUntilIdle()
            assertEquals(0L, viewModel.state.value.balance?.sats)

            engine.emit(received("a", ageMs = 1L))
            engine.emit(received("b"))
            advanceUntilIdle()

            val state = viewModel.state.value
            assertEquals(2_000L, state.balance?.sats)
            assertEquals(FiatAmount(1_120, CurrencyCode.BRL), state.balance?.fiat)
            assertEquals(FiatAmount(1_120, CurrencyCode.BRL), state.day?.total)
            assertEquals(listOf("b", "a"), state.day?.sales?.map { it.id })
        }

    @Test
    fun `a failure keeps the last numbers and recovers`() =
        runTest {
            val viewModel = SalesViewModel(repository)
            engine.emit(received("a"))
            advanceUntilIdle()

            engine.callFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
            viewModel.refresh()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.isUnavailable)
            assertEquals(1_000L, viewModel.state.value.balance?.sats)

            engine.callFailure = null
            engine.forceState(LightningEngineState.Stopped)
            engine.forceState(LightningEngineState.Ready)
            viewModel.refresh()
            advanceUntilIdle()
            assertFalse(viewModel.state.value.isUnavailable)
        }

    @Test
    fun `opening the app does not warn while the engine starts`() =
        runTest {
            engine.forceState(LightningEngineState.Starting)
            engine.callFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NOT_STARTED)
            val viewModel = SalesViewModel(repository)
            viewModel.refresh()
            advanceUntilIdle()
            assertFalse(viewModel.state.value.isUnavailable)
        }

    @Test
    fun `the detail finds the sale by its id`() =
        runTest {
            engine.emit(received("a"))
            val found = SaleDetailViewModel(repository, "a")
            val missing = SaleDetailViewModel(repository, "other")
            assertTrue(found.state.value.isLoading || found.state.value.sale != null)
            advanceUntilIdle()
            assertEquals("a", found.state.value.sale?.id)
            assertNull(missing.state.value.sale)
            assertFalse(missing.state.value.isLoading)
        }
}
