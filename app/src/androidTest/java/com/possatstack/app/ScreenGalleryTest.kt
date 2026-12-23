package com.possatstack.app

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.navigation.MainTab
import com.possatstack.app.navigation.PosBottomBar
import com.possatstack.app.navigation.PosTopBar
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.store.StoreProfile
import com.possatstack.app.ui.charge.ChargeCreator
import com.possatstack.app.ui.charge.ChargeDetailsScreen
import com.possatstack.app.ui.charge.ChargeDetailsViewModel
import com.possatstack.app.ui.charge.ChargePaidScreen
import com.possatstack.app.ui.charge.ChargePaidViewModel
import com.possatstack.app.ui.charge.ChargeResult
import com.possatstack.app.ui.charge.ChargeScreen
import com.possatstack.app.ui.charge.ChargeViewModel
import com.possatstack.app.ui.onboarding.OnboardingSetupScreen
import com.possatstack.app.ui.onboarding.StoreSetupScreen
import com.possatstack.app.ui.onboarding.WelcomeCarouselScreen
import com.possatstack.app.ui.sales.SaleDetailScreen
import com.possatstack.app.ui.sales.SaleDetailViewModel
import com.possatstack.app.ui.sales.SalesScreen
import com.possatstack.app.ui.sales.SalesViewModel
import com.possatstack.app.ui.settings.LightningEngineScreen
import com.possatstack.app.ui.settings.SettingsScreen
import com.possatstack.app.ui.settings.SettingsViewModel
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.ui.wallet.WalletScreen
import com.possatstack.app.ui.wallet.WalletViewModel
import com.possatstack.app.ui.wallet.seedphrase.SeedPhraseWarningScreen
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.history.MovementConversion
import com.possatstack.app.wallet.history.micros
import com.possatstack.app.wallet.history.sats
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.KeptIn
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningPayment
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.payment.Charge
import com.possatstack.app.wallet.payment.ChargePayload
import com.possatstack.app.wallet.payment.ChargeRecord
import com.possatstack.app.wallet.payment.DefaultPaymentOrchestrator
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.payout.fakeAutoPayouts
import com.possatstack.app.wallet.payout.fakePayoutCoordinator
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.rate.FiatAmount
import com.possatstack.app.wallet.send.fakeSendCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

class ScreenGalleryTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = FakeLightningEngine()
    private val rates = FakeExchangeRateProvider()
    private val records = FakeChargeRecordStore()
    private val settings = FakeStoreSettings(StoreProfile("Padaria Exemplo", CurrencyCode.BRL))
    private val connector = FakeStablecoinConnector(DollarState.Available(isOn = true))
    private val orchestrator =
        DefaultPaymentOrchestrator(engine, rates, records, scope)
    private val creator = ChargeCreator(orchestrator, engine)
    private val sales =
        SalesRepository(engine, orchestrator, records, rates, settings, fakeSendCoordinator(engine), connector)

    @After
    fun tearDown() = scope.cancel()

    private fun string(
        id: Int,
        vararg arguments: Any,
    ) = context.resources.getString(id, *arguments)

    private fun waitFor(text: String) =
        compose.waitUntil(6_000L) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun shot(name: String) {
        compose.waitForIdle()
        val folder = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
        val bitmap = compose.onNodeWithTag("root").captureToImage().asAndroidBitmap()
        FileOutputStream(File(folder, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(
        title: Int? = null,
        tab: MainTab? = null,
        content: @Composable () -> Unit,
    ) = compose.setContent {
        PosTheme(darkTheme = false, dynamicColor = false) {
            Column(Modifier.requiredSize(360.dp, 640.dp).background(Color.White).testTag("root")) {
                if (title != null || tab != null) {
                    PosTopBar(title?.let { stringResource(it) } ?: "Padaria Exemplo", tab == null, onBack = {})
                }
                Box(Modifier.weight(1f).fillMaxSize()) { content() }
                if (tab != null) PosBottomBar(tab, onSelect = {})
            }
        }
    }

    private fun charge(memo: String? = null): Charge =
        runBlocking {
            (creator.create(FiatAmount(2_450L, CurrencyCode.BRL), memo) as ChargeResult.Created).charge
        }

    private fun showCharge(id: String) =
        show(R.string.payment_title) {
            ChargeDetailsScreen(
                onDismiss = {},
                onPaid = {},
                onRetried = {},
                viewModel = ChargeDetailsViewModel(orchestrator, creator, id, System::currentTimeMillis),
            )
        }

    private fun fillSales() =
        runBlocking {
            val now = System.currentTimeMillis()
            val conversion = MovementConversion(sats(4_375L), micros(4_350_000L), listOf(sats(13L)))
            engine.addReceived(
                LightningPayment("pay-1", "lnbcfakea", 4_375L, "Mesa 4", now, KeptIn.DOLLAR, conversion),
            )
            engine.addReceived(LightningPayment("pay-2", "lnbcfakeb", 1_250L, null, now - 1, KeptIn.BITCOIN))
            records.save(ChargeRecord("lnbcfakea", 2_450L, "BRL", "560000", "fake", now, now))
            records.save(ChargeRecord("lnbcfakeb", 700L, "BRL", "560000", "fake", now, now))
            connector.dollars = DollarAmount(4_350_000L)
        }

    @Test
    fun onboardingWelcome() {
        show { WelcomeCarouselScreen(onCreateWallet = {}, onRestoreWallet = {}) }
        shot("onboarding-welcome")
    }

    @Test
    fun onboardingCreate() {
        show { OnboardingSetupScreen(onCreate = {}) }
        shot("onboarding-create")
    }

    @Test
    fun onboardingStore() {
        val viewModel = SettingsViewModel(FakeStoreSettings(), engine, connector)
        show(R.string.your_store) { StoreSetupScreen(string(R.string.start_charging), {}, viewModel) }
        shot("onboarding-store")
    }

    @Test
    fun chargeKeypad() {
        fillSales()
        val viewModel = ChargeViewModel(creator, rates, sales, settings)
        show(tab = MainTab.CHARGE) { ChargeScreen({}, {}, viewModel) }
        waitFor(string(R.string.charge_enter_amount))
        shot("charge-empty")
        listOf("2", "4", "5", "0").forEach { compose.onNodeWithText(it).performClick() }
        waitFor(string(R.string.charge_amount, "R$ 24,50"))
        shot("charge-typed")
    }

    @Test
    fun chargeOffline() {
        engine.callFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
        val viewModel = ChargeViewModel(creator, rates, sales, settings)
        show(tab = MainTab.CHARGE) { ChargeScreen({}, {}, viewModel) }
        listOf("5", "0", "0").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText(string(R.string.charge_amount, "R$ 5,00")).performClick()
        waitFor(string(R.string.problem_network_title))
        shot("charge-offline")
    }

    @Test
    fun chargeWaiting() {
        showCharge(charge().id)
        waitFor(string(R.string.waiting_for_customer))
        shot("charge-waiting")
    }

    @Test
    fun chargeExpired() {
        engine.expiryOverrideMs = 500L
        showCharge(charge().id)
        waitFor(string(R.string.expired_title))
        shot("charge-expired")
    }

    @Test
    fun chargePaid() {
        val charge = charge("Mesa 4")
        val invoice = (charge.payload as ChargePayload.LightningInvoice).bolt11
        val viewModel = ChargePaidViewModel(orchestrator, settings, charge.id)
        show { ChargePaidScreen(onNewCharge = {}, viewModel = viewModel) }
        runBlocking {
            engine.emit(
                LightningEvent.PaymentReceived("pay-1", invoice, charge.amountSats, System.currentTimeMillis()),
            )
        }
        waitFor(string(R.string.charge_status_paid))
        shot("charge-paid")
    }

    @Test
    fun salesToday() {
        fillSales()
        val viewModel = SalesViewModel(sales)
        show(R.string.sales_title, MainTab.SALES) { SalesScreen({}, {}, viewModel) }
        waitFor("Mesa 4")
        shot("sales-list")
    }

    @Test
    fun salesEmpty() {
        val viewModel = SalesViewModel(sales)
        show(R.string.sales_title, MainTab.SALES) { SalesScreen({}, {}, viewModel) }
        waitFor(string(R.string.sales_empty))
        shot("sales-empty")
    }

    @Test
    fun saleDetail() {
        fillSales()
        val viewModel = SaleDetailViewModel(sales, "pay-1")
        show(R.string.sale_title) { SaleDetailScreen(onRefund = {}, viewModel = viewModel) }
        waitFor(string(R.string.statement_converted_to))
        shot("sale-detail")
        compose.onNodeWithText(string(R.string.refund_action)).performScrollTo()
        shot("sale-detail-bottom")
    }

    @Test
    fun settingsList() {
        engine.forceState(LightningEngineState.Ready)
        settings.setBackupConfirmed(true)
        val viewModel = SettingsViewModel(settings, engine, connector)
        show(R.string.settings, MainTab.SETTINGS) { SettingsScreen({}, viewModel) }
        shot("settings-top")
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        shot("settings-bottom")
    }

    @Test
    fun walletManagement() {
        val sends = fakeSendCoordinator(engine)
        val payouts = fakePayoutCoordinator()
        val viewModel =
            WalletViewModel(
                FakeOnChainWalletEngine().apply { hasWalletValue = true },
                engine,
                settings,
                records,
                sends,
                payouts,
                fakeAutoPayouts(payouts = payouts, sends = sends),
            )
        show(R.string.wallet_management) { WalletScreen(onNavigate = {}, viewModel = viewModel) }
        shot("wallet-management")
    }

    @Test
    fun engineReady() {
        engine.forceState(LightningEngineState.Ready)
        engine.lastSyncedAtEpochMs.value = System.currentTimeMillis()
        val viewModel = SettingsViewModel(settings, engine, connector)
        show(R.string.lightning_engine) { LightningEngineScreen(viewModel) }
        shot("engine-ready")
    }

    @Test
    fun engineOffline() {
        engine.forceUnavailable(LightningUnavailableReason.NO_NETWORK)
        val viewModel = SettingsViewModel(settings, engine, connector)
        show(R.string.lightning_engine) { LightningEngineScreen(viewModel) }
        shot("engine-offline")
    }

    @Test
    fun recoveryWarning() {
        show(R.string.recovery_phrase) { SeedPhraseWarningScreen(onConfirmed = {}) }
        shot("recovery-warning")
    }
}
