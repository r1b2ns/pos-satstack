package com.possatstack.app.navigation

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.possatstack.app.R
import com.possatstack.app.statement.EntryType
import com.possatstack.app.statement.StatementEntry
import com.possatstack.app.ui.charge.ChargeDetailsScreen
import com.possatstack.app.ui.charge.ChargePaidScreen
import com.possatstack.app.ui.charge.ChargeScreen
import com.possatstack.app.ui.components.SyncProgressToast
import com.possatstack.app.ui.dollar.DollarScreen
import com.possatstack.app.ui.onboarding.OnboardingSetupScreen
import com.possatstack.app.ui.onboarding.StoreSetupScreen
import com.possatstack.app.ui.onboarding.WelcomeCarouselScreen
import com.possatstack.app.ui.payout.AutoPayoutScreen
import com.possatstack.app.ui.payout.PayoutDetailScreen
import com.possatstack.app.ui.payout.PayoutHistoryScreen
import com.possatstack.app.ui.payout.PayoutScreen
import com.possatstack.app.ui.sales.SaleDetailScreen
import com.possatstack.app.ui.sales.SalesScreen
import com.possatstack.app.ui.scanqrcode.ScanQRCodeScreen
import com.possatstack.app.ui.send.SendDetailScreen
import com.possatstack.app.ui.send.SendHistoryScreen
import com.possatstack.app.ui.send.SendScreen
import com.possatstack.app.ui.settings.LightningEngineScreen
import com.possatstack.app.ui.settings.SettingsScreen
import com.possatstack.app.ui.settings.SettingsViewModel
import com.possatstack.app.ui.statement.StatementDetailScreen
import com.possatstack.app.ui.statement.StatementScreen
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.ui.wallet.WalletScreen
import com.possatstack.app.ui.wallet.WalletViewModel
import com.possatstack.app.ui.wallet.import.WalletImportScreen
import com.possatstack.app.ui.wallet.receive.WalletReceiveScreen
import com.possatstack.app.ui.wallet.seedphrase.SeedPhraseWarningScreen
import com.possatstack.app.ui.wallet.seedphrase.WalletSeedPhraseScreen
import com.possatstack.app.ui.wallet.send.WalletSendScreen
import com.possatstack.app.ui.wallet.transactions.WalletTransactionsScreen

@Composable
fun AppNavGraph(navController: NavHostController) {
    // Activity-scoped: the same instance is shared across all wallet screens and
    // allows the sync progress toast to be shown from any destination.
    val walletViewModel: WalletViewModel = hiltViewModel()
    val settingsViewModel: SettingsViewModel = hiltViewModel()
    val walletState by walletViewModel.state.collectAsStateWithLifecycle()
    val storeProfile by settingsViewModel.profile.collectAsStateWithLifecycle()

    // Wait for the wallet engine to report its current state before deciding
    // the start destination — otherwise the UI would briefly route through
    // onboarding even when a wallet is already configured.
    if (!walletState.isInitialized) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(color = BitcoinOrange)
        }
        return
    }

    val rootDestination: AppDestination =
        remember {
            when {
                !walletState.hasWallet -> AppDestination.Welcome
                storeProfile == null -> AppDestination.StoreSetup
                else -> AppDestination.Charge
            }
        }

    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val destination = currentBackStackEntry?.destination
    val chrome = screenChrome(destination)
    val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val canNavigateBack =
        remember(currentBackStackEntry) {
            navController.previousBackStackEntry != null
        }

    LaunchedEffect(walletState.hasWallet, destination) {
        if (!walletState.hasWallet && destination?.needsWallet() == true) {
            navController.replaceAllWith(AppDestination.Welcome)
        }
    }

    Scaffold(
        containerColor =
            if (destination?.hasRoute<AppDestination.ChargePaid>() == true) PosSuccess else Color.White,
        topBar = {
            if (chrome.hasTopBar) {
                PosTopBar(
                    title =
                        if (chrome.tab == MainTab.CHARGE) {
                            storeProfile?.name.orEmpty()
                        } else {
                            chrome.title?.let { stringResource(it) }.orEmpty()
                        },
                    canNavigateBack = canNavigateBack && chrome.tab == null,
                    onBack = { backDispatcher?.onBackPressed() },
                )
            }
        },
        bottomBar = {
            chrome.tab?.let { tab ->
                PosBottomBar(selected = tab, onSelect = { navController.openTab(it.destination) })
            }
            if (destination?.showsOnChainSync() == true) {
                SyncProgressToast(
                    progress = walletState.syncProgress,
                    modifier = Modifier.navigationBarsPadding().padding(16.dp),
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = rootDestination,
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding),
        ) {
            composable<AppDestination.Welcome> {
                WelcomeCarouselScreen(
                    onCreateWallet = { navController.open(AppDestination.OnboardingSetup) },
                    onRestoreWallet = { navController.open(AppDestination.WalletImport) },
                )
            }

            composable<AppDestination.OnboardingSetup> {
                var hasStarted by remember { mutableStateOf(false) }
                OnboardingSetupScreen(
                    isLoading = walletState.isLoading,
                    hasFailed = hasStarted && walletState.errorMessage != null,
                    onCreate = {
                        hasStarted = true
                        walletViewModel.clearError()
                        walletViewModel.createWallet {
                            navController.replaceAllWith(AppDestination.StoreSetup)
                        }
                    },
                )
            }

            composable<AppDestination.StoreSetup> {
                StoreSetupScreen(
                    buttonLabel = stringResource(R.string.start_charging),
                    onSaved = { navController.replaceAllWith(AppDestination.Charge) },
                )
            }

            composable<AppDestination.Charge> {
                ChargeScreen(
                    onChargeCreated = { navController.open(AppDestination.ChargeDetails(it)) },
                    onOpenSales = { navController.openTab(AppDestination.Sales) },
                )
            }

            composable<AppDestination.ChargeDetails> {
                ChargeDetailsScreen(
                    onDismiss = { navController.popBackStack() },
                    onPaid = { navController.replaceTopWith(AppDestination.ChargePaid(it)) },
                    onRetried = { navController.replaceTopWith(AppDestination.ChargeDetails(it)) },
                )
            }

            composable<AppDestination.ChargePaid> {
                ChargePaidScreen(onNewCharge = { navController.popBackStack() })
            }

            composable<AppDestination.Sales> {
                SalesScreen(
                    onOpenSale = { navController.open(AppDestination.SaleDetail(it)) },
                    onSend = { navController.open(AppDestination.Send()) },
                )
            }

            composable<AppDestination.SaleDetail> {
                SaleDetailScreen(onRefund = { navController.open(AppDestination.Send(refundOf = it)) })
            }

            composable<AppDestination.Send> {
                SendScreen(onStarted = { navController.replaceTopWith(AppDestination.SendDetail(it)) })
            }

            composable<AppDestination.SendDetail> {
                SendDetailScreen(
                    onDone = { navController.popBackStack() },
                    onRetry = { navController.replaceTopWith(AppDestination.Send(retryOf = it)) },
                )
            }

            composable<AppDestination.SendHistory> {
                SendHistoryScreen(onOpen = { navController.open(AppDestination.SendDetail(it)) })
            }

            composable<AppDestination.Statement> {
                StatementScreen(onOpen = { navController.open(it.detail()) })
            }

            composable<AppDestination.StatementDetail> {
                StatementDetailScreen()
            }

            composable<AppDestination.Settings> {
                SettingsScreen(onNavigate = navController::open)
            }

            composable<AppDestination.Dollar> {
                DollarScreen(
                    onBackup = { navController.open(AppDestination.SeedPhraseWarning) },
                    onWithdraw = { navController.open(AppDestination.Payout) },
                )
            }

            composable<AppDestination.Payout> {
                PayoutScreen(onStarted = { navController.replaceTopWith(AppDestination.PayoutDetail(it)) })
            }

            composable<AppDestination.PayoutDetail> {
                PayoutDetailScreen(onDone = { navController.popBackStack() })
            }

            composable<AppDestination.PayoutHistory> {
                PayoutHistoryScreen(onOpen = { navController.open(AppDestination.PayoutDetail(it)) })
            }

            composable<AppDestination.AutoPayout> {
                AutoPayoutScreen(onWithdraw = { navController.replaceTopWith(AppDestination.Payout) })
            }

            composable<AppDestination.StoreEdit> {
                StoreSetupScreen(
                    buttonLabel = stringResource(R.string.save),
                    onSaved = { navController.popBackStack() },
                )
            }

            composable<AppDestination.LightningEngine> {
                LightningEngineScreen()
            }

            // ── Wallet ────────────────────────────────────────────────────
            // All wallet screens receive the Activity-scoped WalletViewModel
            // so state changes (import, sync, balance) propagate instantly.

            composable<AppDestination.Wallet> {
                WalletScreen(onNavigate = navController::open, viewModel = walletViewModel)
            }

            composable<AppDestination.WalletImport> {
                WalletImportScreen(
                    onImported = {
                        navController.replaceAllWith(
                            if (storeProfile == null) AppDestination.StoreSetup else AppDestination.Charge,
                        )
                    },
                    viewModel = walletViewModel,
                )
            }

            composable<AppDestination.WalletReceive> {
                WalletReceiveScreen(viewModel = walletViewModel)
            }

            composable<AppDestination.WalletSend> {
                WalletSendScreen()
            }

            composable<AppDestination.WalletTransactions> {
                WalletTransactionsScreen(viewModel = walletViewModel)
            }

            composable<AppDestination.SeedPhraseWarning> {
                SeedPhraseWarningScreen(
                    onConfirmed = { navController.replaceTopWith(AppDestination.WalletSeedPhrase) },
                )
            }

            composable<AppDestination.WalletSeedPhrase> {
                WalletSeedPhraseScreen(
                    viewModel = walletViewModel,
                    onContinue = {
                        settingsViewModel.confirmBackup()
                        navController.popBackStack()
                    },
                )
            }

            composable<AppDestination.ScanQRCode> {
                ScanQRCodeScreen(
                    onResult = { value ->
                        navController.previousBackStackEntry
                            ?.savedStateHandle
                            ?.set(AppDestination.SCAN_RESULT_KEY, value)
                        navController.popBackStack()
                    },
                )
            }
        }
    }
}

private fun NavDestination.needsWallet(): Boolean =
    !hasRoute<AppDestination.Welcome>() &&
        !hasRoute<AppDestination.OnboardingSetup>() &&
        !hasRoute<AppDestination.WalletImport>()

private fun NavDestination.showsOnChainSync(): Boolean =
    hasRoute<AppDestination.Wallet>() || hasRoute<AppDestination.WalletTransactions>()

private fun StatementEntry.detail(): AppDestination {
    val payout = payout
    val sendId = sendId
    return when {
        payout != null -> AppDestination.PayoutDetail(payout.id)
        sendId != null -> AppDestination.SendDetail(sendId)
        type == EntryType.SALE -> AppDestination.SaleDetail(id)
        else -> AppDestination.StatementDetail(id)
    }
}

private fun NavHostController.open(destination: AppDestination) = navigate(destination) { launchSingleTop = true }

private fun NavHostController.openTab(destination: AppDestination) =
    navigate(destination) {
        popUpTo(AppDestination.Charge) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

private fun NavHostController.replaceTopWith(destination: AppDestination) {
    val current = currentBackStackEntry?.destination?.id
    navigate(destination) {
        if (current != null) popUpTo(current) { inclusive = true }
    }
}

private fun NavHostController.replaceAllWith(destination: AppDestination) =
    navigate(destination) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
