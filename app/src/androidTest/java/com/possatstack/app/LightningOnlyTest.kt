package com.possatstack.app

import android.content.pm.PackageManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.ui.wallet.WalletScreen
import com.possatstack.app.ui.wallet.WalletViewModel
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payout.fakeAutoPayouts
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.send.fakeSendCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LightningOnlyTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theAppAsksForNothingThatOnlyOnChainNeeded() {
        val info =
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES,
            )
        val permissions = info.requestedPermissions.orEmpty().toList()
        val removed = listOf("NFC", "POST_NOTIFICATIONS", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC")
        assertEquals(emptyList<String>(), removed.filter { "android.permission.$it" in permissions })
        assertTrue(info.services.orEmpty().none { it.name.startsWith("com.possatstack") })
    }

    @Test
    fun theWalletScreenOnlyManagesTheWallet() {
        val engine = FakeOnChainWalletEngine().apply { hasWalletValue = true }
        val sends = fakeSendCoordinator()
        val payouts = fakePayoutCoordinator()
        val viewModel =
            WalletViewModel(
                engine,
                FakeLightningEngine(),
                FakeStoreSettings(),
                FakeChargeRecordStore(),
                sends,
                payouts,
                fakeAutoPayouts(payouts = payouts, sends = sends),
            )
        val opened = mutableListOf<AppDestination>()
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                WalletScreen(onNavigate = { opened += it }, viewModel = viewModel)
            }
        }

        compose.onNodeWithText(string(R.string.wallet_create)).assertExists()
        compose.onNodeWithText(string(R.string.wallet_seed_phrase)).performScrollTo().performClick()
        compose.onNodeWithText(string(R.string.wallet_import)).performScrollTo().performClick()
        assertEquals(listOf<AppDestination>(AppDestination.SeedPhraseWarning), opened)
        compose.onNodeWithText(string(R.string.confirm)).performClick()
        assertEquals(AppDestination.WalletImport, opened.last())

        compose.onNodeWithText(string(R.string.wallet_delete)).performScrollTo().performClick()
        assertEquals(0, engine.deleteWalletCount)
        compose.onNodeWithText(string(R.string.confirm)).performClick()
        compose.waitUntil(6_000L) { engine.deleteWalletCount == 1 }
    }

    private fun string(id: Int) = context.getString(id)
}
