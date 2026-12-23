package com.possatstack.app.wallet.history

import com.possatstack.app.wallet.dollar.DollarAmount
import kotlinx.coroutines.flow.MutableSharedFlow

class FakeWalletHistory : WalletHistory {
    override val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val movements = mutableListOf<WalletMovement>()
    var failure: Exception? = null

    override suspend fun movements(sinceEpochMs: Long): List<WalletMovement> {
        failure?.let { throw it }
        return movements.filter { it.atEpochMs >= sinceEpochMs }.sortedByDescending { it.atEpochMs }
    }
}

fun sats(value: Long): MovementAmount = MovementAmount.Bitcoin(value)

fun micros(value: Long): MovementAmount = MovementAmount.Dollar(DollarAmount(value))

fun movement(
    id: String,
    kind: MovementKind = MovementKind.LIGHTNING_RECEIVED,
    amount: MovementAmount = sats(1_000L),
    at: Long = 0L,
    status: MovementStatus = MovementStatus.COMPLETED,
    fee: MovementAmount? = null,
    conversion: MovementConversion? = null,
    reference: String? = null,
) = WalletMovement(
    id = id,
    kind = kind,
    isIncoming =
        kind !in
            setOf(
                MovementKind.LIGHTNING_SENT,
                MovementKind.SPARK_SENT,
                MovementKind.ONCHAIN_SENT,
                MovementKind.PAYOUT,
            ),
    status = status,
    amount = amount,
    atEpochMs = at,
    fee = fee,
    conversion = conversion,
    invoice = "lnbc-$id".takeIf { kind == MovementKind.LIGHTNING_RECEIVED || kind == MovementKind.LIGHTNING_SENT },
    reference = reference,
)
