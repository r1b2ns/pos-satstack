package com.possatstack.app.ui.payout

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.payout.AutoPayoutPause
import com.possatstack.app.wallet.payout.AutoPayoutRule
import com.possatstack.app.wallet.payout.FakeAutoPayoutRuleStore
import com.possatstack.app.wallet.payout.FakePayoutRecordStore
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.payout.destination
import com.possatstack.app.wallet.payout.fakeAutoPayouts
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.payout.payoutRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AutoPayoutViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val delivered = payoutRecord("old", PayoutStatus.DELIVERED)
    private val records = FakePayoutRecordStore()
    private val rules = FakeAutoPayoutRuleStore()

    private fun viewModel(): AutoPayoutViewModel {
        val payouts = fakePayoutCoordinator(store = records)
        return AutoPayoutViewModel(fakeAutoPayouts(payouts = payouts, store = rules), payouts)
    }

    @Test
    fun `without a delivered withdrawal it cannot be turned on`() =
        runTest {
            records.records += payoutRecord("failed", PayoutStatus.FAILED)
            val viewModel = viewModel()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.destinations.isEmpty())
            viewModel.turnOn()
            advanceUntilIdle()
            assertNull(rules.rule)
        }

    @Test
    fun `turns on with the chosen amount and turns off`() =
        runTest {
            records.records += delivered
            records.records += delivered.copy(id = "again")
            val viewModel = viewModel()
            advanceUntilIdle()
            assertEquals(delivered.destination, viewModel.state.value.destination)
            viewModel.chooseThreshold(DollarAmount.ofCents(5_000L))
            viewModel.turnOn()
            advanceUntilIdle()
            assertEquals(50_000_000L, rules.rule?.thresholdMicros)
            assertEquals(rules.rule, viewModel.state.value.rule)
            viewModel.turnOff()
            advanceUntilIdle()
            assertNull(rules.rule)
            assertNull(viewModel.state.value.rule)
        }

    @Test
    fun `shows why it paused`() =
        runTest {
            rules.rule = AutoPayoutRule(delivered.address, delivered.network, delivered.asset, 20_000_000L, 0L)
            records.records += payoutRecord("back", PayoutStatus.REFUNDED).copy(isAutomatic = true)
            val viewModel = viewModel()
            advanceUntilIdle()
            assertEquals(AutoPayoutPause.RETURNED, viewModel.state.value.pause)
        }

    @Test
    fun `a rule that was not saved is not on`() =
        runTest {
            records.records += delivered
            rules.saveFailure = IOException("full")
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.turnOn()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.hasFailed)
            assertFalse(viewModel.state.value.isWorking)
            assertNull(viewModel.state.value.rule)
        }
}
