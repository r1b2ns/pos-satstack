package com.possatstack.app.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import com.possatstack.app.R
import com.possatstack.app.ui.theme.LightPrimaryContainer
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosMuted

enum class MainTab(
    val destination: AppDestination,
    val icon: ImageVector,
    @StringRes val label: Int,
) {
    CHARGE(AppDestination.Charge, Icons.Default.Dialpad, R.string.charge),
    SALES(AppDestination.Sales, Icons.AutoMirrored.Filled.ReceiptLong, R.string.tab_sales),
    STATEMENT(AppDestination.Statement, Icons.Default.SwapVert, R.string.tab_statement),
    SETTINGS(AppDestination.Settings, Icons.Default.Settings, R.string.settings),
}

data class ScreenChrome(
    @StringRes val title: Int?,
    val hasTopBar: Boolean = true,
    val tab: MainTab? = null,
)

fun screenChrome(destination: NavDestination?): ScreenChrome =
    when {
        destination == null -> ScreenChrome(title = null, hasTopBar = false)
        destination.hasRoute<AppDestination.Welcome>() -> ScreenChrome(title = null, hasTopBar = false)
        destination.hasRoute<AppDestination.ChargePaid>() -> ScreenChrome(title = null, hasTopBar = false)
        destination.hasRoute<AppDestination.Charge>() -> ScreenChrome(title = null, tab = MainTab.CHARGE)
        destination.hasRoute<AppDestination.Sales>() -> ScreenChrome(R.string.sales_title, tab = MainTab.SALES)
        destination.hasRoute<AppDestination.Statement>() ->
            ScreenChrome(R.string.tab_statement, tab = MainTab.STATEMENT)
        destination.hasRoute<AppDestination.Settings>() -> ScreenChrome(R.string.settings, tab = MainTab.SETTINGS)
        destination.hasRoute<AppDestination.StatementDetail>() -> ScreenChrome(R.string.statement_detail_title)
        destination.hasRoute<AppDestination.ChargeDetails>() -> ScreenChrome(R.string.payment_title)
        destination.hasRoute<AppDestination.SaleDetail>() -> ScreenChrome(R.string.sale_title)
        destination.hasRoute<AppDestination.Send>() -> ScreenChrome(R.string.send_title)
        destination.hasRoute<AppDestination.SendDetail>() -> ScreenChrome(R.string.send_detail_title)
        destination.hasRoute<AppDestination.SendHistory>() -> ScreenChrome(R.string.sends_title)
        destination.hasRoute<AppDestination.Dollar>() -> ScreenChrome(R.string.settings_dollar)
        destination.hasRoute<AppDestination.Payout>() -> ScreenChrome(R.string.payout_title)
        destination.hasRoute<AppDestination.PayoutDetail>() -> ScreenChrome(R.string.payout_title)
        destination.hasRoute<AppDestination.PayoutHistory>() -> ScreenChrome(R.string.payouts_title)
        destination.hasRoute<AppDestination.AutoPayout>() -> ScreenChrome(R.string.auto_payout_title)
        destination.hasRoute<AppDestination.StoreSetup>() -> ScreenChrome(R.string.your_store)
        destination.hasRoute<AppDestination.StoreEdit>() -> ScreenChrome(R.string.your_store)
        destination.hasRoute<AppDestination.LightningEngine>() -> ScreenChrome(R.string.lightning_engine)
        destination.hasRoute<AppDestination.SeedPhraseWarning>() -> ScreenChrome(R.string.recovery_phrase)
        destination.hasRoute<AppDestination.WalletSeedPhrase>() -> ScreenChrome(R.string.recovery_phrase)
        destination.hasRoute<AppDestination.Wallet>() -> ScreenChrome(R.string.wallet_management)
        else -> ScreenChrome(title = null)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosTopBar(
    title: String,
    canNavigateBack: Boolean,
    onBack: () -> Unit,
) {
    CenterAlignedTopAppBar(
        title = {
            Text(text = title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        navigationIcon = {
            if (canNavigateBack) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                    )
                }
            }
        },
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.White),
    )
}

@Composable
fun PosBottomBar(
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
) {
    NavigationBar(containerColor = Color.White) {
        MainTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { Icon(imageVector = tab.icon, contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
                colors =
                    NavigationBarItemDefaults.colors(
                        selectedIconColor = PosInk,
                        selectedTextColor = PosInk,
                        indicatorColor = LightPrimaryContainer,
                        unselectedIconColor = PosMuted,
                        unselectedTextColor = PosMuted,
                    ),
            )
        }
    }
}
