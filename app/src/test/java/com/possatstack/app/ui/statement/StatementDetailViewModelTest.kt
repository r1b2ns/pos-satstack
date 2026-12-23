package com.possatstack.app.ui.statement

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.statement.EntryStatus
import com.possatstack.app.statement.fakeStatementRepository
import com.possatstack.app.wallet.history.FakeWalletHistory
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.history.MovementKind
import com.possatstack.app.wallet.history.MovementStatus
import com.possatstack.app.wallet.history.micros
import com.possatstack.app.wallet.history.movement
import com.possatstack.app.wallet.history.sats
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class StatementDetailViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val history = FakeWalletHistory()

    @Test
    fun `follows the movement until it settles`() =
        runTest {
            history.movements += movement("c", MovementKind.CONVERSION, status = MovementStatus.PENDING)
            val viewModel = StatementDetailViewModel(fakeStatementRepository(history), "c")
            advanceUntilIdle()
            assertEquals(EntryStatus.PENDING, viewModel.state.value.entry?.status)
            history.movements[0] = movement("c", MovementKind.CONVERSION)
            history.changes.emit(Unit)
            advanceUntilIdle()
            assertEquals(EntryStatus.DONE, viewModel.state.value.entry?.status)
        }

    @Test
    fun `an unknown movement is reported`() =
        runTest {
            val viewModel = StatementDetailViewModel(fakeStatementRepository(history), "x")
            advanceUntilIdle()
            assertNull(viewModel.state.value.entry)
            assertFalse(viewModel.state.value.isLoading)
        }

    @Test
    fun `the price of a conversion is the same in both directions`() {
        val price = BigDecimal("50000.00")
        assertEquals(price, MovementConversion(sats(2_000L), micros(1_000_000L), emptyList()).dollarsPerBitcoin)
        assertEquals(price, MovementConversion(micros(1_000_000L), sats(2_000L), emptyList()).dollarsPerBitcoin)
        assertNull(MovementConversion(sats(1L), sats(1L), emptyList()).dollarsPerBitcoin)
        assertNull(MovementConversion(sats(0L), micros(1L), emptyList()).dollarsPerBitcoin)
    }
}
