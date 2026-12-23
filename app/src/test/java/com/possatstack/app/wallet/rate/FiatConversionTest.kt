package com.possatstack.app.wallet.rate

import com.possatstack.app.wallet.dollar.DollarAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class FiatConversionTest {
    private fun brl(minorUnits: Long) = FiatAmount(minorUnits, CurrencyCode.BRL)

    private fun rate(
        price: String = "560000",
        currency: CurrencyCode = CurrencyCode.BRL,
    ) = ExchangeRate(currency, BigDecimal(price), "test", 0L)

    @Test
    fun `toSats rounds up`() {
        assertEquals(893L, FiatConversion.toSats(brl(500), rate()))
    }

    @Test
    fun `toSats keeps exact values`() {
        assertEquals(1_000L, FiatConversion.toSats(brl(500), rate("500000")))
    }

    @Test
    fun `toSats handles the smallest and largest amounts`() {
        assertEquals(2L, FiatConversion.toSats(brl(1), rate()))
        assertEquals(17_857_142L + 1L, FiatConversion.toSats(brl(10_000_000), rate()))
        assertEquals(17_857_142L, FiatConversion.toSats(brl(9_999_999), rate()))
    }

    @Test
    fun `toSats never charges less than the fiat amount`() {
        val rate = rate("561234.56")
        for (minorUnits in listOf(1L, 99L, 100L, 1_999L, 123_456L, 9_999_999L)) {
            val sats = BigDecimal(FiatConversion.toSats(brl(minorUnits), rate))
            val worth = sats.multiply(rate.btcPrice).movePointLeft(8)
            assertTrue("$minorUnits", worth >= BigDecimal.valueOf(minorUnits, 2))
        }
    }

    @Test
    fun `toSats respects currencies without minor units`() {
        val jpy = CurrencyCode("JPY")
        assertEquals(5_000L, FiatConversion.toSats(FiatAmount(500, jpy), rate("10000000", jpy)))
    }

    @Test
    fun `toFiat rounds to the nearest minor unit`() {
        assertEquals(brl(500), FiatConversion.toFiat(893, rate()))
        assertEquals(brl(1), FiatConversion.toFiat(1, rate()))
        assertEquals(brl(0), FiatConversion.toFiat(0, rate()))
    }

    @Test
    fun `different currency is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            FiatConversion.toSats(brl(500), rate(currency = CurrencyCode("USD")))
        }
    }

    @Test
    fun `zero and negative rates are rejected`() {
        for (price in listOf("0", "-1")) {
            assertThrows(IllegalArgumentException::class.java) { FiatConversion.toSats(brl(500), rate(price)) }
            assertThrows(IllegalArgumentException::class.java) { FiatConversion.toFiat(893, rate(price)) }
        }
    }

    @Test
    fun `negative amounts are rejected`() {
        assertThrows(IllegalArgumentException::class.java) { FiatConversion.toSats(brl(-1), rate()) }
        assertThrows(IllegalArgumentException::class.java) { FiatConversion.toFiat(-1, rate()) }
    }

    @Test
    fun `dollars become local money and sats through the bitcoin price`() {
        val dollarRate = ExchangeRate(CurrencyCode.USD, BigDecimal("45436.1"), "test", 0L)
        val realRate = ExchangeRate(CurrencyCode.BRL, BigDecimal("257556.98"), "test", 0L)
        val dollars = DollarAmount.ofCents(1_000L)
        assertEquals(FiatAmount(5_669L, CurrencyCode.BRL), FiatConversion.toFiat(dollars, dollarRate, realRate))
        assertEquals(22_008L, FiatConversion.toSats(dollars, dollarRate))
        assertThrows(IllegalArgumentException::class.java) { FiatConversion.toSats(dollars, realRate) }
    }
}
