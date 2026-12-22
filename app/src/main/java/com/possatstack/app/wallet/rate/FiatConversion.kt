package com.possatstack.app.wallet.rate

import java.math.BigDecimal
import java.math.RoundingMode

object FiatConversion {
    private val SATS_PER_BTC = BigDecimal(100_000_000L)

    fun toSats(
        amount: FiatAmount,
        rate: ExchangeRate,
    ): Long {
        require(amount.currency == rate.currency) {
            "amount is in ${amount.currency.value} but rate is in ${rate.currency.value}"
        }
        require(amount.minorUnits >= 0) { "amount must be >= 0" }
        requirePositive(rate)
        return BigDecimal.valueOf(amount.minorUnits, amount.currency.fractionDigits)
            .multiply(SATS_PER_BTC)
            .divide(rate.btcPrice, 0, RoundingMode.CEILING)
            .longValueExact()
    }

    fun toFiat(
        sats: Long,
        rate: ExchangeRate,
    ): FiatAmount {
        require(sats >= 0) { "sats must be >= 0" }
        requirePositive(rate)
        val minorUnits =
            BigDecimal(sats)
                .multiply(rate.btcPrice)
                .movePointRight(rate.currency.fractionDigits)
                .divide(SATS_PER_BTC, 0, RoundingMode.HALF_UP)
                .longValueExact()
        return FiatAmount(minorUnits, rate.currency)
    }

    private fun requirePositive(rate: ExchangeRate) {
        require(rate.btcPrice.signum() > 0) { "rate must be > 0" }
    }
}
