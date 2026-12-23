package com.possatstack.app.ui.statement

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.statement.EntryType
import com.possatstack.app.statement.StatementPeriod
import com.possatstack.app.statement.fakeStatementRepository
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.history.FakeWalletHistory
import com.possatstack.app.wallet.history.MovementKind
import com.possatstack.app.wallet.history.MovementStatus
import com.possatstack.app.wallet.history.micros
import com.possatstack.app.wallet.history.movement
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StatementViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val now = System.currentTimeMillis()
    private val history = FakeWalletHistory()
    private val engine = FakeLightningEngine()

    private fun viewModel() = StatementViewModel(fakeStatementRepository(history, engine)).also { it.refresh() }

    private fun StatementViewModel.ids() = state.value.settled.map { it.id }

    @Test
    fun `filters by kind and keeps what is waiting apart`() =
        runTest {
            history.movements += movement("sale", at = now)
            history.movements += movement("spark", MovementKind.SPARK_RECEIVED, at = now)
            history.movements += movement("send", MovementKind.LIGHTNING_SENT, at = now)
            history.movements += movement("other", MovementKind.OTHER, at = now)
            history.movements +=
                movement("turning", MovementKind.CONVERSION, micros(1L), now, MovementStatus.PENDING)
            val viewModel = viewModel()
            advanceUntilIdle()
            assertEquals(4, viewModel.ids().size)
            assertEquals("turning", viewModel.state.value.waiting.single().id)
            viewModel.chooseFilter(StatementFilter.SALES)
            assertEquals(setOf("sale", "spark"), viewModel.ids().toSet())
            assertTrue(viewModel.state.value.waiting.isEmpty())
            viewModel.chooseFilter(StatementFilter.SENDS)
            assertEquals(listOf("send"), viewModel.ids())
            viewModel.chooseFilter(StatementFilter.CONVERSIONS)
            assertEquals(EntryType.CONVERSION, viewModel.state.value.waiting.single().type)
        }

    @Test
    fun `changing the period reads again and new movements arrive on their own`() =
        runTest {
            history.movements += movement("old", at = 1L)
            val viewModel = viewModel()
            advanceUntilIdle()
            assertTrue(viewModel.ids().isEmpty())
            viewModel.choosePeriod(StatementPeriod.ALL)
            assertNull(viewModel.state.value.statement)
            advanceUntilIdle()
            assertEquals(listOf("old"), viewModel.ids())
            history.movements += movement("new", at = now)
            history.changes.emit(Unit)
            advanceUntilIdle()
            assertEquals(listOf("new", "old"), viewModel.ids())
        }

    @Test
    fun `a failure keeps the last list and a starting wallet is not a failure`() =
        runTest {
            history.movements += movement("sale", at = now)
            engine.start()
            val viewModel = viewModel()
            advanceUntilIdle()
            history.failure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
            viewModel.refresh()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.isUnavailable)
            assertNotNull(viewModel.state.value.statement)

            engine.stop()
            assertEquals(LightningEngineState.Stopped, engine.state.value)
            val starting = viewModel()
            advanceUntilIdle()
            assertEquals(false, starting.state.value.isUnavailable)
        }
}
