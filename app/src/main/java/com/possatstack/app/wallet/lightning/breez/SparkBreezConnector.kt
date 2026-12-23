package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.AssetFilter
import breez_sdk_spark.Bolt11InvoiceDescription
import breez_sdk_spark.BreezSdk
import breez_sdk_spark.Config
import breez_sdk_spark.ConnectRequest
import breez_sdk_spark.ConversionType
import breez_sdk_spark.CrossChainAddressDetails
import breez_sdk_spark.CrossChainConfig
import breez_sdk_spark.CrossChainRouteFilter
import breez_sdk_spark.CrossChainRoutePair
import breez_sdk_spark.EventListener
import breez_sdk_spark.FetchConversionLimitsRequest
import breez_sdk_spark.FetchLightningSendStatusRequest
import breez_sdk_spark.GetInfoRequest
import breez_sdk_spark.GetPaymentRequest
import breez_sdk_spark.InputType
import breez_sdk_spark.ListPaymentsRequest
import breez_sdk_spark.LnurlPayRequest
import breez_sdk_spark.Network
import breez_sdk_spark.Payment
import breez_sdk_spark.PaymentStatus
import breez_sdk_spark.PaymentType
import breez_sdk_spark.PrepareLnurlPayRequest
import breez_sdk_spark.PrepareLnurlPayResponse
import breez_sdk_spark.PrepareSendPaymentRequest
import breez_sdk_spark.PrepareSendPaymentResponse
import breez_sdk_spark.Rate
import breez_sdk_spark.ReceivePaymentMethod
import breez_sdk_spark.ReceivePaymentRequest
import breez_sdk_spark.SdkEvent
import breez_sdk_spark.Seed
import breez_sdk_spark.SendPaymentRequest
import breez_sdk_spark.StableBalanceActiveLabel
import breez_sdk_spark.StableBalanceConfig
import breez_sdk_spark.StableBalanceToken
import breez_sdk_spark.UpdateUserSettingsRequest
import breez_sdk_spark.defaultConfig
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.math.BigInteger
import javax.inject.Inject

internal class SparkBreezConnector(private val adjustConfig: (Config) -> Config) : BreezConnector {
    @Inject
    constructor() : this({ it })

    override suspend fun connect(
        settings: BreezSettings,
        mnemonic: CharArray,
        onEvent: suspend (SdkEvent) -> Unit,
    ): BreezSession {
        settings.storageDir.mkdirs()
        val config =
            defaultConfig(settings.network).copy(
                apiKey = settings.apiKey,
                preferSparkOverLightning = false,
                stableBalanceConfig = if (settings.network == Network.MAINNET) dollarConfig() else null,
                crossChainConfig =
                    if (settings.network == Network.MAINNET) CrossChainConfig(null, null) else null,
            )
        val sdk =
            breez_sdk_spark.connect(
                ConnectRequest(
                    config = adjustConfig(config),
                    seed = Seed.Mnemonic(String(mnemonic), null),
                    storageDir = settings.storageDir.absolutePath,
                ),
            )
        try {
            sdk.addEventListener(
                object : EventListener {
                    override suspend fun onEvent(event: SdkEvent) = onEvent(event)
                },
            )
        } catch (exception: Exception) {
            withContext(NonCancellable) { runCatching { sdk.disconnect() } }
            throw exception
        }
        return SparkBreezSession(sdk)
    }
}

private fun dollarConfig(): StableBalanceConfig =
    StableBalanceConfig(
        tokens = listOf(StableBalanceToken(BreezDollar.LABEL, BreezDollar.TOKEN)),
        defaultActiveLabel = null,
    )

private class SparkBreezSession(private val sdk: BreezSdk) : BreezSession {
    override suspend fun createInvoice(
        amountSats: Long,
        memo: String?,
        expirySeconds: Int,
    ): String =
        sdk.receivePayment(
            ReceivePaymentRequest(
                ReceivePaymentMethod.Bolt11Invoice(
                    description = Bolt11InvoiceDescription.Memo(memo.orEmpty()),
                    amountSats = amountSats.toULong(),
                    expirySecs = expirySeconds.toUInt(),
                    paymentHash = null,
                    receiverIdentityPublicKey = null,
                    preimage = null,
                ),
            ),
        ).paymentRequest

    override suspend fun balanceSats(): Long = sdk.getInfo(GetInfoRequest(ensureSynced = false)).balanceSats.toLong()

    override suspend fun receivedSince(epochSeconds: Long): List<Payment> =
        sdk.listPayments(
            ListPaymentsRequest(
                typeFilter = listOf(PaymentType.RECEIVE),
                statusFilter = listOf(PaymentStatus.COMPLETED),
                assetFilter = AssetFilter.Bitcoin,
                fromTimestamp = epochSeconds.toULong(),
                sortAscending = false,
            ),
        ).payments

    override suspend fun parse(text: String): InputType = sdk.parse(text)

    override suspend fun prepareSend(request: PrepareSendPaymentRequest): PrepareSendPaymentResponse =
        sdk.prepareSendPayment(request)

    override suspend fun prepareLnurlPay(request: PrepareLnurlPayRequest): PrepareLnurlPayResponse =
        sdk.prepareLnurlPay(request)

    override suspend fun send(request: SendPaymentRequest): Payment = sdk.sendPayment(request).payment

    override suspend fun lnurlPay(request: LnurlPayRequest): Payment = sdk.lnurlPay(request).payment

    override suspend fun payment(id: String): Payment = sdk.getPayment(GetPaymentRequest(id)).payment

    override suspend fun sendStatus(invoice: String): PaymentStatus? =
        sdk.fetchLightningSendStatus(FetchLightningSendStatusRequest(invoice)).status

    override suspend fun sent(limit: Int): List<Payment> =
        sdk.listPayments(
            ListPaymentsRequest(
                typeFilter = listOf(PaymentType.SEND),
                assetFilter = AssetFilter.Bitcoin,
                limit = limit.toUInt(),
                sortAscending = false,
            ),
        ).payments

    override suspend fun fiatRates(): List<Rate> = sdk.listFiatRates().rates

    override suspend fun tokenBalance(token: String): BigInteger =
        sdk.getInfo(GetInfoRequest(ensureSynced = false)).tokenBalances[token]?.balance ?: BigInteger.ZERO

    override suspend fun conversionMinimum(
        type: ConversionType,
        token: String?,
    ): BigInteger = sdk.fetchConversionLimits(FetchConversionLimitsRequest(type, token)).minFromAmount ?: BigInteger.ONE

    override suspend fun sparkAddress(): String =
        sdk.receivePayment(ReceivePaymentRequest(ReceivePaymentMethod.SparkAddress)).paymentRequest

    override suspend fun stableLabel(): String? = sdk.getUserSettings().stableBalanceActiveLabel

    override suspend fun setStableLabel(label: String?) =
        sdk.updateUserSettings(
            UpdateUserSettingsRequest(
                sparkPrivateModeEnabled = null,
                stableBalanceActiveLabel =
                    if (label == null) StableBalanceActiveLabel.Unset else StableBalanceActiveLabel.Set(label),
                sparkMasterIdentityPublicKey = null,
            ),
        )

    override suspend fun payoutRoutes(details: CrossChainAddressDetails): List<CrossChainRoutePair> =
        sdk.getCrossChainRoutes(CrossChainRouteFilter.Send(details, null))

    override suspend fun tokenSends(
        token: String,
        sinceEpochSeconds: Long,
    ): List<Payment> =
        sdk.listPayments(
            ListPaymentsRequest(
                typeFilter = listOf(PaymentType.SEND),
                assetFilter = AssetFilter.Token(token),
                fromTimestamp = sinceEpochSeconds.toULong(),
                sortAscending = true,
            ),
        ).payments

    override suspend fun payments(
        sinceEpochSeconds: Long,
        offset: Int,
        limit: Int,
    ): List<Payment> =
        sdk.listPayments(
            ListPaymentsRequest(
                fromTimestamp = sinceEpochSeconds.toULong(),
                offset = offset.toUInt(),
                limit = limit.toUInt(),
                sortAscending = true,
            ),
        ).payments

    override suspend fun disconnect() = sdk.disconnect()
}
