package com.possatstack.app.wallet.payment

import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.serialization.Serializable

@Serializable
data class ChargeRecord(
    val invoice: String,
    val minorUnits: Long,
    val currency: String,
    val btcPrice: String,
    val rateSource: String,
    val rateFetchedAtEpochMs: Long,
    val createdAtEpochMs: Long,
) {
    val fiatAmount: FiatAmount
        get() = FiatAmount(minorUnits, CurrencyCode(currency))

    val rate: ExchangeRate
        get() = ExchangeRate(CurrencyCode(currency), btcPrice.toBigDecimal(), rateSource, rateFetchedAtEpochMs)
}

interface ChargeRecordStore {
    suspend fun save(record: ChargeRecord)

    suspend fun byInvoice(): Map<String, ChargeRecord>

    suspend fun clear()
}
