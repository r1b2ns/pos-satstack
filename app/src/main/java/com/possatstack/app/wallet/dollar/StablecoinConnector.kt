package com.possatstack.app.wallet.dollar

import com.possatstack.app.wallet.WalletError
import kotlinx.coroutines.flow.StateFlow

sealed interface DollarState {
    data object Unavailable : DollarState

    data class Available(val isOn: Boolean, val isFailing: Boolean = false) : DollarState
}

val DollarState.isOn: Boolean
    get() = this is DollarState.Available && isOn

data class ConversionMinimums(val sats: Long, val dollars: DollarAmount)

data class ActivationQuote(val balanceSats: Long, val minimumSats: Long, val receives: DollarAmount?) {
    val convertsNow: Boolean
        get() = balanceSats >= minimumSats
}

data class DeactivationQuote(val balance: DollarAmount, val minimum: DollarAmount, val receivesSats: Long?) {
    val convertsNow: Boolean
        get() = balance >= minimum

    val leavesDollarsBehind: Boolean
        get() = balance > DollarAmount.ZERO && !convertsNow
}

interface StablecoinConnector {
    val state: StateFlow<DollarState>

    suspend fun balance(): DollarAmount

    suspend fun minimums(): ConversionMinimums

    suspend fun quoteActivation(): ActivationQuote

    suspend fun activate()

    suspend fun quoteDeactivation(): DeactivationQuote

    suspend fun deactivate()
}

suspend fun StablecoinConnector.balanceOrNull(): DollarAmount? =
    if (state.value is DollarState.Unavailable) {
        null
    } else {
        try {
            balance()
        } catch (_: WalletError) {
            null
        }
    }

suspend fun StablecoinConnector.spendable(): DollarAmount =
    if (state.value.isOn) balanceOrNull() ?: DollarAmount.ZERO else DollarAmount.ZERO
