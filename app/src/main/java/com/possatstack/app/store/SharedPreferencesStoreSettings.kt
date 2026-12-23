package com.possatstack.app.store

import android.content.Context
import android.content.SharedPreferences
import com.possatstack.app.wallet.rate.CurrencyCode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SharedPreferencesStoreSettings
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : StoreSettings {
        private val preferences: SharedPreferences =
            context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

        private val _profile = MutableStateFlow(readProfile())
        override val profile: StateFlow<StoreProfile?> = _profile.asStateFlow()

        private val _isBackupConfirmed = MutableStateFlow(preferences.getBoolean(KEY_BACKUP, false))
        override val isBackupConfirmed: StateFlow<Boolean> = _isBackupConfirmed.asStateFlow()

        override fun saveProfile(profile: StoreProfile) {
            preferences.edit()
                .putString(KEY_NAME, profile.name)
                .putString(KEY_CURRENCY, profile.currency.value)
                .apply()
            _profile.value = profile
        }

        override fun setBackupConfirmed(confirmed: Boolean) {
            preferences.edit().putBoolean(KEY_BACKUP, confirmed).apply()
            _isBackupConfirmed.value = confirmed
        }

        private fun readProfile(): StoreProfile? {
            val name = preferences.getString(KEY_NAME, null) ?: return null
            val currency = preferences.getString(KEY_CURRENCY, null) ?: return null
            return StoreProfile(name, CurrencyCode(currency))
        }

        private companion object {
            const val FILE_NAME = "store_settings"
            const val KEY_NAME = "name"
            const val KEY_CURRENCY = "currency"
            const val KEY_BACKUP = "backup_words_confirmed"
        }
    }
