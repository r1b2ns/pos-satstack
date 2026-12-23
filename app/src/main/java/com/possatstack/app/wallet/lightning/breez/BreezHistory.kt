package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionInfo
import breez_sdk_spark.ConversionProvider
import breez_sdk_spark.ConversionSide
import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.SdkEvent
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.history.MovementAmount
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.history.MovementKind
import com.possatstack.app.wallet.history.MovementStatus
import com.possatstack.app.wallet.history.WalletHistory
import com.possatstack.app.wallet.history.WalletMovement
import com.possatstack.app.wallet.lightning.LightningEngineState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import java.math.BigDecimal
import java.math.BigInteger
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class BreezHistory
    @Inject
    constructor(private val access: BreezAccess) : WalletHistory {
        override val changes: Flow<Unit> =
            merge(
                access.state.filter { it == LightningEngineState.Ready }.map { },
                access.sdkEvents.filter { it.changesHistory() }.map { },
            )

        override suspend fun movements(sinceEpochMs: Long): List<WalletMovement> {
            val payments =
                access.useSession { session ->
                    val all = LinkedHashMap<String, Payment>()
                    var offset = 0
                    do {
                        val page = session.payments(sinceEpochMs.coerceAtLeast(0) / 1_000L, offset, PAGE_SIZE)
                        page.forEach { all[it.id] = it }
                        offset += page.size
                    } while (page.size == PAGE_SIZE)
                    all.values.toList()
                }
            val (loose, whole) = payments.partition { it.isLooseLeg() }
            return (whole.map(::movement) + loose.groupBy { it.amm()?.conversionId }.values.flatMap(::joinLegs))
                .sortedByDescending { it.atEpochMs }
        }

        private fun joinLegs(legs: List<Payment>): List<WalletMovement> {
            val sent = legs.firstOrNull { it.paymentType == PaymentType.SEND }
            val received = legs.firstOrNull { it.paymentType == PaymentType.RECEIVE }
            if (sent == null || received == null) return legs.map(::movement)
            val conversion =
                MovementConversion(
                    from = sent.movementAmount(),
                    to = received.movementAmount(),
                    fees = listOfNotNull(sent.legFee(), received.legFee()),
                )
            val joined = movement(received).copy(conversion = conversion)
            return listOf(joined) + legs.filter { it !== sent && it !== received }.map(::movement)
        }

        private fun movement(payment: Payment): WalletMovement {
            val isIncoming = payment.paymentType == PaymentType.RECEIVE
            val kind = kindOf(payment, isIncoming)
            val conversion = payment.ammConversion(isLeg = payment.amm() != null)
            val lightning = payment.details as? PaymentDetails.Lightning
            val movement =
                WalletMovement(
                    id = payment.id,
                    kind = kind,
                    isIncoming = isIncoming,
                    status = payment.movementStatus(),
                    amount = payment.movementAmount(),
                    atEpochMs = payment.timestamp.toLong() * 1_000L,
                    fee = payment.fees.takeIf { it.signum() > 0 }?.let { payment.amountOf(it) },
                    conversion = conversion,
                    keptIn =
                        payment.conversionDetails?.status?.let(BreezEventMapper::toKeptIn)
                            .takeIf { kind == MovementKind.LIGHTNING_RECEIVED },
                    invoice = lightning?.invoice,
                    description = lightning?.description?.ifBlank { null },
                    reference = (payment.conversionInfo() as? ConversionInfo.Orchestra)?.quoteId,
                )
            val hasOnlyConverted = movement.status == MovementStatus.FAILED && conversion != null
            return if (hasOnlyConverted) {
                movement.copy(
                    kind = MovementKind.CONVERSION,
                    status = MovementStatus.COMPLETED,
                    isIncoming = true,
                    fee = null,
                    invoice = null,
                )
            } else {
                movement
            }
        }

        private fun kindOf(
            payment: Payment,
            isIncoming: Boolean,
        ): MovementKind {
            val info = payment.conversionInfo()
            return when {
                info is ConversionInfo.Amm && info.status == ConversionStatus.REFUNDED && isIncoming ->
                    MovementKind.CONVERSION_RETURNED
                info is ConversionInfo.Amm -> MovementKind.CONVERSION
                info != null && !isIncoming -> MovementKind.PAYOUT
                else ->
                    when (payment.details) {
                        is PaymentDetails.Lightning ->
                            if (isIncoming) MovementKind.LIGHTNING_RECEIVED else MovementKind.LIGHTNING_SENT
                        is PaymentDetails.Spark, is PaymentDetails.Token ->
                            if (isIncoming) MovementKind.SPARK_RECEIVED else MovementKind.SPARK_SENT
                        is PaymentDetails.Deposit -> MovementKind.ONCHAIN_RECEIVED
                        is PaymentDetails.Withdraw -> MovementKind.ONCHAIN_SENT
                        null -> MovementKind.OTHER
                    }
            }
        }

        private fun SdkEvent.changesHistory(): Boolean =
            when (this) {
                is SdkEvent.Synced,
                is SdkEvent.PaymentPending,
                is SdkEvent.PaymentSucceeded,
                is SdkEvent.PaymentFailed,
                is SdkEvent.PaymentMetadataUpdated,
                -> true
                else -> false
            }

        private companion object {
            const val PAGE_SIZE = 200
        }
    }

internal fun Payment.ammConversion(isLeg: Boolean = false): MovementConversion? {
    val step = conversionDetails?.conversions?.firstOrNull { it.provider == ConversionProvider.AMM } ?: return null
    if (!isLeg && step.status != ConversionStatus.COMPLETED) return null
    return MovementConversion(
        from = step.from.movementAmount(step.from.amount),
        to = step.to.movementAmount(step.to.amount),
        fees = listOf(step.from, step.to).filter { it.fee.signum() > 0 }.map { it.movementAmount(it.fee) },
    )
}

private fun Payment.conversionInfo(): ConversionInfo? =
    when (val current = details) {
        is PaymentDetails.Spark -> current.conversionInfo
        is PaymentDetails.Token -> current.conversionInfo
        is PaymentDetails.Lightning -> current.conversionInfo
        else -> null
    }

private fun Payment.amm(): ConversionInfo.Amm? = conversionInfo() as? ConversionInfo.Amm

private fun Payment.isLooseLeg(): Boolean = amm() != null && ammConversion(isLeg = true) == null

private fun Payment.legFee(): MovementAmount? =
    fees.add(amm()?.fee ?: BigInteger.ZERO).takeIf { it.signum() > 0 }?.let(::amountOf)

private fun Payment.movementAmount(): MovementAmount = amountOf(amount)

private fun Payment.amountOf(value: BigInteger): MovementAmount {
    val metadata = (details as? PaymentDetails.Token)?.metadata ?: return MovementAmount.Bitcoin(value.longValueExact())
    return tokenAmount(value, metadata.identifier, metadata.ticker, metadata.decimals.toInt())
}

private fun ConversionSide.movementAmount(value: BigInteger): MovementAmount {
    val identifier = asset.identifier ?: return MovementAmount.Bitcoin(value.longValueExact())
    return tokenAmount(value, identifier, asset.ticker, asset.decimals.toInt())
}

private fun tokenAmount(
    value: BigInteger,
    identifier: String,
    ticker: String,
    decimals: Int,
): MovementAmount =
    if (identifier == BreezDollar.TOKEN) {
        MovementAmount.Dollar(DollarAmount(value.longValueExact()))
    } else {
        MovementAmount.Token("${BigDecimal(value, decimals).stripTrailingZeros().toPlainString()} $ticker")
    }

private fun Payment.movementStatus(): MovementStatus =
    when (status) {
        PaymentStatus.COMPLETED -> MovementStatus.COMPLETED
        PaymentStatus.PENDING -> MovementStatus.PENDING
        PaymentStatus.FAILED -> MovementStatus.FAILED
    }
