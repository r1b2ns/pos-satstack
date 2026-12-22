package com.possatstack.app.wallet.rate

interface ExchangeRateProvider {
    suspend fun rate(currency: CurrencyCode): ExchangeRate
}
