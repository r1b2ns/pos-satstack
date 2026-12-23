package com.possatstack.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.navigation.MainTab
import com.possatstack.app.navigation.PosBottomBar
import com.possatstack.app.statement.fakeStatementRepository
import com.possatstack.app.ui.statement.StatementDetailScreen
import com.possatstack.app.ui.statement.StatementDetailViewModel
import com.possatstack.app.ui.statement.StatementScreen
import com.possatstack.app.ui.statement.StatementViewModel
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.history.FakeWalletHistory
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.history.MovementKind
import com.possatstack.app.wallet.history.micros
import com.possatstack.app.wallet.history.movement
import com.possatstack.app.wallet.history.sats
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.KeptIn
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payout.FakePayoutRecordStore
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.payout.payoutRecord
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.sendRecord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class StatementScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val now = System.currentTimeMillis()
    private val history = FakeWalletHistory()
    private val charges = FakeChargeRecordStore()
    private val sends = FakeSendRecordStore()
    private val payouts = FakePayoutRecordStore()
    private val dollars = FakeStablecoinConnector(DollarState.Available(isOn = true), DollarAmount(2_270_000L))
    private val opened = mutableListOf<String>()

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
        val viewModel =
            StatementViewModel(
                fakeStatementRepository(history, FakeLightningEngine(), dollars, charges, sends, payouts),
            )
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                Column(Modifier.requiredSize(360.dp, 592.dp).background(Color.White).testTag("root")) {
                    Box(Modifier.weight(1f)) {
                        StatementScreen(onOpen = { opened += it.id }, viewModel = viewModel)
                    }
                    PosBottomBar(selected = MainTab.STATEMENT, onSelect = {})
                }
            }
        }
    }

    private fun fill() =
        runBlocking {
            val conversion = MovementConversion(sats(2_330L), micros(1_050_000L), listOf(sats(5L)))
            charges.save(ChargeRecord("lnbc-a", 600L, "BRL", "257557", "fake", now, now))
            charges.save(ChargeRecord("lnbc-b", 100L, "BRL", "257557", "fake", now, now))
            history.movements += movement("a", amount = sats(2_330L), at = now, conversion = conversion)
            history.movements += movement("b", amount = sats(388L), at = now - 1).copy(keptIn = KeptIn.BITCOIN)
            history.movements +=
                movement(
                    "c",
                    MovementKind.CONVERSION,
                    at = now - 2,
                    conversion = MovementConversion(sats(2_718L), micros(1_220_000L), listOf(micros(3_000L))),
                )
            sends.records += sendRecord("d", SendStatus.SENT, minorUnits = 1_000L)
            history.movements +=
                movement("d", MovementKind.LIGHTNING_SENT, sats(3_880L), now - DAY, fee = sats(12L))
            payouts.records += payoutRecord("e", PayoutStatus.DELIVERING, createdAt = now - DAY)
            history.movements += movement("f", MovementKind.SPARK_RECEIVED, sats(193L), now - 3 * DAY)
        }

    @Test
    fun everyMovementIsListedOnce() {
        fill()
        show()
        waitFor(string(R.string.statement_waiting))
        shot("statement-top")
        val list = compose.onNode(hasScrollToNodeAction())
        list.performScrollToNode(hasText(string(R.string.statement_receipt)))
        shot("statement-bottom")
        list.performScrollToNode(hasText(string(R.string.statement_to_dollar)))
        compose.onNodeWithText(string(R.string.statement_to_dollar)).performClick()
        assertEquals(listOf("c"), opened)
        list.performScrollToNode(hasText(string(R.string.statement_conversions)))
        compose.onNodeWithText(string(R.string.statement_conversions)).performClick()
        waitFor(string(R.string.statement_to_dollar))
        compose.onNodeWithText(string(R.string.statement_receipt)).assertDoesNotExist()
        shot("statement-conversions")
    }

    @Test
    fun aConversionShowsWhatLeftAndWhatArrived() {
        fill()
        val repository = fakeStatementRepository(history, FakeLightningEngine(), dollars, charges, sends, payouts)
        val viewModel = StatementDetailViewModel(repository, "c")
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                Box(Modifier.requiredSize(360.dp, 536.dp).background(Color.White).testTag("root")) {
                    StatementDetailScreen(viewModel)
                }
            }
        }
        waitFor(string(R.string.statement_cost_note))
        compose.onNodeWithText(string(R.string.statement_conversion_fee)).assertExists()
        shot("statement-detail")
    }

    @Test
    fun anUnexplainedBalanceIsShown() {
        show()
        waitFor(string(R.string.statement_empty))
        shot("statement-empty")
        compose.onNodeWithText(string(R.string.statement_always)).performClick()
        waitFor(context.resources.getString(R.string.statement_unexplained, "US$ 2,27"))
        shot("statement-unexplained")
    }

    private companion object {
        const val DAY = 86_400_000L
    }
}
