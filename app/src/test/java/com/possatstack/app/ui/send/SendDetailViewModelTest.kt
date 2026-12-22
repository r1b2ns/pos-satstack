package com.possatstack.app.ui.send

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SentPayment
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.fakeSendCoordinator
import com.possatstack.app.wallet.send.sendRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SendDetailViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val engine = FakeLightningEngine()
    private val store = FakeSendRecordStore()
    private val coordinator = fakeSendCoordinator(engine, store)

    @Test
    fun `turns slow after thirty seconds and still shows the result`() =
        runTest {
            store.records += sendRecord("a", SendStatus.PENDING)
            coordinator.start()
            val viewModel = SendDetailViewModel(coordinator, "a") { 0L }
            advanceTimeBy(29_999L)
            assertFalse(viewModel.state.value.isSlow)
            advanceTimeBy(2L)
            assertTrue(viewModel.state.value.isSlow)
            engine.emit(LightningEvent.PaymentSent("a", 2L))
            runCurrent()
            assertEquals(SendStatus.SENT, viewModel.state.value.record?.status)
        }

    @Test
    fun `finds a payment only the wallet knows and says when there is none`() =
        runTest {
            engine.sent = listOf(SentPayment("restored", null, 40L, 1L, SendStatus.SENT, null, 9L))
            val restored = SendDetailViewModel(coordinator, "restored") { 0L }
            val missing = SendDetailViewModel(coordinator, "nope") { 0L }
            advanceUntilIdle()
            assertEquals(40L, restored.state.value.record?.amountSats)
            assertNull(missing.state.value.record)
            assertFalse(missing.state.value.isLoading)
        }

    @Test
    fun `history follows the records`() =
        runTest {
            store.records += sendRecord("a", SendStatus.PENDING)
            coordinator.start()
            val viewModel = SendHistoryViewModel(coordinator)
            advanceUntilIdle()
            engine.emit(LightningEvent.PaymentSendFailed("a"))
            advanceUntilIdle()
            assertEquals(listOf(SendStatus.FAILED), viewModel.state.value.records.map { it.status })
        }
}
