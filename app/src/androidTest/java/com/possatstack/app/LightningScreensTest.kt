package com.possatstack.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.possatstack.app.sales.SalesRepository
import com.possatstack.app.store.FakeStoreSettings
import com.possatstack.app.store.StoreProfile
import com.possatstack.app.ui.charge.ChargeCreator
import com.possatstack.app.ui.charge.ChargeDetailsScreen
import com.possatstack.app.ui.charge.ChargeDetailsViewModel
import com.possatstack.app.ui.charge.ChargePaidScreen
import com.possatstack.app.ui.charge.ChargePaidViewModel
import com.possatstack.app.ui.charge.ChargeScreen
import com.possatstack.app.ui.charge.ChargeViewModel
import com.possatstack.app.ui.sales.SalesScreen
import com.possatstack.app.ui.sales.SalesViewModel
import com.possatstack.app.ui.theme.PosTheme
import com.possatstack.app.wallet.FakeOnChainWalletEngine
import com.possatstack.app.wallet.WalletError
import com.possatstack.app.wallet.dollar.FakeStablecoinConnector
import com.possatstack.app.wallet.lightning.FakeLightningEngine
import com.possatstack.app.wallet.lightning.LightningEvent
import com.possatstack.app.wallet.lightning.LightningUnavailableReason
import com.possatstack.app.wallet.payment.ChargePayload
import com.possatstack.app.wallet.payment.DefaultPaymentOrchestrator
import com.possatstack.app.wallet.payment.FakeChargeRecordStore
import com.possatstack.app.wallet.rate.CurrencyCode
import com.possatstack.app.wallet.rate.FakeExchangeRateProvider
import com.possatstack.app.wallet.send.fakeSendCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test

class LightningScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = FakeLightningEngine()
    private val rates = FakeExchangeRateProvider()
    private val records = FakeChargeRecordStore()
    private val settings = FakeStoreSettings(StoreProfile("Padaria", CurrencyCode.BRL))
    private val orchestrator =
        DefaultPaymentOrchestrator(
            engine = FakeOnChainWalletEngine(),
            lightningEngine = engine,
            rateProvider = rates,
            chargeRecords = records,
            scope = scope,
            pollIntervalMs = Long.MAX_VALUE,
        )
    private val creator = ChargeCreator(orchestrator, engine)
    private val sends = fakeSendCoordinator(engine)
    private val repository =
        SalesRepository(engine, orchestrator, records, rates, settings, sends, FakeStablecoinConnector())
    private val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources

    private sealed interface Screen {
        data object Keypad : Screen

        data class Payment(val id: String) : Screen

        data class Paid(val id: String) : Screen

        data object Sales : Screen
    }

    private var screen by mutableStateOf<Screen>(Screen.Keypad)

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun string(
        id: Int,
        vararg arguments: Any,
    ) = resources.getString(id, *arguments)

    private fun waitFor(text: String) {
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(text).assertIsDisplayed()
    }

    private fun showApp() {
        val keypad = ChargeViewModel(creator, rates, repository, settings)
        val sales = SalesViewModel(repository)
        val payments = mutableMapOf<String, ChargeDetailsViewModel>()
        compose.setContent {
            PosTheme(darkTheme = false, dynamicColor = false) {
                when (val current = screen) {
                    Screen.Keypad ->
                        ChargeScreen({ screen = Screen.Payment(it) }, { screen = Screen.Sales }, keypad)
                    is Screen.Payment ->
                        ChargeDetailsScreen(
                            onDismiss = { screen = Screen.Keypad },
                            onPaid = { screen = Screen.Paid(it) },
                            onRetried = { screen = Screen.Payment(it) },
                            viewModel =
                                payments.getOrPut(current.id) {
                                    ChargeDetailsViewModel(
                                        orchestrator,
                                        FakeOnChainWalletEngine(),
                                        creator,
                                        current.id,
                                        System::currentTimeMillis,
                                    )
                                },
                        )
                    is Screen.Paid ->
                        ChargePaidScreen(
                            onNewCharge = { screen = Screen.Keypad },
                            viewModel = ChargePaidViewModel(orchestrator, settings, current.id),
                        )
                    Screen.Sales -> SalesScreen(onOpenSale = {}, onSend = {}, viewModel = sales)
                }
            }
        }
    }

    private fun typeFiveReais() {
        listOf("5", "0", "0").forEach { compose.onNodeWithText(it).performClick() }
        compose.onNodeWithText(string(R.string.charge_amount, "R$ 5,00")).performClick()
    }

    private fun pay(id: String) =
        runBlocking {
            val charge = requireNotNull(orchestrator.getCharge(id))
            val invoice = (charge.payload as ChargePayload.LightningInvoice).bolt11
            engine.emit(
                LightningEvent.PaymentReceived("payment-1", invoice, charge.amountSats, System.currentTimeMillis()),
            )
        }

    @Test
    fun chargeIsPaidAndListed() {
        showApp()
        compose.onNodeWithText(string(R.string.charge)).assertIsNotEnabled()
        typeFiveReais()
        waitFor(string(R.string.waiting_for_customer))
        compose.onNodeWithText("R$ 5,00").assertIsDisplayed()

        pay((screen as Screen.Payment).id)
        waitFor(string(R.string.charge_status_paid))
        compose.onNodeWithText("Padaria").assertExists()

        compose.onNodeWithText(string(R.string.new_charge)).performClick()
        waitFor(string(R.string.charge_enter_amount))
        waitFor("R$ 5,00")
        compose.onNodeWithText(string(R.string.sales_today)).performClick()
        waitFor(string(R.string.sale_title))
    }

    @Test
    fun expiredChargeIsCreatedAgain() {
        engine.expiryOverrideMs = 1_500L
        showApp()
        typeFiveReais()
        waitFor(string(R.string.expired_title))
        val expiredId = (screen as Screen.Payment).id

        engine.expiryOverrideMs = null
        compose.onNodeWithText(string(R.string.generate_again)).performClick()
        waitFor(string(R.string.waiting_for_customer))
        assert((screen as Screen.Payment).id != expiredId)
    }

    @Test
    fun offlineKeepsTheAmountAndRetries() {
        engine.callFailure = WalletError.LightningUnavailable(LightningUnavailableReason.NO_NETWORK)
        showApp()
        typeFiveReais()
        waitFor(string(R.string.problem_network_title))

        compose.onNodeWithText(string(R.string.back_to_keypad)).performClick()
        waitFor("R$ 5,00")
        compose.onNodeWithText(string(R.string.charge_amount, "R$ 5,00")).performClick()
        waitFor(string(R.string.problem_network_title))

        engine.callFailure = null
        compose.onNodeWithText(string(R.string.try_again)).performClick()
        waitFor(string(R.string.waiting_for_customer))
    }

    private companion object {
        const val TIMEOUT_MS = 6_000L
    }
}
