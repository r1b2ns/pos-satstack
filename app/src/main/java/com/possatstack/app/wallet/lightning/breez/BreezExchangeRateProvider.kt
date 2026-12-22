package com.possatstack.app.wallet.lightning.breez

import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.ExchangeRateProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class BreezExchangeRateProvider(
    private val source: FiatRateSource,
    private val now: () -> Long,
) : ExchangeRateProvider {
    @Inject
    constructor(source: FiatRateSource) : this(source, System::currentTimeMillis)

    private val mutex = Mutex()
    private var cached: Map<String, ExchangeRate> = emptyMap()

    override suspend fun rate(currency: CurrencyCode): ExchangeRate =
        mutex.withLock {
            val current = cached[currency.value]
            if (current != null && now() - current.fetchedAtEpochMs in 0..CACHE_MS) return@withLock current
            try {
                cached = fetch()
                cached[currency.value] ?: throw WalletError.RateUnavailable()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: WalletError.RateUnavailable) {
                throw exception
            } catch (exception: Exception) {
                current ?: throw WalletError.RateUnavailable(exception)
            }
        }

    private suspend fun fetch(): Map<String, ExchangeRate> {
        val rates = source.fiatRates()
        val fetchedAt = now()
        return rates
            .filter { it.value.isFinite() && it.value > 0 }
            .associate {
                it.coin to ExchangeRate(CurrencyCode(it.coin), BigDecimal.valueOf(it.value), SOURCE, fetchedAt)
            }
    }

    private companion object {
        const val CACHE_MS = 60_000L
        const val SOURCE = "Breez"
    }
}
