package com.possatstack.app.store

import com.possatstack.app.wallet.rate.CurrencyCode
import kotlinx.coroutines.flow.StateFlow

data class StoreProfile(val name: String, val currency: CurrencyCode)

interface StoreSettings {
    val profile: StateFlow<StoreProfile?>
    val isBackupConfirmed: StateFlow<Boolean>

    fun saveProfile(profile: StoreProfile)

    fun setBackupConfirmed(confirmed: Boolean)
}
