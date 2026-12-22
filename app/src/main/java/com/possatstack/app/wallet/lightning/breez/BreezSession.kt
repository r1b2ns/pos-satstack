package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.InputType
import breez_sdk_spark.LnurlPayRequest
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PrepareLnurlPayRequest
import breez_sdk_spark.PrepareLnurlPayResponse
import breez_sdk_spark.PrepareSendPaymentRequest
import breez_sdk_spark.PrepareSendPaymentResponse
import breez_sdk_spark.Rate
import breez_sdk_spark.SdkEvent
import breez_sdk_spark.SendPaymentRequest

internal interface BreezConnector {
    suspend fun connect(
        settings: BreezSettings,
        mnemonic: CharArray,
        onEvent: suspend (SdkEvent) -> Unit,
    ): BreezSession
}

internal interface BreezSession {
    suspend fun createInvoice(
        amountSats: Long,
        memo: String?,
        expirySeconds: Int,
    ): String

    suspend fun balanceSats(): Long

    suspend fun receivedSince(epochSeconds: Long): List<Payment>

    suspend fun parse(text: String): InputType

    suspend fun prepareSend(request: PrepareSendPaymentRequest): PrepareSendPaymentResponse

    suspend fun prepareLnurlPay(request: PrepareLnurlPayRequest): PrepareLnurlPayResponse

    suspend fun send(request: SendPaymentRequest): Payment

    suspend fun lnurlPay(request: LnurlPayRequest): Payment

    suspend fun payment(id: String): Payment

    suspend fun sendStatus(invoice: String): PaymentStatus?

    suspend fun sent(limit: Int): List<Payment>

    suspend fun fiatRates(): List<Rate>

    suspend fun disconnect()
}

internal interface FiatRateSource {
    suspend fun fiatRates(): List<Rate>
}
