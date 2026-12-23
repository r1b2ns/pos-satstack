package com.possatstack.app.wallet.lightning

import com.possatstack.app.wallet.history.MovementConversion

data class LightningPayment(
    val id: String,
    val invoice: String?,
    val amountSats: Long,
    val memo: String?,
    val atEpochMs: Long,
    val keptIn: KeptIn? = null,
    val conversion: MovementConversion? = null,
)

enum class KeptIn { DOLLAR, CONVERTING, BITCOIN }
