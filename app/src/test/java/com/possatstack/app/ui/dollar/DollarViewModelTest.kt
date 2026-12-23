package com.possatstack.app.ui.dollar

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.dollar.isOn
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.payout.FakePayoutRecordStore
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.payout.payoutRecord
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.fakeSendCoordinator
import com.possatstack.app.wallet.send.sendRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DollarViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val connector = FakeStablecoinConnector()
    private val engine = FakeLightningEngine()
    private val store = FakeSendRecordStore()
    private val payoutStore = FakePayoutRecordStore()
    private val settings = FakeStoreSettings(isBackupConfirmed = true)

    private fun viewModel() =
        DollarViewModel(
            connector,
            engine,
            FakeExchangeRateProvider(),
            fakeSendCoordinator(engine, store),
            fakePayoutCoordinator(store = payoutStore),
            settings,
        )

    @Test
    fun `needs the backup before it can be turned on`() =
        runTest {
            settings.setBackupConfirmed(false)
            val viewModel = viewModel()
            advanceUntilIdle()
            assertFalse(viewModel.state.value.canTurnOn)
            viewModel.confirm()
            advanceUntilIdle()
            assertTrue(connector.calls.isEmpty())

            settings.setBackupConfirmed(true)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.canTurnOn)
        }

    @Test
    fun `turning on shows what is converted and then the balance`() =
        runTest {
            connector.sats = 2_200L
            val viewModel = viewModel()
            advanceUntilIdle()
            assertEquals(DollarAmount.ofCents(100L), viewModel.state.value.activation?.receives)
            assertEquals(FiatAmount(1_007L, CurrencyCode.BRL), viewModel.state.value.minimumFiat)
            assertTrue(connector.calls.isEmpty())

            connector.dollars = DollarAmount.ofCents(99L)
            viewModel.confirm()
            advanceUntilIdle()
            assertEquals(listOf("activate"), connector.calls)
            assertTrue(viewModel.state.value.status.isOn)
            assertEquals(DollarAmount.ofCents(99L), viewModel.state.value.dollars)
            assertEquals(FiatAmount(554L, CurrencyCode.BRL), viewModel.state.value.dollarsFiat)
            assertNull(viewModel.state.value.activation)
        }

    @Test
    fun `turning off always passes through the confirmation`() =
        runTest {
            connector.state.value = DollarState.Available(isOn = true)
            connector.dollars = DollarAmount.ofCents(300L)
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.confirm()
            advanceUntilIdle()
            assertTrue(connector.calls.isEmpty())

            viewModel.askToTurnOff()
            advanceUntilIdle()
            assertEquals(6_600L, viewModel.state.value.deactivation?.receivesSats)
            viewModel.keepOn()
            viewModel.confirm()
            advanceUntilIdle()
            assertTrue(connector.calls.isEmpty())

            viewModel.askToTurnOff()
            advanceUntilIdle()
            viewModel.confirm()
            advanceUntilIdle()
            assertEquals(listOf("deactivate"), connector.calls)
            assertNull(viewModel.state.value.deactivation)
        }

    @Test
    fun `a send in progress blocks the switch`() =
        runTest {
            store.records += sendRecord("a", SendStatus.PENDING)
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.confirm()
            advanceUntilIdle()
            assertEquals(DollarProblem.SEND_IN_PROGRESS, viewModel.state.value.problem)
            assertTrue(connector.calls.isEmpty())
        }

    @Test
    fun `offline says so and recovers`() =
        runTest {
            connector.goOffline()
            val viewModel = viewModel()
            advanceUntilIdle()
            assertEquals(DollarProblem.OFFLINE, viewModel.state.value.problem)
            assertFalse(viewModel.state.value.canTurnOn)
            connector.failure = null
            viewModel.refresh()
            advanceUntilIdle()
            assertNull(viewModel.state.value.problem)
            assertNotNull(viewModel.state.value.activation)

            connector.goOffline()
            viewModel.confirm()
            advanceUntilIdle()
            assertEquals(DollarProblem.NOT_CHANGED, viewModel.state.value.problem)
            assertFalse(viewModel.state.value.status.isOn)
        }

    @Test
    fun `bitcoin above the minimum shows as converting`() =
        runTest {
            connector.state.value = DollarState.Available(isOn = true)
            engine.addReceived(LightningPayment("a", "ln-a", 1_700L, null, 0L))
            val viewModel = viewModel()
            advanceUntilIdle()
            assertFalse(viewModel.state.value.isConverting)
            engine.addReceived(LightningPayment("b", "ln-b", 98L, null, 0L))
            viewModel.refresh()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.isConverting)
        }

    @Test
    fun `a withdrawal without an answer blocks the switch`() =
        runTest {
            payoutStore.records += payoutRecord("a")
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.confirm()
            advanceUntilIdle()
            assertEquals(DollarProblem.SEND_IN_PROGRESS, viewModel.state.value.problem)
            assertTrue(connector.calls.isEmpty())
        }
}
