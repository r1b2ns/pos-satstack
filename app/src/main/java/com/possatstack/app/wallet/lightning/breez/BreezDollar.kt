package com.possatstack.app.wallet.lightning.breez

import breez_sdk_spark.ConversionType

internal object BreezDollar {
    const val LABEL = "USDB"
    const val TOKEN = "btkn1xgrvjwey5ngcagvap2dzzvsy4uk8ua9x69k82dwvt5e7ef9drm9qztux87"

    val toBitcoin: ConversionType = ConversionType.ToBitcoin(TOKEN)
}
