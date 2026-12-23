package com.possatstack.app.wallet.lightning

sealed interface LightningEvent {
    data class PaymentDetected(val invoice: String) : LightningEvent

    data class PaymentReceived(
        val paymentId: String,
        val invoice: String,
        val amountSats: Long,
        val atEpochMs: Long,
    ) : LightningEvent

    data class PaymentSent(val paymentId: String, val feeSats: Long, val invoice: String? = null) : LightningEvent

    data class PaymentSendFailed(val paymentId: String, val invoice: String? = null) : LightningEvent

    data object Synced : LightningEvent
}
