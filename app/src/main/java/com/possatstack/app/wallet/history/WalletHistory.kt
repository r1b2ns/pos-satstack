package com.possatstack.app.wallet.history

import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.lightning.KeptIn
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.math.RoundingMode

sealed interface MovementAmount {
    data class Bitcoin(val sats: Long) : MovementAmount

    data class Dollar(val amount: DollarAmount) : MovementAmount

    data class Token(val text: String) : MovementAmount
}

enum class MovementKind {
    LIGHTNING_RECEIVED,
    LIGHTNING_SENT,
    SPARK_RECEIVED,
    SPARK_SENT,
    ONCHAIN_RECEIVED,
    ONCHAIN_SENT,
    CONVERSION,
    CONVERSION_RETURNED,
    PAYOUT,
    OTHER,
}

enum class MovementStatus { PENDING, COMPLETED, FAILED }

data class MovementConversion(val from: MovementAmount, val to: MovementAmount, val fees: List<MovementAmount>) {
    val dollarsPerBitcoin: BigDecimal?
        get() {
            val sides = listOf(from, to)
            val sats = sides.filterIsInstance<MovementAmount.Bitcoin>().singleOrNull()?.sats ?: return null
            val dollars = sides.filterIsInstance<MovementAmount.Dollar>().singleOrNull()?.amount ?: return null
            if (sats <= 0L || dollars <= DollarAmount.ZERO) return null
            return BigDecimal(dollars.micros).multiply(MICROS_AND_SATS)
                .divide(BigDecimal(sats), 2, RoundingMode.HALF_UP)
        }

    private companion object {
        val MICROS_AND_SATS = BigDecimal(100L)
    }
}

data class WalletMovement(
    val id: String,
    val kind: MovementKind,
    val isIncoming: Boolean,
    val status: MovementStatus,
    val amount: MovementAmount,
    val atEpochMs: Long,
    val fee: MovementAmount? = null,
    val conversion: MovementConversion? = null,
    val keptIn: KeptIn? = null,
    val invoice: String? = null,
    val description: String? = null,
    val reference: String? = null,
)

data class BalanceChange(val sats: Long = 0, val dollars: DollarAmount = DollarAmount.ZERO) {
    operator fun plus(other: BalanceChange) = BalanceChange(sats + other.sats, dollars + other.dollars)

    operator fun minus(other: BalanceChange) = BalanceChange(sats - other.sats, dollars - other.dollars)
}

val WalletMovement.balanceChange: BalanceChange
    get() {
        val converted = conversion?.let { it.to.asChange() - it.from.asChange() } ?: BalanceChange()
        val isOnlyConversion = kind == MovementKind.CONVERSION || kind == MovementKind.CONVERSION_RETURNED
        if (status == MovementStatus.FAILED || (isOnlyConversion && conversion != null)) return converted
        val moved = if (isIncoming) amount.asChange() else BalanceChange() - amount.asChange()
        return converted + moved - fee.asChange()
    }

private fun MovementAmount?.asChange(): BalanceChange =
    when (this) {
        is MovementAmount.Bitcoin -> BalanceChange(sats = sats)
        is MovementAmount.Dollar -> BalanceChange(dollars = amount)
        is MovementAmount.Token, null -> BalanceChange()
    }

interface WalletHistory {
    val changes: Flow<Unit>

    suspend fun movements(sinceEpochMs: Long): List<WalletMovement>
}
