package com.possatstack.app.wallet.dollar

import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import kotlinx.coroutines.flow.MutableStateFlow

class FakeStablecoinConnector(
    initialState: DollarState = DollarState.Available(isOn = false),
    var dollars: DollarAmount = DollarAmount.ZERO,
) : StablecoinConnector {
    override val state = MutableStateFlow(initialState)
    var minimum = ConversionMinimums(sats = 1_798L, dollars = DollarAmount(816_000L))
    var sats = 0L
    var failure: Exception? = null
    val calls = mutableListOf<String>()

    fun goOffline() {
        failure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
    }

    override suspend fun balance(): DollarAmount {
        failure?.let { throw it }
        return dollars
    }

    override suspend fun minimums(): ConversionMinimums {
        failure?.let { throw it }
        return minimum
    }

    override suspend fun quoteActivation(): ActivationQuote {
        failure?.let { throw it }
        val receives = DollarAmount.ofCents(sats / SATS_PER_CENT).takeIf { sats >= minimum.sats }
        return ActivationQuote(sats, minimum.sats, receives)
    }

    override suspend fun activate() {
        failure?.let { throw it }
        calls += "activate"
        state.value = DollarState.Available(isOn = true)
    }

    override suspend fun quoteDeactivation(): DeactivationQuote {
        failure?.let { throw it }
        val receives = (dollars.cents * SATS_PER_CENT).takeIf { dollars >= minimum.dollars }
        return DeactivationQuote(dollars, minimum.dollars, receives)
    }

    override suspend fun deactivate() {
        failure?.let { throw it }
        calls += "deactivate"
        state.value = DollarState.Available(isOn = false)
    }

    private companion object {
        const val SATS_PER_CENT = 22L
    }
}
