package com.possatstack.app.wallet.rate

import com.possatstack.app.wallet.dollar.DollarAmount
import java.math.BigDecimal
import java.math.RoundingMode

object FiatConversion {
    private val SATS_PER_BTC = BigDecimal(100_000_000L)
    private const val DOLLAR_DECIMALS = 6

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

    fun toSats(
        dollars: DollarAmount,
        dollarRate: ExchangeRate,
    ): Long {
        requireDollarRate(dollarRate)
        return BigDecimal.valueOf(dollars.micros, DOLLAR_DECIMALS)
            .multiply(SATS_PER_BTC)
            .divide(dollarRate.btcPrice, 0, RoundingMode.FLOOR)
            .longValueExact()
    }

    fun toFiat(
        dollars: DollarAmount,
        dollarRate: ExchangeRate,
        rate: ExchangeRate,
    ): FiatAmount {
        requireDollarRate(dollarRate)
        requirePositive(rate)
        val minorUnits =
            BigDecimal.valueOf(dollars.micros, DOLLAR_DECIMALS)
                .multiply(rate.btcPrice)
                .movePointRight(rate.currency.fractionDigits)
                .divide(dollarRate.btcPrice, 0, RoundingMode.HALF_UP)
                .longValueExact()
        return FiatAmount(minorUnits, rate.currency)
    }

    private fun requireDollarRate(rate: ExchangeRate) {
        require(rate.currency == CurrencyCode.USD) { "rate must be in USD but is in ${rate.currency.value}" }
        requirePositive(rate)
    }

    private fun requirePositive(rate: ExchangeRate) {
        require(rate.btcPrice.signum() > 0) { "rate must be > 0" }
    }
}
