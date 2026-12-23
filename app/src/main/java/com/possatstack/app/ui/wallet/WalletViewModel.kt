package com.possatstack.app.ui.wallet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.possatstack.app.store.StoreSettings
import com.possatstack.app.wallet.OnChainWalletEngine
import com.possatstack.app.wallet.WalletBackup
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.WalletNetwork
import com.possatstack.app.wallet.lightning.LightningEngine
import com.possatstack.app.wallet.payment.ChargeRecordStore
import com.possatstack.app.wallet.payout.AutoPayouts
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.send.SendCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class WalletViewModel
    @Inject
    constructor(
        private val engine: OnChainWalletEngine,
        private val lightningEngine: LightningEngine,
        private val storeSettings: StoreSettings,
        private val chargeRecords: ChargeRecordStore,
        private val sends: SendCoordinator,
        private val payouts: PayoutCoordinator,
        private val autoPayouts: AutoPayouts,
    ) : ViewModel() {
        data class State(
            val isLoading: Boolean = false,
            /**
             * Flips to `true` once [initWallet] has finished probing the
             * engine, regardless of whether a wallet was found. Consumers
             * (notably the navigation start-destination decision) wait for
             * this to flip before reading [hasWallet] so they don't briefly
             * route the user through onboarding while the engine loads.
             */
            val isInitialized: Boolean = false,
            val hasWallet: Boolean = false,
            val errorMessage: String? = null,
            /** Populated by [loadMnemonic]; cleared by [clearMnemonicFromState]. */
            val mnemonic: String? = null,
            val isBlockedBySend: Boolean = false,
        )

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state.asStateFlow()

        init {
            initWallet()
        }

        private fun initWallet() {
            viewModelScope.launch {
                val hasWallet = engine.hasWallet()
                _state.update { it.copy(isInitialized = true, hasWallet = hasWallet) }
            }
        }

        fun createWallet(onCreated: () -> Unit = {}) {
            viewModelScope.launch {
                if (isBlockedBySend()) return@launch
                _state.update { it.copy(isLoading = true) }
                runCatching { engine.createWallet(WalletNetwork.SIGNET) }
                    .onSuccess {
                        startOver(isBackupConfirmed = false)
                        _state.update { it.copy(isLoading = false, hasWallet = true) }
                        onCreated()
                    }
                    .onFailure { exception ->
                        _state.update { it.copy(isLoading = false, errorMessage = exception.message) }
                    }
            }
        }

        fun deleteWallet() {
            viewModelScope.launch {
                if (isBlockedBySend()) return@launch
                _state.update { it.copy(isLoading = true) }
                runCatching { lightningEngine.wipe() }
                runCatching { engine.deleteWallet() }
                forgetWalletData(isBackupConfirmed = false)
                _state.value = State(isInitialized = true, hasWallet = false)
            }
        }

        fun importWallet(
            mnemonic: String,
            onImported: () -> Unit = {},
        ) {
            viewModelScope.launch {
                if (isBlockedBySend()) return@launch
                _state.update { it.copy(isLoading = true) }
                val mnemonicChars = mnemonic.toCharArray()
                try {
                    engine.importWallet(WalletBackup.Bip39(mnemonicChars, WalletNetwork.SIGNET))
                    startOver(isBackupConfirmed = true)
                    _state.update { it.copy(isLoading = false, hasWallet = true) }
                    onImported()
                } catch (exception: WalletError) {
                    _state.update { it.copy(isLoading = false, errorMessage = exception.message) }
                } catch (exception: Exception) {
                    _state.update { it.copy(isLoading = false, errorMessage = exception.message) }
                } finally {
                    mnemonicChars.fill('\u0000')
                }
            }
        }

        private suspend fun startOver(isBackupConfirmed: Boolean) {
            forgetWalletData(isBackupConfirmed)
            runCatching {
                lightningEngine.wipe()
                lightningEngine.start()
            }
        }

        private suspend fun forgetWalletData(isBackupConfirmed: Boolean) {
            storeSettings.setBackupConfirmed(isBackupConfirmed)
            runCatching { chargeRecords.clear() }
            runCatching { sends.clear() }
            runCatching { payouts.clear() }
        }

        private suspend fun isBlockedBySend(): Boolean {
            val isBlocked =
                runCatching {
                    val isLeaving = hasMoneyLeaving()
                    if (!isLeaving) autoPayouts.turnOff()
                    isLeaving || hasMoneyLeaving()
                }.getOrDefault(true)
            if (isBlocked) _state.update { it.copy(isBlockedBySend = true) }
            return isBlocked
        }

        private suspend fun hasMoneyLeaving(): Boolean =
            engine.hasWallet() && (sends.hasPending() || payouts.hasPending())

        fun dismissSendBlock() {
            _state.update { it.copy(isBlockedBySend = false) }
        }

        /**
         * Read the mnemonic from [com.possatstack.app.wallet.signer.SignerSecretStore]
         * and publish it into [State.mnemonic]. Call [clearMnemonicFromState] when
         * the seed-phrase screen is dismissed so the plaintext doesn't linger in
         * memory.
         */
        fun loadMnemonic() {
            viewModelScope.launch {
                runCatching { engine.exportBackup() }
                    .onSuccess { backup ->
                        val bip39 = backup as? WalletBackup.Bip39 ?: return@launch
                        val mnemonicString = String(bip39.mnemonic)
                        bip39.mnemonic.fill('\u0000')
                        _state.update { it.copy(mnemonic = mnemonicString) }
                    }
                    .onFailure { exception ->
                        _state.update { it.copy(errorMessage = exception.message) }
                    }
            }
        }

        fun clearMnemonicFromState() {
            _state.update { it.copy(mnemonic = null) }
        }

        fun clearError() {
            _state.update { it.copy(errorMessage = null) }
        }
    }
