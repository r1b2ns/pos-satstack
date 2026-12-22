package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.SdkEvent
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
                    LightningEvent.PaymentSent(event.payment.id, event.payment.fees.longValueExact())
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
                    ?.let { LightningEvent.PaymentSendFailed(it.id) }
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
            )
        }

    fun toSendState(payment: Payment): SendState =
        SendState(toSendStatus(payment.status), payment.fees.longValueExact())

    fun toSendStatus(status: PaymentStatus): SendStatus =
        when (status) {
            PaymentStatus.COMPLETED -> SendStatus.SENT
            PaymentStatus.PENDING -> SendStatus.PENDING
            PaymentStatus.FAILED -> SendStatus.FAILED
        }

    fun toSentPayment(payment: Payment): SentPayment {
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

    private fun Payment.epochMs(): Long = timestamp.toLong() * 1_000L
}
