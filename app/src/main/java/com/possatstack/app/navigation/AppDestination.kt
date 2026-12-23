package com.possatstack.app.navigation

import kotlinx.serialization.Serializable

sealed interface AppDestination {
    // ── Root ─────────────────────────────────────────────────────────────────

    @Serializable
    data object Welcome : AppDestination

    @Serializable
    data object OnboardingSetup : AppDestination

    @Serializable
    data object StoreSetup : AppDestination

    @Serializable
    data object Charge : AppDestination

    /** Details screen for an active charge: QR + payment-status tracking. */
    @Serializable
    data class ChargeDetails(val chargeId: String) : AppDestination

    @Serializable
    data class ChargePaid(val chargeId: String) : AppDestination

    @Serializable
    data object Sales : AppDestination

    @Serializable
    data class SaleDetail(val saleId: String) : AppDestination

    @Serializable
    data object Statement : AppDestination

    @Serializable
    data class StatementDetail(val entryId: String) : AppDestination

    @Serializable
    data object Settings : AppDestination

    @Serializable
    data object StoreEdit : AppDestination

    @Serializable
    data object LightningEngine : AppDestination

    @Serializable
    data object Dollar : AppDestination

    @Serializable
    data object Payout : AppDestination

    @Serializable
    data class PayoutDetail(val payoutId: String) : AppDestination

    @Serializable
    data object PayoutHistory : AppDestination

    @Serializable
    data object AutoPayout : AppDestination

    @Serializable
    data class Send(val retryOf: String? = null, val refundOf: String? = null) : AppDestination

    @Serializable
    data class SendDetail(val sendId: String) : AppDestination

    @Serializable
    data object SendHistory : AppDestination

    // ── Wallet ───────────────────────────────────────────────────────────────

    @Serializable
    data object Wallet : AppDestination

    @Serializable
    data object WalletImport : AppDestination

    @Serializable
    data object WalletReceive : AppDestination

    @Serializable
    data object WalletSend : AppDestination

    @Serializable
    data object SeedPhraseWarning : AppDestination

    @Serializable
    data object WalletSeedPhrase : AppDestination

    @Serializable
    data object WalletTransactions : AppDestination

    /**
     * Generic QR-scanner module. The caller listens for a result on its own
     * back-stack entry under [SCAN_RESULT_KEY] (set via savedStateHandle by
     * the scan composable in NavGraph before popping).
     */
    @Serializable
    data object ScanQRCode : AppDestination

    companion object {
        const val SCAN_RESULT_KEY: String = "scan_qr_result"
    }
}
