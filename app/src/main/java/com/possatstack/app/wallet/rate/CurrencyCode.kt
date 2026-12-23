package com.possatstack.app.wallet.rate

import java.util.Currency

@JvmInline
value class CurrencyCode(val value: String) {
    val fractionDigits: Int
        get() = Currency.getInstance(value).defaultFractionDigits

    companion object {
        val BRL = CurrencyCode("BRL")
        val USD = CurrencyCode("USD")
        val DEFAULT = USD
        private val SUPPORTED = setOf(USD)

        fun supportedOrDefault(value: String?): CurrencyCode = SUPPORTED.firstOrNull { it.value == value } ?: DEFAULT
    }
}
