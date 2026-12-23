package com.possatstack.app.ui.payout

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.ui.components.AmountDisplay
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.Keypad
import com.possatstack.app.ui.components.MessageState
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.StatusTag
import com.possatstack.app.ui.components.TagTone
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.scanqrcode.ScanQRCodeScreen
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.security.openScreenLockSettings
import com.possatstack.app.ui.security.rememberDeviceUnlock
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.payout.PayoutAsset
import com.possatstack.app.wallet.payout.PayoutNetwork
import com.possatstack.app.wallet.payout.PayoutQuote
import com.possatstack.app.wallet.payout.PayoutRoute
import com.possatstack.app.wallet.payout.PayoutSource
import kotlinx.coroutines.delay
import java.util.Locale

private val COMPACT_HEIGHT = 520.dp
private val COMPACT_FIXED_HEIGHT = 230.dp
private const val ONE_SECOND_MS = 1_000L
private const val HIGH_COST_PERCENT = 3.0

@Composable
fun PayoutScreen(
    onStarted: (payoutId: String) -> Unit,
    viewModel: PayoutViewModel = hiltViewModel(),
    scanner: @Composable (onResult: (String) -> Unit) -> Unit = { ScanQRCodeScreen(onResult = it) },
    unlock: DeviceUnlock =
        rememberDeviceUnlock(
            title = stringResource(R.string.payout_title),
            description = stringResource(R.string.payout_unlock_description),
            onUnlocked = { viewModel.confirm(onStarted) },
        ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val problem = state.problem
    val quote = state.quote
    val route = state.route

    BackHandler(enabled = state.step != PayoutStep.ADDRESS || problem != null, onBack = viewModel::back)

    when {
        problem != null -> ProblemContent(problem, viewModel::dismissProblem)
        state.step == PayoutStep.ROUTE -> RouteContent(state, viewModel::choose)
        state.step == PayoutStep.AMOUNT && route != null -> AmountContent(state, route, viewModel)
        state.step == PayoutStep.REVIEW && quote != null ->
            ReviewContent(state, quote, unlock, viewModel::refreshQuote)
        state.isWorking ->
            Box(modifier = Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BitcoinOrange)
            }
        else ->
            Column(modifier = Modifier.fillMaxSize()) {
                InfoBanner(text = stringResource(R.string.payout_read_hint), modifier = Modifier.padding(12.dp))
                Box(modifier = Modifier.weight(1f)) { scanner(viewModel::onRead) }
            }
    }
}

@Composable
private fun ProblemContent(
    problem: PayoutProblem,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        MessageState(
            icon = Icons.Default.ErrorOutline,
            title = stringResource(R.string.payout_problem_title),
            message = stringResource(problem.message()),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        )
        PrimaryButton(label = stringResource(R.string.back), onClick = onBack)
    }
}

@Composable
private fun RouteContent(
    state: PayoutViewModel.State,
    onChoose: (PayoutRoute) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InfoBanner(text = stringResource(R.string.payout_route_warning), isWarning = true)
        PosCard {
            state.routes.forEachIndexed { index, route ->
                if (index > 0) HorizontalDivider(color = PosLine)
                RouteRow(route, onClick = { onChoose(route) })
            }
        }
    }
}

@Composable
private fun RouteRow(
    route: PayoutRoute,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = routeText(route), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PosInk)
            Text(
                text = stringResource(R.string.payout_minimum, dollarText(route.minimum)),
                fontSize = 13.sp,
                color = PosMuted,
            )
        }
        when {
            route.network == PayoutNetwork.TRON ->
                StatusTag(stringResource(R.string.payout_tag_expensive), TagTone.WARNING)
            route.network == PayoutNetwork.POLYGON && route.asset == PayoutAsset.USDT ->
                StatusTag(stringResource(R.string.payout_tag_suggested), TagTone.SUCCESS)
        }
    }
}

@Composable
private fun AmountContent(
    state: PayoutViewModel.State,
    route: PayoutRoute,
    viewModel: PayoutViewModel,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.White)) {
        val isCompact = maxHeight < COMPACT_HEIGHT
        val keyHeight = if (isCompact) ((maxHeight - COMPACT_FIXED_HEIGHT) / 4).coerceIn(40.dp, 56.dp) else 56.dp
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            PosCard {
                KeyValueRow(
                    label = routeText(route),
                    value =
                        stringResource(
                            R.string.payout_available,
                            dollarText(state.funds?.available ?: DollarAmount.ZERO),
                        ),
                )
            }
            AmountDisplay(
                text = dollarText(state.entry),
                caption =
                    when {
                        state.isAboveBalance -> stringResource(R.string.payout_above_balance)
                        state.isBelowMinimum || state.entryCents == 0L ->
                            stringResource(R.string.payout_minimum, dollarText(route.minimum))
                        else -> ""
                    },
                maxFontSize = if (isCompact) 36.sp else 52.sp,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            TextButton(
                onClick = viewModel::takeAll,
                enabled = state.canTakeAll,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(text = stringResource(R.string.payout_take_all), color = PosMuted)
            }
            Keypad(
                keyHeight = keyHeight,
                showEditKeys = state.entryCents > 0,
                onDigit = viewModel::appendDigit,
                onClear = viewModel::clearAmount,
                onBackspace = viewModel::backspace,
            )
            Spacer(Modifier.height(if (isCompact) 4.dp else 12.dp))
            PrimaryButton(
                label = stringResource(R.string.send_continue),
                onClick = viewModel::continueWithAmount,
                enabled = state.canContinue,
                isLoading = state.isWorking,
            )
        }
    }
}

@Composable
private fun ReviewContent(
    state: PayoutViewModel.State,
    quote: PayoutQuote,
    unlock: DeviceUnlock,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    var isSecured by remember(unlock) { mutableStateOf(unlock.isSecured) }
    var now by remember(quote) { mutableLongStateOf(System.currentTimeMillis()) }
    val remainingMs = quote.expiresAtEpochMs - now
    val isExpired = remainingMs <= 0

    LifecycleResumeEffect(unlock) {
        isSecured = unlock.isSecured
        onPauseOrDispose { }
    }
    LaunchedEffect(quote) {
        while (quote.expiresAtEpochMs > System.currentTimeMillis()) {
            now = System.currentTimeMillis()
            delay(ONE_SECOND_MS)
        }
        now = System.currentTimeMillis()
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ReceivesCard(state, quote)
            when {
                isExpired -> InfoBanner(stringResource(R.string.payout_problem_expired), isWarning = true)
                !isSecured -> InfoBanner(stringResource(R.string.payout_needs_lock), isWarning = true)
                quote.costPercent > HIGH_COST_PERCENT ->
                    InfoBanner(
                        stringResource(R.string.payout_high_cost, percentText(quote.costPercent)),
                        isWarning = true,
                    )
            }
            PosCard {
                KeyValueRow(stringResource(R.string.payout_network), quote.route.network.label)
                KeyValueRow(stringResource(R.string.payout_address), quote.address)
                KeyValueRow(stringResource(R.string.payout_leaves), leavesText(quote))
                KeyValueRow(
                    stringResource(R.string.payout_cost),
                    "${dollarText(quote.cost)} (${percentText(quote.costPercent)})",
                )
                if (!isExpired) KeyValueRow(stringResource(R.string.send_expires), PosDateFormat.countdown(remainingMs))
            }
            InfoBanner(stringResource(R.string.payout_final_warning))
        }
        Spacer(Modifier.height(12.dp))
        when {
            isExpired ->
                PrimaryButton(
                    label = stringResource(R.string.payout_refresh),
                    onClick = onRefresh,
                    isLoading = state.isWorking,
                )
            isSecured ->
                PrimaryButton(
                    label = stringResource(R.string.payout_confirm),
                    onClick = { if (unlock.isSecured) unlock.request() else isSecured = false },
                    enabled = !state.isWorking,
                    isLoading = state.isWorking,
                )
            else ->
                PrimaryButton(
                    label = stringResource(R.string.send_open_lock_settings),
                    onClick = { openScreenLockSettings(context) },
                )
        }
    }
}

@Composable
private fun ReceivesCard(
    state: PayoutViewModel.State,
    quote: PayoutQuote,
) {
    PosCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(text = stringResource(R.string.payout_arrives), fontSize = 14.sp, color = PosMuted)
            Text(
                text = stringResource(R.string.approximately, assetText(quote.receives, quote.route.asset)),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            state.receivesFiat?.let { Text(text = fiatText(it), fontSize = 15.sp, color = PosMuted) }
        }
    }
}

@Composable
private fun leavesText(quote: PayoutQuote): String =
    when (quote.source) {
        PayoutSource.DOLLARS -> dollarText(DollarAmount(quote.amountIn))
        PayoutSource.BITCOIN -> satsText(quote.amountIn)
    }

private fun percentText(percent: Double): String = String.format(Locale.getDefault(), "%.1f%%", percent)

internal fun routeText(route: PayoutRoute): String = "${route.asset.name} · ${route.network.label}"

@Composable
internal fun assetText(
    amount: DollarAmount,
    asset: PayoutAsset,
): String = "${dollarText(amount)} ${asset.name}"
