package com.possatstack.app.wallet.rate

import java.util.Currency

@JvmInline
value class CurrencyCode(val value: String) {
    val fractionDigits: Int
        get() = Currency.getInstance(value).defaultFractionDigits

    companion object {
        val BRL = CurrencyCode("BRL")
        val USD = CurrencyCode("USD")
    }
}
