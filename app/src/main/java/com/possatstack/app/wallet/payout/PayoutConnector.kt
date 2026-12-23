package com.possatstack.app.wallet.payout

import com.possatstack.app.wallet.dollar.DollarAmount
import kotlinx.coroutines.flow.Flow

enum class PayoutAsset { USDT, USDC }

enum class PayoutNetwork(val chain: String, val label: String) {
    POLYGON("polygon", "Polygon"),
    BASE("base", "Base"),
    ARBITRUM("arbitrum", "Arbitrum"),
    OPTIMISM("optimism", "Optimism"),
    BSC("bsc", "BNB Smart Chain"),
    AVALANCHE("avalanche", "Avalanche"),
    ETHEREUM("ethereum", "Ethereum"),
    SOLANA("solana", "Solana"),
    TRON("tron", "Tron"),
}

enum class PayoutSource { DOLLARS, BITCOIN }

interface PayoutRoute {
    val network: PayoutNetwork
    val asset: PayoutAsset
    val sources: Set<PayoutSource>
    val minimum: DollarAmount
}

interface PayoutQuote {
    val route: PayoutRoute
    val address: String
    val source: PayoutSource
    val amountIn: Long
    val receives: DollarAmount
    val cost: DollarAmount
    val expiresAtEpochMs: Long
    val reference: String

    val costPercent: Double
        get() = cost.micros * 100.0 / (cost.micros + receives.micros).coerceAtLeast(1)
}

enum class PayoutStatus {
    PENDING,
    DELIVERING,
    DELIVERED,
    REFUNDING,
    REFUNDED,
    UNCONFIRMED,
    FAILED,
    ;

    val isFinal: Boolean
        get() = this == DELIVERED || this == REFUNDED || this == FAILED
}

data class PayoutState(
    val status: PayoutStatus,
    val delivered: DollarAmount? = null,
    val transaction: String? = null,
)

interface PayoutConnector {
    val changes: Flow<Unit>

    suspend fun routes(address: String): List<PayoutRoute>

    suspend fun quote(
        address: String,
        route: PayoutRoute,
        source: PayoutSource,
        amountIn: Long,
    ): PayoutQuote

    suspend fun pay(
        quote: PayoutQuote,
        id: String,
    ): PayoutState

    suspend fun find(record: PayoutRecord): PayoutState?
}
