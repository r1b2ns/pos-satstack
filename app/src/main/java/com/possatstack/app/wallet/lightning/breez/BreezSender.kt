package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.BitcoinNetwork
import breez_sdk_spark.Bolt11InvoiceDetails
import breez_sdk_spark.ConversionEstimate
import breez_sdk_spark.ConversionOptions
import breez_sdk_spark.FeePolicy
import breez_sdk_spark.InputType
import breez_sdk_spark.LnurlPayRequest
import breez_sdk_spark.LnurlPayRequestDetails
import breez_sdk_spark.Network
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentRequest
import breez_sdk_spark.PrepareLnurlPayRequest
import breez_sdk_spark.PrepareLnurlPayResponse
import breez_sdk_spark.PrepareSendPaymentRequest
import breez_sdk_spark.PrepareSendPaymentResponse
import breez_sdk_spark.SdkException
import breez_sdk_spark.SendPaymentMethod
import breez_sdk_spark.SendPaymentOptions
import breez_sdk_spark.SendPaymentRequest
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.SendQuote
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.lightning.UnsupportedKind
import java.math.BigInteger

internal data class BreezSendQuote(
    override val invoice: String,
    override val amountSats: Long,
    override val feeSats: Long,
    override val expiresAtEpochMs: Long,
    val prepared: Prepared,
    override val dollars: DollarAmount? = null,
) : SendQuote {
    sealed interface Prepared {
        data class Invoice(val response: PrepareSendPaymentResponse) : Prepared

        data class Address(val response: PrepareLnurlPayResponse) : Prepared
    }
}

internal class BreezSender(private val session: BreezSession, private val network: Network) {
    suspend fun read(text: String): SendTarget = targetOf(text.trim(), parse(text.trim()))

    suspend fun quote(
        target: SendTarget,
        amountSats: Long,
        feeIncluded: Boolean,
        dollars: DollarAmount? = null,
    ): BreezSendQuote =
        try {
            when (target) {
                is SendTarget.Invoice -> quoteInvoice(target, amountSats, feeIncluded, dollars)
                is SendTarget.Address -> quoteAddress(target, amountSats, feeIncluded, dollars)
            }
        } catch (exception: SdkException) {
            throw exception.quoteRejection() ?: exception
        }

    suspend fun send(
        quote: BreezSendQuote,
        id: String,
    ): SendState =
        try {
            BreezEventMapper.toSendState(pay(quote, id))
        } catch (exception: SdkException) {
            throw exception.sendRejection()?.let(WalletError::SendRejected) ?: exception
        }

    suspend fun find(
        id: String?,
        invoice: String,
    ): SendState? {
        val payment = id?.let { paymentOrNull(it) }
        if (payment != null) {
            val state = BreezEventMapper.toSendState(payment)
            if (state.status != SendStatus.PENDING) return state
        }
        val status = session.sendStatus(invoice)?.let(BreezEventMapper::toSendStatus)
        return when {
            status != null -> SendState(status, payment?.fees?.longValueExact())
            payment != null -> BreezEventMapper.toSendState(payment)
            else -> null
        }
    }

    private suspend fun paymentOrNull(id: String): Payment? =
        try {
            session.payment(id)
        } catch (exception: SdkException) {
            if (exception.isPaymentNotFound()) null else throw exception
        }

    private suspend fun parse(text: String): InputType =
        try {
            session.parse(text)
        } catch (exception: SdkException) {
            throw when {
                exception is SdkException.NetworkException -> exception
                exception is SdkException.LnurlException || looksLikeAddress(text) -> WalletError.RecipientUnavailable
                else -> WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)
            }
        }

    private fun looksLikeAddress(text: String): Boolean =
        !text.contains(' ') && (text.contains('@') || text.contains("lnurl", ignoreCase = true))

    private fun targetOf(
        text: String,
        input: InputType,
    ): SendTarget =
        when (input) {
            is InputType.Bolt11Invoice -> invoiceOf(input.v1)
            is InputType.LightningAddress -> addressOf(text, input.v1.address, input.v1.payRequest)
            is InputType.LnurlPay -> addressOf(text, input.v1.address, input.v1)
            is InputType.Bip21 -> bestOf(text, input.v1.paymentMethods)
            is InputType.BitcoinAddress, is InputType.SilentPaymentAddress -> unsupported(UnsupportedKind.ON_CHAIN)
            is InputType.SparkAddress, is InputType.SparkInvoice -> unsupported(UnsupportedKind.SPARK)
            is InputType.Bolt12Invoice, is InputType.Bolt12InvoiceRequest, is InputType.Bolt12Offer ->
                unsupported(UnsupportedKind.BOLT12)
            else -> unsupported(UnsupportedKind.UNKNOWN)
        }

    private fun bestOf(
        text: String,
        methods: List<InputType>,
    ): SendTarget {
        val best =
            methods.firstOrNull { it is InputType.Bolt11Invoice }
                ?: methods.firstOrNull { it is InputType.LightningAddress || it is InputType.LnurlPay }
                ?: methods.firstOrNull { it !is InputType.Bip21 }
                ?: unsupported(UnsupportedKind.ON_CHAIN)
        return targetOf(text, best)
    }

    private fun unsupported(kind: UnsupportedKind): Nothing = throw WalletError.UnsupportedRequest(kind)

    private fun invoiceOf(details: Bolt11InvoiceDetails): SendTarget.Invoice {
        if (details.network != expectedNetwork()) throw WalletError.WrongNetwork
        return SendTarget.Invoice(
            bolt11 = details.invoice.bolt11,
            amountSats = details.amountMsat?.let(::ceilToSats)?.takeIf { it > 0 },
            description = details.description?.ifBlank { null },
            expiresAtEpochMs = details.expiresAtEpochMs(),
        )
    }

    private fun addressOf(
        text: String,
        address: String?,
        details: LnurlPayRequestDetails,
    ): SendTarget.Address =
        SendTarget.Address(
            input = text,
            name = address ?: details.domain,
            domain = details.domain,
            minSats = ceilToSats(details.minSendable).coerceAtLeast(1),
            maxSats = (details.maxSendable / MSATS_PER_SAT).toLong(),
        )

    private fun expectedNetwork(): BitcoinNetwork =
        if (network == Network.MAINNET) BitcoinNetwork.BITCOIN else BitcoinNetwork.REGTEST

    private suspend fun quoteInvoice(
        target: SendTarget.Invoice,
        amountSats: Long,
        feeIncluded: Boolean,
        dollars: DollarAmount?,
    ): BreezSendQuote {
        require(!feeIncluded || target.amountSats == null) { "A fixed amount cannot include the fee" }
        require(dollars == null || feeIncluded) { "Only the whole balance is taken in dollars" }
        val response =
            session.prepareSend(
                PrepareSendPaymentRequest(
                    paymentRequest = PaymentRequest.Input(target.bolt11),
                    amount = if (target.amountSats == null) BigInteger.valueOf(dollars?.micros ?: amountSats) else null,
                    tokenIdentifier = dollars?.let { BreezDollar.TOKEN },
                    conversionOptions = dollars?.let { ConversionOptions(BreezDollar.toBitcoin, null, null) },
                    feePolicy = policy(feeIncluded),
                ),
            )
        val method =
            response.paymentMethod as? SendPaymentMethod.Bolt11Invoice
                ?: throw WalletError.UnsupportedRequest(UnsupportedKind.UNKNOWN)
        val fee = method.lightningFeeSats.toLong()
        val prepared = response.amount.longValueExact()
        return BreezSendQuote(
            invoice = target.bolt11,
            amountSats = if (feeIncluded) prepared - fee else prepared,
            feeSats = fee,
            expiresAtEpochMs = target.expiresAtEpochMs,
            prepared = BreezSendQuote.Prepared.Invoice(response),
            dollars = response.conversionEstimate.dollars(),
        )
    }

    private suspend fun quoteAddress(
        target: SendTarget.Address,
        amountSats: Long,
        feeIncluded: Boolean,
        dollars: DollarAmount?,
    ): BreezSendQuote {
        val details = payRequestOf(parse(target.input)) ?: throw WalletError.RecipientUnavailable
        if (details.domain != target.domain) throw WalletError.RecipientUnavailable
        val response =
            session.prepareLnurlPay(
                PrepareLnurlPayRequest(
                    amount = BigInteger.valueOf(dollars?.micros ?: amountSats),
                    payRequest = details,
                    tokenIdentifier = dollars?.let { BreezDollar.TOKEN },
                    conversionOptions = dollars?.let { ConversionOptions(BreezDollar.toBitcoin, null, null) },
                    feePolicy = policy(feeIncluded),
                ),
            )
        val invoice = response.invoiceDetails
        val fee = response.feeSats.toLong()
        val invoiceSats = invoice.amountMsat?.let(::ceilToSats) ?: throw WalletError.RecipientUnavailable
        val receiver =
            when {
                dollars != null -> invoiceSats
                feeIncluded -> amountSats - fee
                else -> amountSats
            }
        if (invoice.network != expectedNetwork()) throw WalletError.WrongNetwork
        if (invoiceSats != receiver) throw WalletError.RecipientUnavailable
        return BreezSendQuote(
            invoice = invoice.invoice.bolt11,
            amountSats = receiver,
            feeSats = fee,
            expiresAtEpochMs = invoice.expiresAtEpochMs(),
            prepared = BreezSendQuote.Prepared.Address(response),
            dollars = response.conversionEstimate.dollars(),
        )
    }

    private fun payRequestOf(input: InputType): LnurlPayRequestDetails? =
        when (input) {
            is InputType.LightningAddress -> input.v1.payRequest
            is InputType.LnurlPay -> input.v1
            is InputType.Bip21 -> input.v1.paymentMethods.firstNotNullOfOrNull(::payRequestOf)
            else -> null
        }

    private suspend fun pay(
        quote: BreezSendQuote,
        id: String,
    ): Payment =
        when (val prepared = quote.prepared) {
            is BreezSendQuote.Prepared.Invoice ->
                session.send(
                    SendPaymentRequest(
                        prepareResponse = prepared.response,
                        options =
                            SendPaymentOptions.Bolt11Invoice(
                                preferSpark = false,
                                completionTimeoutSecs = COMPLETION_TIMEOUT_SECONDS,
                            ),
                        idempotencyKey = id.takeIf { quote.dollars == null },
                    ),
                )
            is BreezSendQuote.Prepared.Address ->
                session.lnurlPay(LnurlPayRequest(prepared.response, id.takeIf { quote.dollars == null }))
        }

    private fun ConversionEstimate?.dollars(): DollarAmount? = this?.let { DollarAmount(it.amountIn.longValueExact()) }

    private fun policy(feeIncluded: Boolean): FeePolicy =
        if (feeIncluded) FeePolicy.FEES_INCLUDED else FeePolicy.FEES_EXCLUDED

    private fun ceilToSats(msats: ULong): Long = ((msats + MSATS_PER_SAT - 1UL) / MSATS_PER_SAT).toLong()

    private fun Bolt11InvoiceDetails.expiresAtEpochMs(): Long = (timestamp + expiry).toLong() * 1_000L

    private companion object {
        const val COMPLETION_TIMEOUT_SECONDS = 30u
        const val MSATS_PER_SAT = 1_000UL
    }
}
