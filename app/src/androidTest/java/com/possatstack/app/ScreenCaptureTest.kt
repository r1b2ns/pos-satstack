package com.possatstack.app

import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.ui.wallet.WalletViewModel
import com.possatstack.app.ui.wallet.import.WalletImportScreen
import com.possatstack.app.ui.wallet.seedphrase.WalletSeedPhraseScreen
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payout.fakeAutoPayouts
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.send.fakeSendCoordinator
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ScreenCaptureTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val sends = fakeSendCoordinator()
    private val payouts = fakePayoutCoordinator()
    private val viewModel by lazy {
        WalletViewModel(
            FakeOnChainWalletEngine(),
            FakeLightningEngine(),
            FakeStoreSettings(),
            FakeChargeRecordStore(),
            sends,
            payouts,
            fakeAutoPayouts(payouts = payouts, sends = sends),
        )
    }

    @Test
    fun restoringBlocksCaptureOnlyWhileOpen() = assertBlocksCapture { WalletImportScreen(viewModel = viewModel) }

    @Test
    fun recoveryPhraseBlocksCaptureOnlyWhileOpen() =
        assertBlocksCapture { WalletSeedPhraseScreen(viewModel = viewModel) }

    private fun assertBlocksCapture(screen: @Composable () -> Unit) {
        var isOpen by mutableStateOf(false)
        compose.setContent { PosTheme { if (isOpen) screen() } }
        assertEquals(false, isBlocked())

        compose.runOnIdle { isOpen = true }
        assertEquals(true, isBlocked())

        compose.runOnIdle { isOpen = false }
        assertEquals(false, isBlocked())
    }

    private fun isBlocked(): Boolean =
        compose.runOnIdle {
            compose.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        }
}
