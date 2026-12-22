package com.possatstack.app.ui.charge

import com.possatstack.app.MainDispatcherRule
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.store.StoreProfile
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.payment.Charge
import com.possatstack.app.wallet.payment.ChargeStatus
import com.possatstack.app.wallet.payment.FakePaymentOrchestrator
import com.possatstack.app.wallet.payment.PaymentMethod
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChargeDetailsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val orchestrator = FakePaymentOrchestrator()
    private val fiveReais = FiatAmount(500, CurrencyCode.BRL)

    private suspend fun newCharge() = orchestrator.createCharge(PaymentMethod.Lightning, fiveReais, "Coffee")

    private fun TestScope.newViewModel(charge: Charge) =
        ChargeDetailsViewModel(
            orchestrator = orchestrator,
            walletEngine = FakeOnChainWalletEngine(),
            chargeCreator = ChargeCreator(orchestrator, FakeLightningEngine()),
            chargeId = charge.id,
            now = { testScheduler.currentTime },
        )

    @Test
    fun `counts down while waiting and stops at zero`() =
        runTest {
            val viewModel = newViewModel(newCharge())
            runCurrent()
            assertEquals(600_000L, viewModel.state.value.remainingMs)
            advanceTimeBy(5_001L)
            assertEquals(595_000L, viewModel.state.value.remainingMs)
            advanceUntilIdle()
            assertEquals(0L, viewModel.state.value.remainingMs)
        }

    @Test
    fun `follows the charge until it is paid`() =
        runTest {
            val charge = newCharge()
            val viewModel = newViewModel(charge)
            runCurrent()
            orchestrator.emitStatus(charge.id, ChargeStatus.Detected(null))
            runCurrent()
            assertEquals(ChargeStatus.Detected(null), viewModel.state.value.status)
            orchestrator.emitStatus(charge.id, ChargeStatus.Paid("payment-1", 42L))
            runCurrent()
            assertEquals(ChargeStatus.Paid("payment-1", 42L), viewModel.state.value.status)
        }

    @Test
    fun `a payment that arrives after the expiry is still shown`() =
        runTest {
            val charge = newCharge()
            val viewModel = newViewModel(charge)
            orchestrator.emitStatus(charge.id, ChargeStatus.Expired)
            runCurrent()
            assertEquals(ChargeStatus.Expired, viewModel.state.value.status)
            orchestrator.emitStatus(charge.id, ChargeStatus.Paid("late", 42L))
            runCurrent()
            assertEquals(ChargeStatus.Paid("late", 42L), viewModel.state.value.status)
        }

    @Test
    fun `retry creates another charge with the same value`() =
        runTest {
            val charge = newCharge()
            val viewModel = newViewModel(charge)
            orchestrator.emitStatus(charge.id, ChargeStatus.Expired)
            var retriedId: String? = null
            viewModel.retry { retriedId = it }
            advanceUntilIdle()

            assertEquals(Triple(PaymentMethod.Lightning, fiveReais, "Coffee"), orchestrator.createRequests.last())
            assertEquals(fiveReais, orchestrator.getCharge(requireNotNull(retriedId))?.fiatAmount)
        }

    @Test
    fun `retry without network shows the problem`() =
        runTest {
            val charge = newCharge()
            orchestrator.emitStatus(charge.id, ChargeStatus.Expired)
            orchestrator.createChargeResult =
                Result.failure(WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK))
            val viewModel = newViewModel(charge)
            viewModel.retry { error("should not be called") }
            advanceUntilIdle()
            assertEquals(ChargeProblem.NO_NETWORK, viewModel.state.value.problem)
        }

    @Test
    fun `cancel reaches the orchestrator`() =
        runTest {
            val charge = newCharge()
            newViewModel(charge).cancel()
            advanceUntilIdle()
            assertEquals(listOf(charge.id), orchestrator.cancelledIds)
        }

    @Test
    fun `the receipt has the store and the payment time`() =
        runTest {
            val charge = newCharge()
            val settings = FakeStoreSettings(StoreProfile("Padaria", CurrencyCode.BRL))
            val viewModel = ChargePaidViewModel(orchestrator, settings, charge.id)
            runCurrent()
            assertNull(viewModel.state.value.paidAtEpochMs)
            orchestrator.emitStatus(charge.id, ChargeStatus.Paid("payment-1", 42L))
            runCurrent()
            assertEquals(ChargePaidViewModel.State(charge, "Padaria", 42L), viewModel.state.value)
        }
}
