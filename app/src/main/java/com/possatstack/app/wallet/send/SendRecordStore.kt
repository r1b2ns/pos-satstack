package com.possatstack.app.wallet.send

import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.ExchangeRate
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.serialization.Serializable

enum class SendFailure { INSUFFICIENT_FUNDS, EXPIRED, FEE_CHANGED, WRONG_NETWORK, WALLET_OFFLINE, NOT_DELIVERED }

@Serializable
data class SendRecord(
    val id: String,
    val invoice: String,
    val input: String,
    val recipient: String?,
    val description: String?,
    val amountSats: Long,
    val feeSats: Long,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val status: SendStatus = SendStatus.PENDING,
    val failure: SendFailure? = null,
    val minorUnits: Long? = null,
    val currency: String? = null,
    val btcPrice: String? = null,
    val rateSource: String? = null,
    val rateFetchedAtEpochMs: Long? = null,
    val refundOf: String? = null,
    val dollarMicros: Long? = null,
) {
    val totalSats: Long
        get() = amountSats + feeSats

    val dollars: DollarAmount?
        get() = dollarMicros?.let(::DollarAmount)

    val fiatAmount: FiatAmount?
        get() = if (minorUnits == null || currency == null) null else FiatAmount(minorUnits, CurrencyCode(currency))

    val rate: ExchangeRate?
        get() =
            if (currency == null || btcPrice == null) {
                null
            } else {
                ExchangeRate(
                    CurrencyCode(currency),
                    btcPrice.toBigDecimal(),
                    rateSource.orEmpty(),
                    rateFetchedAtEpochMs ?: createdAtEpochMs,
                )
            }
}

interface SendRecordStore {
    suspend fun save(record: SendRecord)

    suspend fun all(): List<SendRecord>

    suspend fun clear()
}
