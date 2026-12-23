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
import com.possatstack.app.ui.payout.AutoPayoutScreen
import com.possatstack.app.ui.payout.AutoPayoutViewModel
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.wallet.payout.AutoPayoutRule
import com.possatstack.app.wallet.payout.FakeAutoPayoutRuleStore
import com.possatstack.app.wallet.payout.FakePayoutRecordStore
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.payout.fakeAutoPayouts
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.payout.payoutRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class AutoPayoutScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val records = FakePayoutRecordStore()
    private val rules = FakeAutoPayoutRuleStore()
    private var isUnlocked = 0

    private fun string(id: Int) = context.resources.getString(id)

    private fun waitFor(text: String) =
        compose.waitUntil(6_000L) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun shot(name: String) {
        compose.waitForIdle()
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val bitmap = compose.onNodeWithTag("root").captureToImage().asAndroidBitmap()
        FileOutputStream(File(folder, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show() {
        val payouts = fakePayoutCoordinator(store = records)
        val viewModel = AutoPayoutViewModel(fakeAutoPayouts(payouts = payouts, store = rules), payouts)
        val unlock =
            object : DeviceUnlock {
                override val isSecured = true

                override fun request() {
                    isUnlocked++
                    viewModel.turnOn()
                }
            }
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                Box(Modifier.requiredSize(360.dp, 536.dp).background(Color.White).testTag("root")) {
                    AutoPayoutScreen(onWithdraw = {}, viewModel = viewModel, unlock = unlock)
                }
            }
        }
    }

    @Test
    fun itAsksForAWithdrawalFirst() {
        show()
        waitFor(string(R.string.auto_payout_needs_delivery))
        shot("auto-first")
    }

    @Test
    fun turningItOnAsksForUnlock() {
        records.records += payoutRecord("old", PayoutStatus.DELIVERED)
        show()
        waitFor(string(R.string.auto_payout_warning))
        shot("auto-off")
        compose.onNodeWithText("US$ 50").performClick()
        compose.onNodeWithText(string(R.string.auto_payout_turn_on)).performClick()
        waitFor(string(R.string.auto_payout_is_on))
        shot("auto-on")
        assertEquals(1, isUnlocked)
        assertEquals(50_000_000L, rules.rule?.thresholdMicros)
        compose.onNodeWithText(string(R.string.dollar_turn_off)).performClick()
        waitFor(string(R.string.auto_payout_warning))
        assertNull(rules.rule)
    }

    @Test
    fun itSaysWhenItIsPaused() {
        val back = payoutRecord("back", PayoutStatus.REFUNDED).copy(isAutomatic = true)
        records.records += back
        rules.rule = AutoPayoutRule(back.address, back.network, back.asset, 20_000_000L, 0L)
        show()
        waitFor(string(R.string.auto_payout_paused_returned))
        shot("auto-paused")
    }
}
