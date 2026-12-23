package com.possatstack.app.util

import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FiatAmount
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

class FiatFormatterTest {
    private val original = Locale.getDefault()

    @After
    fun tearDown() = Locale.setDefault(original)

    private fun usd(cents: Long) = FiatFormatter.format(FiatAmount(cents, CurrencyCode.USD))

    @Test
    fun `dollars keep the same symbol and follow the language for the separators`() {
        Locale.setDefault(Locale("pt", "BR"))
        assertEquals("US$ 1.234,56", usd(123_456))
        assertEquals("US$ 100.000", FiatFormatter.formatRate(BigDecimal("100000.4"), CurrencyCode.USD))
        Locale.setDefault(Locale.US)
        assertEquals("US$ 1,234.56", usd(123_456))
        assertEquals("US$ 0.05", usd(5))
    }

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
