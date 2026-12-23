package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.SdkException
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.LightningUnavailableReason

private val NETWORK_MARKERS =
    listOf("network error", "error sending request", "dns error", "transport error", "timed out")

private val FEE_CHANGE_MARKERS = listOf("Fee exceeds maximum allowed fee", "Fee increased", "Fee overpayment")

private val NOT_FOUND_MARKERS = listOf("not found", "Query returned no rows")

private val AMOUNT_MARKERS = listOf("LNURL minimum", "LNURL maximum", "too small to cover fees")

internal fun Throwable.toLightningError(): WalletError =
    when (this) {
        is WalletError -> this
        is SdkException.InsufficientFunds -> WalletError.InsufficientFunds
        is SdkException -> WalletError.LightningUnavailable(unavailableReason())
        else -> WalletError.Unknown(this)
    }

internal fun Throwable.sendRejection(): WalletError? {
    if (this is SdkException.InsufficientFunds) return WalletError.InsufficientFunds
    if (this !is SdkException) return null
    val text = message.orEmpty()
    return when {
        text.contains("Invoice has expired", ignoreCase = true) -> WalletError.InvoiceExpired
        text.contains("Invoice network does not match", ignoreCase = true) -> WalletError.WrongNetwork
        FEE_CHANGE_MARKERS.any { text.contains(it, ignoreCase = true) } -> WalletError.FeeChanged
        else -> null
    }
}

internal fun Throwable.quoteRejection(): WalletError? {
    sendRejection()?.let { return it }
    if (this is SdkException.LnurlException) return WalletError.RecipientUnavailable
    if (this !is SdkException.InvalidInput) return null
    return if (AMOUNT_MARKERS.any { message.orEmpty().contains(it, ignoreCase = true) }) {
        WalletError.AmountOutOfRange
    } else {
        null
    }
}

internal fun Throwable.payoutRejection(): WalletError? {
    val text = message.orEmpty()
    return when {
        this is SdkException.InsufficientFunds -> WalletError.InsufficientFunds
        this is SdkException.CrossChainAmountOutOfRange -> WalletError.AmountOutOfRange
        this is SdkException.CrossChainRouteUnavailable -> WalletError.RouteUnavailable
        this !is SdkException -> null
        text.contains("quote has expired", ignoreCase = true) -> WalletError.QuoteExpired
        text.contains("token contract or burn address", ignoreCase = true) -> WalletError.UnsafeAddress
        else -> null
    }
}

internal fun Throwable.isPaymentNotFound(): Boolean =
    (this is SdkException.InvalidInput || this is SdkException.StorageException) &&
        NOT_FOUND_MARKERS.any { message.orEmpty().contains(it, ignoreCase = true) }

internal fun Throwable.unavailableReason(): LightningUnavailableReason =
    when {
        this is WalletError.NoWallet -> LightningUnavailableReason.NO_WALLET
        this is WalletError.LightningUnavailable -> reason
        this is SdkException && message.orEmpty().contains("api key", ignoreCase = true) ->
            LightningUnavailableReason.INVALID_API_KEY
        this is SdkException.NetworkException || this is SdkException.ChainServiceException ->
            LightningUnavailableReason.NO_NETWORK
        this is SdkException && NETWORK_MARKERS.any { message.orEmpty().contains(it, ignoreCase = true) } ->
            LightningUnavailableReason.NO_NETWORK
        else -> LightningUnavailableReason.SDK_ERROR
    }

internal fun Throwable.describeWithout(secret: String?): String {
    val text = "${javaClass.simpleName}: ${message.orEmpty()}"
    return if (secret.isNullOrEmpty()) text else text.replace(secret, "***")
}
