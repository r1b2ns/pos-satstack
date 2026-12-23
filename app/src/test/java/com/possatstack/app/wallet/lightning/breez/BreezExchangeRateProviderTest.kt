package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.Rate
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.rate.CurrencyCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal

class BreezExchangeRateProviderTest {
    private class FakeSource(var rates: List<Rate>) : FiatRateSource {
        var calls = 0
        var failure: Exception? = null

        override suspend fun fiatRates(): List<Rate> {
            calls++
            failure?.let { throw it }
            return rates
        }
    }

    private var time = 1_000_000L
    private val source = FakeSource(listOf(Rate("USD", 100_000.0), Rate("BRL", 560_000.5)))
    private val provider = BreezExchangeRateProvider(source) { time }

    @Test
    fun `finds the currency and records when it was fetched`() =
        runTest {
            val rate = provider.rate(CurrencyCode.BRL)
            assertEquals(CurrencyCode.BRL, rate.currency)
            assertEquals(BigDecimal("560000.5"), rate.btcPrice)
            assertEquals(1_000_000L, rate.fetchedAtEpochMs)
        }

    @Test
    fun `reuses the rate for sixty seconds`() =
        runTest {
            provider.rate(CurrencyCode.BRL)
            time += 60_000L
            provider.rate(CurrencyCode.BRL)
            assertEquals(1, source.calls)
            time += 1L
            provider.rate(CurrencyCode.BRL)
            assertEquals(2, source.calls)
        }

    @Test
    fun `clock moved back does not freeze the rate`() =
        runTest {
            provider.rate(CurrencyCode.BRL)
            time -= 500_000L
            provider.rate(CurrencyCode.BRL)
            assertEquals(2, source.calls)
        }

    @Test
    fun `failed refresh returns the last rate with its original time`() =
        runTest {
            provider.rate(CurrencyCode.BRL)
            time += 120_000L
            source.failure = IllegalStateException("offline")
            assertEquals(1_000_000L, provider.rate(CurrencyCode.BRL).fetchedAtEpochMs)
        }

    @Test
    fun `fails without the currency, with an unusable value or without any rate`() {
        source.rates = listOf(Rate("USD", 100_000.0))
        assertThrows(WalletError.RateUnavailable::class.java) { runTest { provider.rate(CurrencyCode.BRL) } }
        listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY).forEach {
            source.rates = listOf(Rate("BRL", it))
            assertThrows(WalletError.RateUnavailable::class.java) { runTest { provider.rate(CurrencyCode.BRL) } }
        }
        source.failure = IllegalStateException("offline")
        assertThrows(WalletError.RateUnavailable::class.java) { runTest { provider.rate(CurrencyCode.BRL) } }
    }
}
