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
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.ui.payout.PayoutDetailScreen
import com.possatstack.app.ui.payout.PayoutDetailViewModel
import com.possatstack.app.ui.payout.PayoutHistoryScreen
import com.possatstack.app.ui.payout.PayoutHistoryViewModel
import com.possatstack.app.ui.payout.PayoutScreen
import com.possatstack.app.ui.payout.PayoutViewModel
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.payout.FakePayoutConnector
import com.possatstack.app.wallet.payout.FakePayoutRoute
import com.possatstack.app.wallet.payout.PayoutAsset
import com.possatstack.app.wallet.payout.PayoutNetwork
import com.possatstack.app.wallet.payout.PayoutState
import com.possatstack.app.wallet.payout.PayoutStatus
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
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

class PayoutScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connector = FakePayoutConnector()
    private val dollars = FakeStablecoinConnector(dollars = DollarAmount(12_340_000L))
    private val engine = FakeLightningEngine()
    private val payouts = fakePayoutCoordinator(connector, dollars, engine, scope = scope)
    private var isSecured = true
    private var detailOf by mutableStateOf<String?>(null)
    private var isHistory by mutableStateOf(false)

    init {
        connector.routes[ADDRESS] =
            listOf(
                FakePayoutRoute(),
                FakePayoutRoute(PayoutNetwork.TRON, minimum = DollarAmount.ofCents(500L)),
                FakePayoutRoute(PayoutNetwork.BASE, PayoutAsset.USDC),
            )
    }

    @After
    fun tearDown() = scope.cancel()

    private fun string(
        id: Int,
        vararg arguments: Any,
    ) = context.resources.getString(id, *arguments)

    private fun waitFor(text: String) =
        compose.waitUntil(6_000L) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(text: String) {
        waitFor(text)
        compose.onAllNodes(hasText(text)).onFirst().performClick()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val bitmap = compose.onNodeWithTag("root").captureToImage().asAndroidBitmap()
        FileOutputStream(File(folder, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show() {
        val viewModel =
            PayoutViewModel(connector, payouts, dollars, engine, FakeExchangeRateProvider(), FakeStoreSettings())
        val unlock =
            object : DeviceUnlock {
                override val isSecured = this@PayoutScreenTest.isSecured

                override fun request() = viewModel.confirm { detailOf = it }
            }
        val history = PayoutHistoryViewModel(payouts)
        val details = mutableMapOf<String, PayoutDetailViewModel>()
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                Box(Modifier.requiredSize(360.dp, 536.dp).background(Color.White).testTag("root")) {
                    val id = detailOf
                    when {
                        isHistory -> PayoutHistoryScreen(onOpen = {}, viewModel = history)
                        id != null ->
                            PayoutDetailScreen(
                                onDone = { isHistory = true },
                                viewModel = details.getOrPut(id) { PayoutDetailViewModel(payouts, id) },
                            )
                        else ->
                            PayoutScreen(
                                onStarted = { detailOf = it },
                                viewModel = viewModel,
                                scanner = { onResult -> TextButton(onClick = { onResult(ADDRESS) }) { Text("scan") } },
                                unlock = unlock,
                            )
                    }
                }
            }
        }
    }

    private fun goToReview(route: String) {
        tap("scan")
        waitFor(route)
        shot("payout-routes")
        tap(route)
        tap(string(R.string.payout_take_all))
        waitFor(string(R.string.payout_final_warning))
    }

    @Test
    fun aWithdrawalIsReviewedUnlockedAndDelivered() {
        connector.onPay = { PayoutState(PayoutStatus.DELIVERED, DollarAmount(12_300_000L), "0x9f2c") }
        show()
        goToReview("USDT · Polygon")
        shot("payout-review")
        tap(string(R.string.payout_confirm))
        waitFor(string(R.string.payout_status_delivered))
        shot("payout-delivered")
        assertEquals(12_340_000L, connector.payCalls.single().first.amountIn)
        tap(string(R.string.done))
        waitFor("USDT · Polygon")
        shot("payout-history")
    }

    @Test
    fun anExpensiveNetworkIsPointedOut() {
        connector.fee = DollarAmount.ofCents(143L)
        show()
        goToReview("USDT · Tron")
        waitFor(ADDRESS)
        shot("payout-expensive")
    }

    @Test
    fun withoutAnAnswerItAsksNotToRepeat() {
        connector.onPay = { PayoutState(PayoutStatus.PENDING) }
        show()
        goToReview("USDC · Base")
        tap(string(R.string.payout_confirm))
        waitFor(string(R.string.payout_pending_message))
        shot("payout-pending")
    }

    @Test
    fun aReturnedWithdrawalDoesNotSayItArrives() {
        connector.onPay = { PayoutState(PayoutStatus.REFUNDED) }
        show()
        goToReview("USDT · Polygon")
        tap(string(R.string.payout_confirm))
        waitFor(string(R.string.payout_refunded_message))
        compose.onNodeWithText(string(R.string.payout_arrives)).assertDoesNotExist()
        compose.onNodeWithText(string(R.string.payout_leaves)).assertDoesNotExist()
    }

    @Test
    fun withoutScreenLockNothingLeaves() {
        isSecured = false
        show()
        goToReview("USDT · Polygon")
        compose.onNodeWithText(string(R.string.payout_confirm)).assertDoesNotExist()
        shot("payout-no-lock")
        assertTrue(connector.payCalls.isEmpty())
    }

    private companion object {
        const val ADDRESS = "0x52908400098527886E0F7030069857D2E4169EE7"
    }
}
