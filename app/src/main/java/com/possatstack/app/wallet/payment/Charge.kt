package com.possatstack.app.wallet.payment

import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.FiatAmount

/**
 * A single charge created by the merchant. Immutable once generated.
 * [ChargeStatus] is tracked separately by [PaymentOrchestrator.chargeStatus].
 */
data class Charge(
    val id: String,
    val method: PaymentMethod,
    val amountSats: Long,
    val memo: String?,
    val payload: ChargePayload,
    val createdAtEpochMs: Long,
    val fiatAmount: FiatAmount? = null,
    val rate: ExchangeRate? = null,
    val expiresAtEpochMs: Long? = null,
)

/**
 * What the UI actually shows to the customer. Each [PaymentMethod] has a
 * matching payload shape so the UI can render it without knowing which
 * engine produced it.
 */
sealed interface ChargePayload {
    data class LightningInvoice(val bolt11: String) : ChargePayload
}

/**
 * State of a charge, observed through [PaymentOrchestrator.chargeStatus].
 *
 * - [Pending]   — charge created, no incoming payment detected yet.
 * - [Detected]  — the payment is on its way but not settled.
 * - [Paid]      — the money arrived.
 * - [Cancelled] — merchant explicitly cancelled the charge.
 * - [Expired]   — the invoice timed out before being paid.
 * - [Failed]    — anything else (sync error, engine error, etc).
 */
sealed interface ChargeStatus {
    data object Pending : ChargeStatus

    data object Detected : ChargeStatus

    data class Paid(val paymentId: String, val atEpochMs: Long) : ChargeStatus

    data object Cancelled : ChargeStatus

    data object Expired : ChargeStatus

    data class Failed(val reason: String) : ChargeStatus
}
