package com.possatstack.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.possatstack.app.service.WalletSyncService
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
        createNotificationChannels()
        sendCoordinator.start()
        payoutCoordinator.start()
        autoPayouts.start()
        applicationScope.launch { lightningEngine.start() }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)

        val syncChannel =
            NotificationChannel(
                WalletSyncService.CHANNEL_ID,
                getString(R.string.sync_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.sync_channel_description)
                setShowBadge(false)
            }

        manager.createNotificationChannel(syncChannel)
    }
}
