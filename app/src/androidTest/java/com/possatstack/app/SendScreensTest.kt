package com.possatstack.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.ui.sales.SaleDetailScreen
import com.possatstack.app.ui.sales.SaleDetailViewModel
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.send.SendDetailScreen
import com.possatstack.app.ui.send.SendDetailViewModel
import com.possatstack.app.ui.send.SendHistoryScreen
import com.possatstack.app.ui.send.SendHistoryViewModel
import com.possatstack.app.ui.send.SendScreen
import com.possatstack.app.ui.send.SendViewModel
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.SendState
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.lightning.SendTarget
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.DefaultPaymentOrchestrator
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.send.FakeSendRecordStore
import com.possatstack.app.wallet.send.fakeSendCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class SendScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private class FakeUnlock(override var isSecured: Boolean = true) : DeviceUnlock {
        var requests = 0
        var succeeds = true
        lateinit var onUnlocked: () -> Unit

        override fun request() {
            requests++
            if (succeeds) onUnlocked()
        }
    }

    private sealed interface Screen {
        data class Send(val route: AppDestination.Send) : Screen

        data class Detail(val id: String) : Screen

        data object History : Screen

        data object Sale : Screen
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = FakeLightningEngine()
    private val rates = FakeExchangeRateProvider()
    private val charges = FakeChargeRecordStore()
    private val store = FakeSendRecordStore()
    private val settings = FakeStoreSettings()
    private val connector = FakeStablecoinConnector()
    private val sends = fakeSendCoordinator(engine, store, charges, scope)
    private val orchestrator =
        DefaultPaymentOrchestrator(FakeOnChainWalletEngine(), engine, rates, charges, scope, Long.MAX_VALUE)
    private val sales = SalesRepository(engine, orchestrator, charges, rates, settings, sends, connector)
    private val unlock = FakeUnlock()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var screen by mutableStateOf<Screen>(Screen.Send(AppDestination.Send()))

    init {
        val expiresAt = System.currentTimeMillis() + 600_000L
        engine.addReceived(LightningPayment("sale", "ln-sale", 3_000L, "Café", System.currentTimeMillis()))
        charges.records += ChargeRecord("ln-sale", 1_680L, "BRL", "560000", "fake", 0L, 0L)
        engine.targets[CODE] = SendTarget.Invoice("lnbc500", 500L, "Fornecedor de pão", expiresAt)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun string(
        id: Int,
        vararg arguments: Any,
    ) = context.resources.getString(id, *arguments)

    private fun waitFor(text: String) {
        compose.waitUntil(6_000L) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val bitmap = compose.onNodeWithTag(ROOT).captureToImage().asAndroidBitmap()
        FileOutputStream(File(folder, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun showApp() {
        val sendModels = mutableMapOf<AppDestination.Send, SendViewModel>()
        val details = mutableMapOf<String, SendDetailViewModel>()
        val history = SendHistoryViewModel(sends)
        val sale = SaleDetailViewModel(sales, "sale")
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                Box(Modifier.requiredSize(360.dp, 536.dp).background(Color.White).testTag(ROOT)) {
                    when (val current = screen) {
                        is Screen.Send -> {
                            val model =
                                sendModels.getOrPut(current.route) {
                                    SendViewModel(sends, engine, rates, sales, connector, settings, current.route)
                                }
                            unlock.onUnlocked = { model.confirm { screen = Screen.Detail(it) } }
                            SendScreen(
                                onStarted = { screen = Screen.Detail(it) },
                                viewModel = model,
                                scanner = { onResult ->
                                    TextButton(onClick = { onResult(CODE) }) { Text(SCAN) }
                                },
                                unlock = unlock,
                            )
                        }
                        is Screen.Detail ->
                            SendDetailScreen(
                                onDone = { screen = Screen.History },
                                onRetry = { screen = Screen.Send(AppDestination.Send(retryOf = it)) },
                                viewModel =
                                    details.getOrPut(current.id) { SendDetailViewModel(sends, current.id, NOW) },
                            )
                        Screen.History ->
                            SendHistoryScreen(onOpen = { screen = Screen.Detail(it) }, viewModel = history)
                        Screen.Sale ->
                            SaleDetailScreen(
                                onRefund = { screen = Screen.Send(AppDestination.Send(refundOf = it)) },
                                viewModel = sale,
                            )
                    }
                }
            }
        }
    }

    private fun scan() {
        waitFor(SCAN)
        compose.onNodeWithText(SCAN).performClick()
    }

    @Test
    fun invoiceIsReviewedUnlockedAndSent() {
        showApp()
        scan()
        val button = string(R.string.send_amount, "R$ 2,80")
        waitFor(button)
        shot("review")
        compose.onNodeWithText(button).assertIsEnabled().performClick()
        waitFor(string(R.string.send_status_sent))
        shot("sent")
        assertEquals(1, engine.sendCalls.size)
        compose.onNodeWithText(string(R.string.done)).performClick()
        waitFor("Fornecedor de pão")
        shot("history")
    }

    @Test
    fun withoutScreenLockNothingCanBeSent() {
        unlock.isSecured = false
        showApp()
        scan()
        waitFor(string(R.string.send_open_lock_settings))
        shot("no-lock")
        compose.onNodeWithText(string(R.string.send_amount, "R$ 2,80")).assertDoesNotExist()
        assertTrue(engine.sendCalls.isEmpty())
    }

    @Test
    fun cancelledUnlockSendsNothing() {
        unlock.succeeds = false
        showApp()
        scan()
        val button = string(R.string.send_amount, "R$ 2,80")
        waitFor(button)
        compose.onNodeWithText(button).performClick()
        compose.waitForIdle()
        assertEquals(1, unlock.requests)
        assertTrue(engine.sendCalls.isEmpty())
        compose.onNodeWithText(button).assertIsEnabled()
    }

    @Test
    fun missingFundsTurnTheButtonOff() {
        engine.targets[CODE] = SendTarget.Invoice("lnbc3000", 3_000L, null, System.currentTimeMillis() + 600_000L)
        showApp()
        scan()
        val button = string(R.string.send_amount, "R$ 16,80")
        waitFor(button)
        compose.onNodeWithText(button).assertIsNotEnabled()
        shot("missing-funds")
    }

    @Test
    fun noAnswerShowsInProgressInsteadOfFailed() {
        engine.onSend = { SendState(SendStatus.PENDING, 3L) }
        showApp()
        scan()
        val button = string(R.string.send_amount, "R$ 2,80")
        waitFor(button)
        compose.onNodeWithText(button).performClick()
        waitFor(string(R.string.send_status_pending))
        shot("pending")
        compose.onNodeWithText(string(R.string.try_again)).assertDoesNotExist()
    }

    @Test
    fun higherFeeGoesBackToAReviewWithTheNewFee() {
        engine.onSend = { throw WalletError.SendRejected(WalletError.FeeChanged) }
        showApp()
        scan()
        val button = string(R.string.send_amount, "R$ 2,80")
        waitFor(button)
        compose.onNodeWithText(button).performClick()
        waitFor(string(R.string.send_failed_fee))
        shot("fee-changed")
        engine.sendFeeSats = 9L
        compose.onNodeWithText(string(R.string.try_again)).performClick()
        waitFor("R$ 0,05 (9 sats)")
    }

    @Test
    fun openInvoiceTakesTheTypedAmountOrEverything() {
        engine.targets[CODE] = SendTarget.Address("ana@loja.com", "ana@loja.com", "loja.com", 1L, 1_000_000L)
        showApp()
        scan()
        waitFor(string(R.string.send_continue))
        compose.onNodeWithText(string(R.string.send_continue)).assertIsNotEnabled()
        listOf("5", "6", "0").forEach { compose.onNodeWithText(it).performClick() }
        shot("amount")
        compose.onNodeWithText(string(R.string.send_everything)).performClick()
        waitFor("ana@loja.com")
        compose.onNodeWithText("loja.com").assertIsDisplayed()
        shot("everything")
    }

    @Test
    fun saleIsRefunded() {
        screen = Screen.Sale
        engine.addReceived(LightningPayment("extra", "ln-extra", 100L, null, 0L))
        engine.targets[CODE] = SendTarget.Invoice("lnbcopen", null, null, System.currentTimeMillis() + 600_000L)
        showApp()
        waitFor(string(R.string.refund_action))
        compose.onNodeWithText(string(R.string.refund_action)).performClick()
        waitFor(SCAN)
        shot("refund-read")
        scan()
        waitFor(string(R.string.send_continue))
        compose.onNodeWithText(string(R.string.send_everything)).assertDoesNotExist()
        shot("refund-amount")
        compose.onNodeWithText(string(R.string.send_continue)).performClick()
        waitFor(string(R.string.refund_review))
        shot("refund-review")
        compose.onNodeWithText(string(R.string.send_amount, "R$ 16,80")).performClick()
        waitFor(string(R.string.send_status_sent))
        screen = Screen.Sale
        waitFor(string(R.string.sale_refunded))
        compose.onNodeWithText(string(R.string.refund_action)).assertDoesNotExist()
        shot("refunded-sale")
    }

    private companion object {
        const val ROOT = "root"
        const val SCAN = "scan"
        const val CODE = "code"
        val NOW: () -> Long = { System.currentTimeMillis() + 28_000L }
    }
}
