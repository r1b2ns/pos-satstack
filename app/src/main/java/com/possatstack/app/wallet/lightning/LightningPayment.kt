package com.possatstack.app.wallet.lightning

data class LightningPayment(
    val id: String,
    val invoice: String?,
    val amountSats: Long,
    val memo: String?,
    val atEpochMs: Long,
)
