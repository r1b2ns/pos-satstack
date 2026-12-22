package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.BitcoinNetwork
import breez_sdk_spark.Bolt11Invoice
import breez_sdk_spark.Bolt11InvoiceDetails
import breez_sdk_spark.LnurlPayRequestDetails
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentDetails
import breez_sdk_spark.PaymentMethod
import breez_sdk_spark.PaymentRequestSource
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.SparkHtlcDetails
import breez_sdk_spark.SparkHtlcStatus
import java.math.BigInteger

internal fun breezPayment(
    id: String = "payment-1",
    type: PaymentType = PaymentType.RECEIVE,
    amount: Long = 893L,
    timestampSeconds: Long = 1_700_000_000L,
    details: PaymentDetails? = lightningDetails(),
    status: PaymentStatus = PaymentStatus.COMPLETED,
    fees: Long = 0L,
): Payment =
    Payment(
        id = id,
        paymentType = type,
        status = status,
        amount = BigInteger.valueOf(amount),
        fees = BigInteger.valueOf(fees),
        timestamp = timestampSeconds.toULong(),
        method = PaymentMethod.LIGHTNING,
        details = details,
        conversionDetails = null,
    )

internal fun lightningDetails(
    invoice: String = "lnbcrt1",
    description: String? = "coffee",
): PaymentDetails =
    PaymentDetails.Lightning(
        description = description,
        invoice = invoice,
        destinationPubkey = "02",
        htlcDetails = SparkHtlcDetails("hash", null, 0UL, SparkHtlcStatus.PREIMAGE_SHARED),
        lnurlPayInfo = null,
        lnurlWithdrawInfo = null,
        lnurlReceiveMetadata = null,
        conversionInfo = null,
    )

internal fun invoiceDetails(
    bolt11: String = "lnbcrt50",
    amountMsat: ULong? = 50_000UL,
    network: BitcoinNetwork = BitcoinNetwork.REGTEST,
    description: String? = "lunch",
): Bolt11InvoiceDetails =
    Bolt11InvoiceDetails(
        amountMsat = amountMsat,
        description = description,
        descriptionHash = null,
        expiry = 600UL,
        invoice = Bolt11Invoice(bolt11, PaymentRequestSource(null, null)),
        minFinalCltvExpiryDelta = 18UL,
        network = network,
        payeePubkey = "02",
        paymentHash = "hash",
        paymentSecret = "secret",
        routingHints = emptyList(),
        timestamp = 1_000UL,
    )

internal fun payRequest(
    domain: String = "example.com",
    address: String? = "ana@example.com",
): LnurlPayRequestDetails =
    LnurlPayRequestDetails(
        callback = "https://example.com/pay",
        minSendable = 1_500UL,
        maxSendable = 1_000_999UL,
        metadataStr = "[]",
        commentAllowed = 0u,
        domain = domain,
        url = "https://example.com/.well-known/lnurlp/ana",
        address = address,
        allowsNostr = null,
        nostrPubkey = null,
    )
