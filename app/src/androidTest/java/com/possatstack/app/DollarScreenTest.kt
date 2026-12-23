package com.possatstack.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.ui.dollar.DollarScreen
import com.possatstack.app.ui.dollar.DollarViewModel
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.send.fakeSendCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal

class DollarScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val connector = FakeStablecoinConnector()
    private val engine = FakeLightningEngine()
    private val settings = FakeStoreSettings(isBackupConfirmed = true)
    private var isSecured = true
    private var backups = 0

    private fun string(id: Int) = context.resources.getString(id)

    private fun waitFor(text: String) =
        compose.waitUntil(6_000L) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(id: Int) {
        waitFor(string(id))
        compose.onNodeWithText(string(id)).performClick()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val bitmap = compose.onNodeWithTag("root").captureToImage().asAndroidBitmap()
        FileOutputStream(File(folder, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show() {
        val viewModel =
            DollarViewModel(
                connector,
                engine,
                FakeExchangeRateProvider().apply { dollarPrice = BigDecimal("45500") },
                fakeSendCoordinator(engine),
                fakePayoutCoordinator(),
                settings,
            )
        val unlock =
            object : DeviceUnlock {
                override val isSecured = this@DollarScreenTest.isSecured

                override fun request() = viewModel.confirm()
            }
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                Box(Modifier.requiredSize(360.dp, 536.dp).background(Color.White).testTag("root")) {
                    DollarScreen(
                        onBackup = { backups++ },
                        onWithdraw = {},
                        viewModel = viewModel,
                        unlock = unlock,
                    )
                }
            }
        }
    }

    @Test
    fun turnsOnAndOffWithConfirmation() {
        connector.sats = 5_000L
        show()
        waitFor(string(R.string.dollar_converts_now))
        shot("dollar-off")
        connector.dollars = DollarAmount.ofCents(227L)
        tap(R.string.dollar_turn_on)
        waitFor(string(R.string.dollar_small_sales))
        shot("dollar-on")
        tap(R.string.dollar_turn_off)
        waitFor(string(R.string.dollar_turn_off_title))
        shot("dollar-turning-off")
        tap(R.string.dollar_turn_off_confirm)
        waitFor(string(R.string.dollar_turn_on))
        shot("dollar-off-again")
        assertEquals(listOf("activate", "deactivate"), connector.calls)
    }

    @Test
    fun withoutBackupItOnlyOffersTheBackup() {
        settings.setBackupConfirmed(false)
        show()
        shot("dollar-backup")
        tap(R.string.dollar_backup_action)
        assertEquals(1, backups)
        compose.onNodeWithText(string(R.string.dollar_turn_on)).assertDoesNotExist()
    }

    @Test
    fun withoutScreenLockItCannotBeTurnedOn() {
        isSecured = false
        show()
        waitFor(string(R.string.send_open_lock_settings))
        shot("dollar-no-lock")
        compose.onNodeWithText(string(R.string.dollar_turn_on)).assertDoesNotExist()
        assertTrue(connector.calls.isEmpty())
    }

    @Test
    fun aFailingExchangeIsExplained() {
        connector.state.value = DollarState.Available(isOn = true, isFailing = true)
        show()
        waitFor(string(R.string.dollar_failing))
        shot("dollar-failing")
    }
}
