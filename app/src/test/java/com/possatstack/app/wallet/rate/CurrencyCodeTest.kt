package com.possatstack.app.wallet.rate

import org.junit.Assert.assertEquals
import org.junit.Test

class CurrencyCodeTest {
    @Test
    fun `a store saved in reais or without a currency moves to dollars`() {
        assertEquals(CurrencyCode.USD, CurrencyCode.supportedOrDefault("USD"))
        assertEquals(CurrencyCode.USD, CurrencyCode.supportedOrDefault("BRL"))
        assertEquals(CurrencyCode.USD, CurrencyCode.supportedOrDefault(null))
    }
}
