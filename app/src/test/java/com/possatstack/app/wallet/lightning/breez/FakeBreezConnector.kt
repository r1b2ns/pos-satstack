package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.FeePolicy
import breez_sdk_spark.InputType
import breez_sdk_spark.LnurlPayRequest
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.PrepareLnurlPayRequest
import breez_sdk_spark.PrepareLnurlPayResponse
import breez_sdk_spark.PrepareSendPaymentRequest
import breez_sdk_spark.PrepareSendPaymentResponse
import breez_sdk_spark.Rate
import breez_sdk_spark.SdkEvent
import breez_sdk_spark.SdkException
import breez_sdk_spark.SendPaymentMethod
import breez_sdk_spark.SendPaymentRequest
import kotlinx.coroutines.awaitCancellation
import java.math.BigInteger

internal class FakeBreezConnector : BreezConnector {
    val connectedWith = mutableListOf<String>()
    val mnemonicArrays = mutableListOf<CharArray>()
    val failures = ArrayDeque<Exception>()
    var hang = false
    val session = FakeBreezSession()
    lateinit var onEvent: suspend (SdkEvent) -> Unit

    override suspend fun connect(
        settings: BreezSettings,
        mnemonic: CharArray,
        onEvent: suspend (SdkEvent) -> Unit,
    ): BreezSession {
        connectedWith += String(mnemonic)
        mnemonicArrays += mnemonic
        if (hang) awaitCancellation()
        failures.removeFirstOrNull()?.let { throw it }
        settings.storageDir.mkdirs()
        this.onEvent = onEvent
        return session
    }
}

internal class FakeBreezSession : BreezSession {
    var failure: Exception? = null
    var payments: List<Payment> = emptyList()
    var receivedSinceArg: Long? = null
    var disconnectCount = 0
    var disconnectFailure: Exception? = null

    override suspend fun createInvoice(
        amountSats: Long,
        memo: String?,
        expirySeconds: Int,
    ): String {
        failure?.let { throw it }
        return "lnbcrt-$amountSats-$memo-$expirySeconds"
    }

    override suspend fun balanceSats(): Long = 42L

    override suspend fun receivedSince(epochSeconds: Long): List<Payment> {
        receivedSinceArg = epochSeconds
        return payments
    }

    var parsed: InputType? = null
    var parseFailure: Exception? = null
    var prepareFailure: Exception? = null
    var lnurlResponse: PrepareLnurlPayResponse? = null
    var sendResult: Result<Payment> = Result.success(breezPayment(type = PaymentType.SEND))
    var status: PaymentStatus? = null
    var stored: Payment? = null
    var storedFailure: Exception = SdkException.InvalidInput("Not found")
    val prepareRequests = mutableListOf<PrepareSendPaymentRequest>()
    val lnurlRequests = mutableListOf<PrepareLnurlPayRequest>()
    val sendRequests = mutableListOf<SendPaymentRequest>()
    val lnurlSends = mutableListOf<LnurlPayRequest>()
    val statusRequests = mutableListOf<String>()
    var feeSats = 4L

    override suspend fun parse(text: String): InputType {
        parseFailure?.let { throw it }
        return requireNotNull(parsed)
    }

    override suspend fun prepareSend(request: PrepareSendPaymentRequest): PrepareSendPaymentResponse {
        prepareRequests += request
        prepareFailure?.let { throw it }
        val invoice = (parsed as InputType.Bolt11Invoice).v1
        val fixed = invoice.amountMsat?.let { BigInteger.valueOf(((it + 999UL) / 1_000UL).toLong()) }
        return PrepareSendPaymentResponse(
            paymentMethod = SendPaymentMethod.Bolt11Invoice(invoice, null, feeSats.toULong()),
            amount = request.amount ?: requireNotNull(fixed),
            tokenIdentifier = null,
            conversionEstimate = null,
            feePolicy = request.feePolicy ?: FeePolicy.FEES_EXCLUDED,
        )
    }

    override suspend fun prepareLnurlPay(request: PrepareLnurlPayRequest): PrepareLnurlPayResponse {
        lnurlRequests += request
        prepareFailure?.let { throw it }
        return requireNotNull(lnurlResponse)
    }

    override suspend fun send(request: SendPaymentRequest): Payment {
        sendRequests += request
        return sendResult.getOrThrow()
    }

    override suspend fun lnurlPay(request: LnurlPayRequest): Payment {
        lnurlSends += request
        return sendResult.getOrThrow()
    }

    override suspend fun payment(id: String): Payment = stored ?: throw storedFailure

    override suspend fun sendStatus(invoice: String): PaymentStatus? {
        statusRequests += invoice
        return status
    }

    override suspend fun sent(limit: Int): List<Payment> = payments

    override suspend fun fiatRates(): List<Rate> = listOf(Rate("BRL", 560_000.0))

    override suspend fun disconnect() {
        disconnectCount++
        disconnectFailure?.let { throw it }
    }
}
