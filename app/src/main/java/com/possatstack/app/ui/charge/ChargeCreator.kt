package com.possatstack.app.ui.charge

import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.payment.Charge
import com.possatstack.app.wallet.payment.PaymentMethod
import com.possatstack.app.wallet.payment.PaymentOrchestrator
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

enum class ChargeProblem { NO_NETWORK, NO_RATE, STARTING, NO_WALLET, INVALID_API_KEY, OTHER }

sealed interface ChargeResult {
    data class Created(val charge: Charge) : ChargeResult

    data class Failed(val problem: ChargeProblem) : ChargeResult
}

class ChargeCreator
    @Inject
    constructor(
        private val orchestrator: PaymentOrchestrator,
        private val engine: LightningEngine,
    ) {
        suspend fun create(
            amount: FiatAmount,
            memo: String?,
        ): ChargeResult {
            withTimeoutOrNull(START_TIMEOUT_MS) {
                engine.state.first { it != LightningEngineState.Starting && it != LightningEngineState.Stopped }
            }
            return try {
                withTimeoutOrNull(CREATE_TIMEOUT_MS) {
                    ChargeResult.Created(orchestrator.createCharge(PaymentMethod.Lightning, amount, memo))
                } ?: ChargeResult.Failed(ChargeProblem.NO_NETWORK)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                AppLogger.warning(TAG, "Charge failed: ${exception.javaClass.simpleName}")
                ChargeResult.Failed(exception.toProblem())
            }
        }

        private fun Throwable.toProblem(): ChargeProblem =
            when (this) {
                is WalletError.LightningUnavailable ->
                    when (reason) {
                        LightningUnavailableReason.NOT_STARTED -> ChargeProblem.STARTING
                        LightningUnavailableReason.NO_WALLET -> ChargeProblem.NO_WALLET
                        LightningUnavailableReason.NO_NETWORK -> ChargeProblem.NO_NETWORK
                        LightningUnavailableReason.INVALID_API_KEY -> ChargeProblem.INVALID_API_KEY
                        LightningUnavailableReason.SDK_ERROR -> ChargeProblem.OTHER
                    }
                is WalletError.RateUnavailable ->
                    (cause as? WalletError.LightningUnavailable)?.toProblem()
                        ?.takeIf { it != ChargeProblem.OTHER } ?: ChargeProblem.NO_RATE
                is WalletError.NoWallet -> ChargeProblem.NO_WALLET
                else -> ChargeProblem.OTHER
            }

        private companion object {
            const val TAG = "ChargeCreator"
            const val START_TIMEOUT_MS = 10_000L
            const val CREATE_TIMEOUT_MS = 30_000L
        }
    }
