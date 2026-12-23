package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionInfo
import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.CrossChainProvider
import breez_sdk_spark.CrossChainProviderContext
import breez_sdk_spark.CrossChainRoutePair
import breez_sdk_spark.FeePolicy
import breez_sdk_spark.InputType
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentRequest
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.PrepareSendPaymentRequest
import breez_sdk_spark.PrepareSendPaymentResponse
import breez_sdk_spark.SdkEvent
import breez_sdk_spark.SdkException
import breez_sdk_spark.SendPaymentMethod
import breez_sdk_spark.SendPaymentRequest
import breez_sdk_spark.SparkAsset
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.lightning.UnsupportedKind
import com.possatstack.app.wallet.payout.PayoutAsset
import com.possatstack.app.wallet.payout.PayoutConnector
import com.possatstack.app.wallet.payout.PayoutNetwork
import com.possatstack.app.wallet.payout.PayoutQuote
import com.possatstack.app.wallet.payout.PayoutRecord
import com.possatstack.app.wallet.payout.PayoutRoute
import com.possatstack.app.wallet.payout.PayoutSource
import com.possatstack.app.wallet.payout.PayoutState
import com.possatstack.app.wallet.payout.PayoutStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

internal data class BreezPayoutRoute(
    override val network: PayoutNetwork,
    override val asset: PayoutAsset,
    override val sources: Set<PayoutSource>,
    override val minimum: DollarAmount,
    val pair: CrossChainRoutePair,
) : PayoutRoute

internal data class BreezPayoutQuote(
    override val route: PayoutRoute,
    override val address: String,
    override val source: PayoutSource,
    override val amountIn: Long,
    override val receives: DollarAmount,
    override val cost: DollarAmount,
    override val expiresAtEpochMs: Long,
    override val reference: String,
    val prepared: PrepareSendPaymentResponse,
) : PayoutQuote

@Singleton
internal class BreezPayoutConnector
    @Inject
    constructor(private val access: BreezAccess) : PayoutConnector {
        override val changes: Flow<Unit> =
            access.sdkEvents.filter { event ->
                when (event) {
                    is SdkEvent.PaymentMetadataUpdated -> event.payment.isPayoutStep()
                    is SdkEvent.PaymentSucceeded -> event.payment.isPayoutStep()
                    is SdkEvent.PaymentFailed -> event.payment.isPayoutStep()
                    else -> false
                }
            }.map { }

        override suspend fun routes(address: String): List<PayoutRoute> {
            val details = parse(address.trim())
            return access.useSession { it.payoutRoutes(details.v1) }.mapNotNull(::routeOf)
                .sortedWith(compareBy({ it.asset }, { it.network }))
        }

        override suspend fun quote(
            address: String,
            route: PayoutRoute,
            source: PayoutSource,
            amountIn: Long,
        ): PayoutQuote {
            require(route is BreezPayoutRoute) { "route must come from this connector" }
            require(amountIn > 0) { "amountIn must be > 0" }
            val token = if (source == PayoutSource.DOLLARS) BreezDollar.TOKEN else null
            val target = parse(address.trim()).v1.address
            val request =
                PrepareSendPaymentRequest(
                    paymentRequest = PaymentRequest.CrossChain(target, route.pair, null, null),
                    amount = BigInteger.valueOf(amountIn),
                    tokenIdentifier = token,
                    feePolicy = FeePolicy.FEES_INCLUDED,
                )
            val response =
                access.useSession { session ->
                    try {
                        session.prepareSend(request)
                    } catch (exception: SdkException) {
                        throw exception.payoutRejection() ?: exception
                    }
                }
            return quoteOf(route, source, amountIn, token, response)
        }

        override suspend fun pay(
            quote: PayoutQuote,
            id: String,
        ): PayoutState {
            require(quote is BreezPayoutQuote) { "quote must come from this connector" }
            if (access.state.value != LightningEngineState.Ready) {
                throw WalletError.SendRejected(
                    WalletError.LightningUnavailable(LightningUnavailableReason.NOT_STARTED),
                )
            }
            val request =
                SendPaymentRequest(
                    prepareResponse = quote.prepared,
                    options = null,
                    idempotencyKey = id.takeIf { quote.source == PayoutSource.BITCOIN },
                )
            val payment =
                access.useSession { session ->
                    try {
                        session.send(request)
                    } catch (exception: SdkException) {
                        throw exception.payoutRejection()?.let(WalletError::SendRejected) ?: exception
                    }
                }
            return stateOf(payment)
        }

        override suspend fun find(record: PayoutRecord): PayoutState? {
            if (record.source == PayoutSource.BITCOIN) {
                return access.useSession { session ->
                    try {
                        stateOf(session.payment(record.id))
                    } catch (exception: SdkException) {
                        if (exception.isPaymentNotFound()) null else throw exception
                    }
                }
            }
            val since = (record.createdAtEpochMs / 1_000L - CLOCK_SLACK_SECONDS).coerceAtLeast(0)
            val payments = access.useSession { it.tokenSends(BreezDollar.TOKEN, since) }
            val known = payments.firstOrNull { it.orchestra()?.quoteId == record.reference }
            if (known != null) return stateOf(known)
            val untracked =
                payments.firstOrNull {
                    it.conversionInfo() == null && it.amount == BigInteger.valueOf(record.amountIn)
                }
            return untracked?.let(::stateOf)
        }

        private suspend fun parse(text: String): InputType.CrossChainAddress =
            access.useSession { session ->
                try {
                    session.parse(text) as? InputType.CrossChainAddress
                } catch (exception: SdkException.NetworkException) {
                    throw exception
                } catch (_: SdkException) {
                    null
                }
            } ?: throw WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)

        private fun routeOf(pair: CrossChainRoutePair): BreezPayoutRoute? {
            if (pair.provider != CrossChainProvider.ORCHESTRA) return null
            val network = PayoutNetwork.entries.firstOrNull { it.chain == pair.chain.lowercase() } ?: return null
            val asset = PayoutAsset.entries.firstOrNull { it.name == pair.asset.uppercase() } ?: return null
            val accepted =
                pair.acceptedAssets.mapNotNull { option ->
                    when (val spark = option.asset) {
                        SparkAsset.Bitcoin -> PayoutSource.BITCOIN to option.limits
                        is SparkAsset.Token ->
                            (PayoutSource.DOLLARS to option.limits)
                                .takeIf { spark.tokenIdentifier == BreezDollar.TOKEN }
                    }
                }
            if (accepted.isEmpty()) return null
            val minimumCents = accepted.maxOf { (_, limits) -> limits?.minUsdCents?.toLong() ?: 0L }
            return BreezPayoutRoute(
                network = network,
                asset = asset,
                sources = accepted.map { it.first }.toSet(),
                minimum = DollarAmount.ofCents(minimumCents),
                pair = pair,
            )
        }

        private fun quoteOf(
            route: BreezPayoutRoute,
            source: PayoutSource,
            amountIn: Long,
            token: String?,
            response: PrepareSendPaymentResponse,
        ): BreezPayoutQuote {
            val method = response.paymentMethod as? SendPaymentMethod.CrossChainAddress
            val context = method?.providerContext as? CrossChainProviderContext.Orchestra
            if (method == null || context == null) throw WalletError.RouteUnavailable
            val leaves = context.depositAmount.longValueExact()
            val isAsAsked =
                response.tokenIdentifier == token && response.conversionEstimate == null && leaves in 1..amountIn
            if (!isAsAsked) throw WalletError.RouteUnavailable
            val receives = dollars(method.estimatedOut, route.pair)
            return BreezPayoutQuote(
                route = route,
                address = method.recipientAddress,
                source = source,
                amountIn = leaves,
                receives = receives,
                cost = dollars(method.assetAmountIn, route.pair) - receives,
                expiresAtEpochMs = epochMs(method.expiresAt),
                reference = context.quoteId,
                prepared = response,
            )
        }

        private fun dollars(
            amount: BigInteger,
            pair: CrossChainRoutePair,
        ): DollarAmount = dollars(amount, pair.decimals.toInt())

        private fun dollars(
            amount: BigInteger,
            decimals: Int,
        ): DollarAmount =
            DollarAmount(
                BigDecimal(amount, decimals).movePointRight(DOLLAR_DECIMALS).setScale(0, RoundingMode.FLOOR)
                    .longValueExact(),
            )

        private fun epochMs(text: String): Long =
            try {
                Instant.parse(text).toEpochMilli()
            } catch (_: DateTimeParseException) {
                throw WalletError.RouteUnavailable
            }

        private fun stateOf(payment: Payment): PayoutState {
            if (payment.status == PaymentStatus.FAILED) return PayoutState(PayoutStatus.FAILED)
            val info = payment.orchestra() ?: return PayoutState(PayoutStatus.UNCONFIRMED)
            return PayoutState(
                status =
                    when (info.status) {
                        ConversionStatus.PENDING -> PayoutStatus.DELIVERING
                        ConversionStatus.COMPLETED -> PayoutStatus.DELIVERED
                        ConversionStatus.REFUND_NEEDED -> PayoutStatus.REFUNDING
                        ConversionStatus.REFUNDED -> PayoutStatus.REFUNDED
                        ConversionStatus.FAILED -> PayoutStatus.UNCONFIRMED
                    },
                delivered = info.deliveredAmount?.let { dollars(it, info.assetDecimals.toInt()) },
                transaction = info.externalTxHash,
            )
        }

        private fun Payment.conversionInfo(): ConversionInfo? =
            when (val current = details) {
                is PaymentDetails.Spark -> current.conversionInfo
                is PaymentDetails.Token -> current.conversionInfo
                else -> null
            }

        private fun Payment.orchestra(): ConversionInfo.Orchestra? = conversionInfo() as? ConversionInfo.Orchestra

        private fun Payment.isPayoutStep(): Boolean =
            paymentType == PaymentType.SEND && (orchestra() != null || details is PaymentDetails.Token)

        private companion object {
            const val DOLLAR_DECIMALS = 6
            const val CLOCK_SLACK_SECONDS = 60L
        }
    }
