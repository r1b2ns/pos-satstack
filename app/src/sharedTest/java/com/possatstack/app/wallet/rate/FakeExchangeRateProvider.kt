package com.possatstack.app.wallet.rate

import java.math.BigDecimal

class FakeExchangeRateProvider(
    var btcPrice: BigDecimal = BigDecimal("560000"),
    private val now: () -> Long = System::currentTimeMillis,
) : ExchangeRateProvider {
    var dollarPrice: BigDecimal = BigDecimal("100000")
    var failure: Throwable? = null
    var staleResponses = 0
    var requestCount = 0
    private var last: ExchangeRate? = null

    fun current(): ExchangeRate? = last

    override suspend fun rate(currency: CurrencyCode): ExchangeRate {
        requestCount++
        failure?.let { throw it }
        val age = if (staleResponses > 0) STALE_AGE_MS else 0L
        if (staleResponses > 0) staleResponses--
        return ExchangeRate(currency, priceOf(currency), "fake", now() - age).also { last = it }
    }

    private fun priceOf(currency: CurrencyCode) = if (currency == CurrencyCode.USD) dollarPrice else btcPrice

    companion object {
        const val STALE_AGE_MS = 5 * 60 * 1_000L + 1
    }
}
