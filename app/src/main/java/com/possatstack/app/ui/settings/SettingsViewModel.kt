package com.possatstack.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.store.StoreProfile
import com.possatstack.app.store.StoreSettings
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.StablecoinConnector
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.rate.CurrencyCode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        private val settings: StoreSettings,
        private val engine: LightningEngine,
        connector: StablecoinConnector,
    ) : ViewModel() {
        val profile: StateFlow<StoreProfile?> = settings.profile
        val isBackupConfirmed: StateFlow<Boolean> = settings.isBackupConfirmed
        val engineState: StateFlow<LightningEngineState> = engine.state
        val dollarState: StateFlow<DollarState> = connector.state
        val lastSyncedAtEpochMs: StateFlow<Long?> = engine.lastSyncedAtEpochMs

        fun saveStore(name: String): Boolean {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return false
            settings.saveProfile(StoreProfile(trimmed.take(MAX_NAME_LENGTH), CurrencyCode.DEFAULT))
            return true
        }

        fun confirmBackup() = settings.setBackupConfirmed(true)

        fun restartEngine() {
            viewModelScope.launch {
                engine.stop()
                engine.start()
            }
        }

        companion object {
            const val MAX_NAME_LENGTH = 40
        }
    }
