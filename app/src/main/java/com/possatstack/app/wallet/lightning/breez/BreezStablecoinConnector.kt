package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionEstimate
import breez_sdk_spark.ConversionOptions
import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.ConversionType
import breez_sdk_spark.Network
import breez_sdk_spark.PaymentRequest
import breez_sdk_spark.PrepareSendPaymentRequest
import breez_sdk_spark.SdkEvent
import com.possatstack.app.util.AppLogger
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.ActivationQuote
import com.possatstack.app.wallet.dollar.ConversionMinimums
import com.possatstack.app.wallet.dollar.DeactivationQuote
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatConversion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class BreezStablecoinConnector(
    private val access: BreezAccess,
    private val rates: ExchangeRateProvider,
    private val network: Network,
    scope: CoroutineScope,
) : StablecoinConnector {
    @Inject
    constructor(
        access: BreezAccess,
        rates: ExchangeRateProvider,
        settings: BreezSettings,
    ) : this(access, rates, settings.network, CoroutineScope(SupervisorJob() + Dispatchers.IO))

    private val _state = MutableStateFlow<DollarState>(DollarState.Unavailable)
    override val state: StateFlow<DollarState> = _state.asStateFlow()

    init {
        if (network == Network.MAINNET) {
            scope.launch { access.sdkEvents.collect(::onEvent) }
            scope.launch { access.state.collectLatest(::onEngineState) }
        }
    }

    override suspend fun balance(): DollarAmount {
        requireMainnet()
        return DollarAmount(access.useSession { it.tokenBalance(BreezDollar.TOKEN) }.longValueExact())
    }

    override suspend fun minimums(): ConversionMinimums {
        requireMainnet()
        return access.useSession { session ->
            ConversionMinimums(
                sats = session.conversionMinimum(ConversionType.FromBitcoin, BreezDollar.TOKEN).longValueExact(),
                dollars = DollarAmount(session.conversionMinimum(BreezDollar.toBitcoin, null).longValueExact()),
            )
        }
    }

    override suspend fun quoteActivation(): ActivationQuote {
        val minimum = minimums().sats
        val sats = access.useSession { it.balanceSats() }
        val receives =
            if (sats < minimum) {
                null
            } else {
                estimateOrNull {
                    val cents = FiatConversion.toFiat(sats, rates.rate(CurrencyCode.USD)).minorUnits
                    val target = DollarAmount.ofCents(belowBalance(cents))
                    val estimate = estimate(target.micros, BreezDollar.TOKEN, ConversionType.FromBitcoin)
                    DollarAmount(scale(estimate, sats))
                }
            }
        return ActivationQuote(sats, minimum, receives)
    }

    override suspend fun quoteDeactivation(): DeactivationQuote {
        val minimum = minimums().dollars
        val balance = balance()
        val receives =
            if (balance < minimum) {
                null
            } else {
                estimateOrNull {
                    val sats = FiatConversion.toSats(balance, rates.rate(CurrencyCode.USD))
                    scale(estimate(belowBalance(sats), null, BreezDollar.toBitcoin), balance.micros)
                }
            }
        return DeactivationQuote(balance, minimum, receives)
    }

    override suspend fun activate() = switchTo(isOn = true)

    override suspend fun deactivate() = switchTo(isOn = false)

    private suspend fun switchTo(isOn: Boolean) {
        requireMainnet()
        access.useSession { it.setStableLabel(if (isOn) BreezDollar.LABEL else null) }
        _state.value = DollarState.Available(isOn)
    }

    private suspend fun onEngineState(engineState: LightningEngineState) {
        if (engineState != LightningEngineState.Ready) {
            _state.value = DollarState.Unavailable
            return
        }
        try {
            val label = access.useSession { it.stableLabel() }
            _state.update { DollarState.Available(isOn = label == BreezDollar.LABEL) }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "Could not read the dollar setting: ${exception.javaClass.simpleName}")
        }
    }

    private fun onEvent(event: SdkEvent) {
        val isFailing =
            when (event) {
                is SdkEvent.StableBalanceConversionFailed -> true
                is SdkEvent.PaymentSucceeded -> event.payment.conversionDetails.failure() ?: return
                is SdkEvent.PaymentMetadataUpdated -> event.payment.conversionDetails.failure() ?: return
                else -> return
            }
        _state.update { if (it is DollarState.Available) it.copy(isFailing = isFailing) else it }
    }

    private fun breez_sdk_spark.ConversionDetails?.failure(): Boolean? =
        if (this?.status == ConversionStatus.COMPLETED) false else null

    private suspend fun estimate(
        target: Long,
        token: String?,
        type: ConversionType,
    ): ConversionEstimate =
        access.useSession { session ->
            session.prepareSend(
                PrepareSendPaymentRequest(
                    paymentRequest = PaymentRequest.Input(session.sparkAddress()),
                    amount = BigInteger.valueOf(target),
                    tokenIdentifier = token,
                    conversionOptions = ConversionOptions(type, null, null),
                ),
            )
        }.conversionEstimate ?: throw WalletError.AmountOutOfRange

    private fun scale(
        estimate: ConversionEstimate,
        amountIn: Long,
    ): Long = (estimate.amountOut * BigInteger.valueOf(amountIn) / estimate.amountIn).longValueExact()

    private suspend fun <T : Any> estimateOrNull(block: suspend () -> T): T? =
        try {
            block()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            AppLogger.warning(TAG, "No conversion estimate: ${exception.javaClass.simpleName}")
            null
        }

    private fun belowBalance(amount: Long): Long = (amount * ESTIMATE_PERCENT / 100).coerceAtLeast(1)

    private fun requireMainnet() {
        if (network != Network.MAINNET) {
            throw WalletError.LightningUnavailable(LightningUnavailableReason.NOT_STARTED)
        }
    }

    private companion object {
        const val TAG = "BreezStablecoinConnector"
        const val ESTIMATE_PERCENT = 98L
    }
}
