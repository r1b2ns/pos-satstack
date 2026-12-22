package com.possatstack.app.wallet.lightning

data class LightningInvoice(
    val bolt11: String,
    val amountSats: Long,
    val expiresAtEpochMs: Long,
)
