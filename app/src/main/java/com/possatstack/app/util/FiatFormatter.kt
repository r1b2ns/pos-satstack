package com.possatstack.app.util

import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FiatAmount
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

object FiatFormatter {
    private const val DOLLAR_SYMBOL = "US$"
    private val BRAZIL = Locale("pt", "BR")

    fun format(amount: FiatAmount): String = "${symbol(amount.currency)} ${formatNumber(amount)}"

    fun formatNumber(amount: FiatAmount): String {
        val digits = amount.currency.fractionDigits
        return number(amount.currency, BigDecimal.valueOf(amount.minorUnits, digits), digits)
    }

    fun formatRate(
        price: BigDecimal,
        currency: CurrencyCode,
    ): String = "${symbol(currency)} ${number(currency, price.setScale(0, RoundingMode.HALF_UP), 0)}"

    fun symbol(currency: CurrencyCode): String =
        if (currency == CurrencyCode.USD) {
            DOLLAR_SYMBOL
        } else {
            Currency.getInstance(currency.value).getSymbol(localeOf(currency))
        }

    private fun number(
        currency: CurrencyCode,
        value: BigDecimal,
        digits: Int,
    ): String =
        NumberFormat.getNumberInstance(localeOf(currency))
            .apply {
                minimumFractionDigits = digits
                maximumFractionDigits = digits
            }
            .format(value)

    private fun localeOf(currency: CurrencyCode): Locale =
        if (currency == CurrencyCode.BRL) BRAZIL else Locale.getDefault()
}
