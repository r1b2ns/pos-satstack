package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.Network
import java.io.File

internal data class BreezSettings(
    val network: Network,
    val apiKey: String?,
    val storageRoot: File,
) {
    val storageDir: File
        get() = File(storageRoot, network.name.lowercase())

    override fun toString(): String = "BreezSettings(network=$network, storageRoot=$storageRoot)"

    companion object {
        fun of(
            network: String,
            apiKey: String,
            storageRoot: File,
        ): BreezSettings =
            BreezSettings(
                network = if (network == "mainnet") Network.MAINNET else Network.REGTEST,
                apiKey = apiKey.trim().ifEmpty { null },
                storageRoot = storageRoot,
            )
    }
}
