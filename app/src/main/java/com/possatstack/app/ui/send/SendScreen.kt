package com.possatstack.app.ui.send

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.scanqrcode.ScanQRCodeScreen
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.security.openScreenLockSettings
import com.possatstack.app.ui.security.rememberDeviceUnlock
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.FiatFormatter
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.rate.FiatAmount
import kotlinx.coroutines.delay

private val COMPACT_HEIGHT = 520.dp
private val COMPACT_FIXED_HEIGHT = 230.dp
private const val ONE_SECOND_MS = 1_000L

@Composable
fun SendScreen(
    onStarted: (sendId: String) -> Unit,
    viewModel: SendViewModel = hiltViewModel(),
    scanner: @Composable (onResult: (String) -> Unit) -> Unit = { ScanQRCodeScreen(onResult = it) },
    unlock: DeviceUnlock =
        rememberDeviceUnlock(
            title = stringResource(R.string.send_title),
            description = stringResource(R.string.send_unlock_description),
            onUnlocked = { viewModel.confirm(onStarted) },
        ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val problem = state.problem
    val review = state.review

    BackHandler(enabled = state.step != SendStep.READ || problem != null, onBack = viewModel::back)

    when {
        problem != null -> ProblemContent(problem, onBack = viewModel::dismissProblem)
        state.step == SendStep.AMOUNT ->
            AmountContent(
                state = state,
                onDigit = viewModel::appendDigit,
                onClear = viewModel::clearAmount,
                onBackspace = viewModel::backspace,
                onContinue = viewModel::continueWithAmount,
                onSendEverything = viewModel::sendEverything,
            )
        state.step == SendStep.REVIEW && review != null -> ReviewContent(state, review, unlock)
        state.isWorking ->
            Box(modifier = Modifier.fillMaxSize().background(Color.White), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BitcoinOrange)
            }
        else -> ReadContent(state, viewModel::onRead, scanner)
    }
}

@Composable
private fun ReadContent(
    state: SendViewModel.State,
    onRead: (String) -> Unit,
    scanner: @Composable (onResult: (String) -> Unit) -> Unit,
) {
    val limit = state.refundLimit
    val limitSats = state.refundLimitSats
    Column(modifier = Modifier.fillMaxSize()) {
        InfoBanner(
            text =
                if (limit != null && limitSats != null) {
                    stringResource(R.string.refund_read_hint, fiatText(limit), satsText(limitSats))
                } else {
                    stringResource(R.string.send_read_hint)
                },
            modifier = Modifier.padding(12.dp),
        )
        Box(modifier = Modifier.weight(1f)) { scanner(onRead) }
    }
}

@Composable
private fun ProblemContent(
    problem: SendProblem,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        MessageState(
            icon = Icons.Default.ErrorOutline,
            title = stringResource(problem.title()),
            message = stringResource(problem.message()),
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        )
        PrimaryButton(label = stringResource(R.string.back), onClick = onBack)
    }
}

@Composable
private fun AmountContent(
    state: SendViewModel.State,
    onDigit: (Int) -> Unit,
    onClear: () -> Unit,
    onBackspace: () -> Unit,
    onContinue: () -> Unit,
    onSendEverything: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.White)) {
        val isCompact = maxHeight < COMPACT_HEIGHT
        val keyHeight = if (isCompact) ((maxHeight - COMPACT_FIXED_HEIGHT) / 4).coerceIn(40.dp, 56.dp) else 56.dp
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            PosCard {
                KeyValueRow(
                    label = stringResource(if (state.isRefund) R.string.refund_available else R.string.balance_title),
                    value =
                        if (state.isRefund) {
                            fiatText(state.refundLimit)
                        } else {
                            state.balanceSats?.let { satsText(it) } ?: stringResource(R.string.value_unavailable)
                        },
                )
            }
            AmountDisplay(
                text =
                    if (state.isEntryInSats) {
                        satsText(state.entry)
                    } else {
                        FiatFormatter.format(FiatAmount(state.entry, state.currency))
                    },
                caption = amountCaption(state),
                maxFontSize = if (isCompact) 36.sp else 52.sp,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
            if (!state.isRefund) {
                TextButton(
                    onClick = onSendEverything,
                    enabled = !state.isWorking && (state.balanceSats ?: 0) > 0,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(text = stringResource(R.string.send_everything), color = PosMuted)
                }
            }
            Keypad(
                keyHeight = keyHeight,
                showEditKeys = state.entry > 0,
                onDigit = onDigit,
                onClear = onClear,
                onBackspace = onBackspace,
            )
            Spacer(Modifier.height(if (isCompact) 4.dp else 12.dp))
            PrimaryButton(
                label = stringResource(R.string.send_continue),
                onClick = onContinue,
                enabled = state.canContinue,
                isLoading = state.isWorking,
            )
        }
    }
}

@Composable
private fun amountCaption(state: SendViewModel.State): String {
    val sats = state.entrySats
    return when {
        state.entry == 0L -> stringResource(R.string.send_enter_amount)
        state.isEntryInSats -> stringResource(R.string.send_entry_in_sats)
        sats != null -> stringResource(R.string.approximately, satsText(sats))
        else -> ""
    }
}

@Composable
private fun ReviewContent(
    state: SendViewModel.State,
    review: SendReview,
    unlock: DeviceUnlock,
) {
    val context = LocalContext.current
    val quote = review.quote
    var isSecured by remember(unlock) { mutableStateOf(unlock.isSecured) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val remainingMs = quote.expiresAtEpochMs - now
    val isExpired = remainingMs <= 0

    val warning =
        when {
            review.missingSats > 0 -> stringResource(R.string.send_missing_funds, satsText(review.missingSats))
            isExpired -> stringResource(R.string.send_problem_expired_message)
            !isSecured -> stringResource(R.string.send_needs_lock)
            else -> null
        }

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
            ReviewAmount(state, review)
            if (warning != null) InfoBanner(text = warning, isWarning = true)
            PosCard {
                review.recipient?.let { KeyValueRow(stringResource(R.string.send_recipient), it) }
                review.domain?.takeIf { it != review.recipient }
                    ?.let { KeyValueRow(stringResource(R.string.send_domain), it) }
                review.description?.let { KeyValueRow(stringResource(R.string.receipt_memo), it) }
                KeyValueRow(stringResource(R.string.send_fee), amountWithSats(review.feeFiat, quote.feeSats))
                KeyValueRow(stringResource(R.string.send_total), amountWithSats(review.totalFiat, quote.totalSats))
                quote.dollars?.let { KeyValueRow(stringResource(R.string.send_from_dollars), dollarText(it)) }
                if (review.missingSats == 0L) {
                    val left = review.dollarsAfter?.let { dollarText(it) } ?: satsText(review.balanceAfterSats)
                    KeyValueRow(stringResource(R.string.send_balance_after), left)
                }
                if (!isExpired) {
                    KeyValueRow(stringResource(R.string.send_expires), PosDateFormat.countdown(remainingMs))
                }
            }
            if (warning == null) InfoBanner(stringResource(R.string.send_final_warning))
        }
        Spacer(Modifier.height(12.dp))
        if (isSecured) {
            PrimaryButton(
                label = stringResource(R.string.send_amount, reviewAmountText(review)),
                onClick = { if (unlock.isSecured) unlock.request() else isSecured = false },
                enabled = state.canSend && !isExpired,
                isLoading = state.isWorking,
            )
        } else {
            PrimaryButton(
                label = stringResource(R.string.send_open_lock_settings),
                onClick = { openScreenLockSettings(context) },
            )
        }
    }
}

@Composable
private fun ReviewAmount(
    state: SendViewModel.State,
    review: SendReview,
) {
    PosCard {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(if (state.isRefund) R.string.refund_review else R.string.send_review),
                fontSize = 14.sp,
                color = PosMuted,
            )
            Text(text = reviewAmountText(review), fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (review.amountFiat != null) {
                Text(text = satsText(review.quote.amountSats), fontSize = 15.sp, color = PosMuted)
            }
        }
    }
}

@Composable
private fun reviewAmountText(review: SendReview): String =
    review.amountFiat?.let { fiatText(it) } ?: satsText(review.quote.amountSats)

@Composable
internal fun amountWithSats(
    amount: FiatAmount?,
    sats: Long,
): String {
    if (amount == null) return satsText(sats)
    val isBelowOneCent = amount.minorUnits == 0L && sats > 0
    val value =
        if (isBelowOneCent) {
            stringResource(R.string.statement_less_than, fiatText(amount.copy(minorUnits = 1L)))
        } else {
            fiatText(amount)
        }
    return "$value (${satsText(sats)})"
}
