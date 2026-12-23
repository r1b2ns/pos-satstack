package com.possatstack.app

import android.app.Application
import com.possatstack.app.util.NativeRuntime
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.payout.AutoPayouts
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.send.SendCoordinator
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class PosApplication : Application() {
    @Inject lateinit var lightningEngine: LightningEngine

    @Inject lateinit var sendCoordinator: SendCoordinator

    @Inject lateinit var payoutCoordinator: PayoutCoordinator

    @Inject lateinit var autoPayouts: AutoPayouts

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        NativeRuntime.initializeJna()
        super.onCreate()
        sendCoordinator.start()
        payoutCoordinator.start()
        autoPayouts.start()
        applicationScope.launch { lightningEngine.start() }
    }
}
