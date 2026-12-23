package com.possatstack.app.wallet.lightning

sealed interface LightningEngineState {
    data object Stopped : LightningEngineState

    data object Starting : LightningEngineState

    data object Ready : LightningEngineState

    data class Unavailable(val reason: LightningUnavailableReason) : LightningEngineState
}

enum class LightningUnavailableReason { NOT_STARTED, NO_WALLET, NO_NETWORK, INVALID_API_KEY, SDK_ERROR }
