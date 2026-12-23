package com.possatstack.app.wallet.rate

import java.math.BigDecimal

data class ExchangeRate(
    val currency: CurrencyCode,
    val btcPrice: BigDecimal,
    val source: String,
    val fetchedAtEpochMs: Long,
)
