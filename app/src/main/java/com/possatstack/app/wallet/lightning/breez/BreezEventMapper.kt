package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionStatus
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.SdkEvent
import com.possatstack.app.wallet.lightning.KeptIn
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SentPayment

internal object BreezEventMapper {
    fun toLightningEvent(event: SdkEvent): LightningEvent? =
        when (event) {
            is SdkEvent.Synced -> LightningEvent.Synced
            is SdkEvent.PaymentPending ->
                receivedOverLightning(event.payment)?.let { LightningEvent.PaymentDetected(it.invoice) }
            is SdkEvent.PaymentSucceeded ->
                if (event.payment.paymentType == PaymentType.SEND) {
                    LightningEvent.PaymentSent(
                        paymentId = event.payment.id,
                        feeSats = event.payment.fees.longValueExact(),
                        invoice = event.payment.invoiceOrNull(),
                    )
                } else {
                    receivedOverLightning(event.payment)?.let {
                        LightningEvent.PaymentReceived(
                            paymentId = event.payment.id,
                            invoice = it.invoice,
                            amountSats = event.payment.amount.longValueExact(),
                            atEpochMs = event.payment.epochMs(),
                        )
                    }
                }
            is SdkEvent.PaymentFailed ->
                event.payment.takeIf { it.paymentType == PaymentType.SEND }
                    ?.let { LightningEvent.PaymentSendFailed(it.id, it.invoiceOrNull()) }
            else -> null
        }

    fun toLightningPayment(payment: Payment): LightningPayment? =
        receivedOverLightning(payment)?.let {
            LightningPayment(
                id = payment.id,
                invoice = it.invoice,
                amountSats = payment.amount.longValueExact(),
                memo = it.description?.ifEmpty { null },
                atEpochMs = payment.epochMs(),
                keptIn = payment.conversionDetails?.status?.let(::toKeptIn),
                conversion = payment.ammConversion(),
            )
        }

    fun toKeptIn(status: ConversionStatus): KeptIn =
        when (status) {
            ConversionStatus.COMPLETED -> KeptIn.DOLLAR
            ConversionStatus.PENDING -> KeptIn.CONVERTING
            ConversionStatus.FAILED, ConversionStatus.REFUND_NEEDED, ConversionStatus.REFUNDED -> KeptIn.BITCOIN
        }

    fun toSendState(payment: Payment): SendState =
        SendState(toSendStatus(payment.status), payment.fees.longValueExact())

    fun toSendStatus(status: PaymentStatus): SendStatus =
        when (status) {
            PaymentStatus.COMPLETED -> SendStatus.SENT
            PaymentStatus.PENDING -> SendStatus.PENDING
            PaymentStatus.FAILED -> SendStatus.FAILED
        }

    fun toSentPayment(payment: Payment): SentPayment? {
        if (payment.isConversionStep()) return null
        val lightning = payment.details as? PaymentDetails.Lightning
        return SentPayment(
            id = payment.id,
            invoice = lightning?.invoice,
            amountSats = payment.amount.longValueExact(),
            feeSats = payment.fees.longValueExact(),
            status = toSendStatus(payment.status),
            description = lightning?.description?.ifBlank { null },
            atEpochMs = payment.epochMs(),
        )
    }

    private fun receivedOverLightning(payment: Payment): PaymentDetails.Lightning? =
        (payment.details as? PaymentDetails.Lightning)?.takeIf { payment.paymentType == PaymentType.RECEIVE }

    private fun Payment.invoiceOrNull(): String? = (details as? PaymentDetails.Lightning)?.invoice

    private fun Payment.isConversionStep(): Boolean =
        when (val current = details) {
            is PaymentDetails.Spark -> current.conversionInfo != null
            is PaymentDetails.Token -> true
            else -> false
        }

    private fun Payment.epochMs(): Long = timestamp.toLong() * 1_000L
}
