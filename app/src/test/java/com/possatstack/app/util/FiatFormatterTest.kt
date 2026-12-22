package com.possatstack.app.util

import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FiatAmount
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class FiatFormatterTest {
    private fun brl(cents: Long) = FiatFormatter.format(FiatAmount(cents, CurrencyCode.BRL))

    @Test
    fun `formats reais with thousands and cents`() {
        assertEquals("R$ 1.234,56", brl(123_456))
        assertEquals("R$ 99.999,99", brl(9_999_999))
    }

    @Test
    fun `formats zero and values below one real`() {
        assertEquals("R$ 0,00", brl(0))
        assertEquals("R$ 0,05", brl(5))
    }

    @Test
    fun `formats the rate without cents`() {
        assertEquals("R$ 255.470", FiatFormatter.formatRate(BigDecimal("255470.0893"), CurrencyCode.BRL))
    }
}
