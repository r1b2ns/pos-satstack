package com.possatstack.app.store

import kotlinx.coroutines.flow.MutableStateFlow

class FakeStoreSettings(
    profile: StoreProfile? = null,
    isBackupConfirmed: Boolean = false,
) : StoreSettings {
    override val profile = MutableStateFlow(profile)
    override val isBackupConfirmed = MutableStateFlow(isBackupConfirmed)

    override fun saveProfile(profile: StoreProfile) {
        this.profile.value = profile
    }

    override fun setBackupConfirmed(confirmed: Boolean) {
        isBackupConfirmed.value = confirmed
    }
}
