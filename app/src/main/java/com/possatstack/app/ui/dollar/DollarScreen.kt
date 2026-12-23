package com.possatstack.app.ui.dollar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.security.openScreenLockSettings
import com.possatstack.app.ui.security.rememberDeviceUnlock
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.wallet.dollar.ActivationQuote
import com.possatstack.app.wallet.dollar.DeactivationQuote
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.dollar.DollarState

@Composable
fun DollarScreen(
    onBackup: () -> Unit,
    onWithdraw: () -> Unit,
    viewModel: DollarViewModel = hiltViewModel(),
    unlock: DeviceUnlock =
        rememberDeviceUnlock(
            title = stringResource(R.string.settings_dollar),
            description = stringResource(R.string.dollar_unlock_description),
            onUnlocked = viewModel::confirm,
        ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val deactivation = state.deactivation

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    BackHandler(enabled = deactivation != null, onBack = viewModel::keepOn)

    when (val status = state.status) {
        DollarState.Unavailable -> UnavailableContent(state.isLoading)
        is DollarState.Available ->
            when {
                !status.isOn -> OffContent(state, unlock, onBackup)
                deactivation != null -> TurnOffContent(state, deactivation, unlock, viewModel::keepOn)
                else -> OnContent(state, status.isFailing, onWithdraw, viewModel::askToTurnOff)
            }
    }
}

@Composable
private fun UnavailableContent(isLoading: Boolean) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        if (isLoading) {
            CircularProgressIndicator(color = BitcoinOrange)
        } else {
            InfoBanner(text = stringResource(R.string.dollar_unavailable), isWarning = true)
        }
    }
}

@Composable
private fun Page(
    problem: DollarProblem?,
    buttons: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (problem != null) InfoBanner(text = stringResource(problem.message()), isWarning = true)
            content()
        }
        Spacer(Modifier.height(12.dp))
        buttons()
    }
}

@Composable
private fun OffContent(
    state: DollarViewModel.State,
    unlock: DeviceUnlock,
    onBackup: () -> Unit,
) {
    Page(
        problem = state.problem,
        buttons = {
            if (state.isBackupConfirmed) {
                UnlockButton(
                    label = stringResource(R.string.dollar_turn_on),
                    enabled = state.canTurnOn,
                    isLoading = state.isWorking,
                    unlock = unlock,
                )
            } else {
                PrimaryButton(label = stringResource(R.string.dollar_backup_action), onClick = onBackup)
            }
        },
    ) {
        if (!state.isBackupConfirmed) {
            InfoBanner(text = stringResource(R.string.dollar_backup_needed), isWarning = true)
        }
        if (state.isBackupConfirmed && state.activation?.convertsNow == true) {
            InfoBanner(text = stringResource(R.string.dollar_converts_now), isWarning = true)
        }
        if (state.dollars > DollarAmount.ZERO) {
            InfoBanner(text = stringResource(R.string.dollar_left_behind, dollarText(state.dollars)))
        }
        Text(
            text = stringResource(R.string.dollar_intro_title),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = PosInk,
        )
        listOf(R.string.dollar_intro_what, R.string.dollar_intro_real, R.string.dollar_intro_risk).forEach {
            Text(text = stringResource(it), fontSize = 15.sp, lineHeight = 22.sp, color = PosMuted)
        }
        state.activation?.let { ActivationRows(state, it) }
    }
}

@Composable
private fun ActivationRows(
    state: DollarViewModel.State,
    quote: ActivationQuote,
) {
    PosCard {
        KeyValueRow(stringResource(R.string.dollar_in_bitcoin_now), satsText(quote.balanceSats))
        if (quote.convertsNow) {
            KeyValueRow(
                label = stringResource(R.string.dollar_becomes),
                value =
                    quote.receives?.let { stringResource(R.string.approximately, dollarText(it)) }
                        ?: stringResource(R.string.value_unavailable),
            )
        }
        MinimumRow(state)
        KeyValueRow(stringResource(R.string.dollar_cost), stringResource(R.string.dollar_cost_value))
    }
    if (!quote.convertsNow) InfoBanner(text = stringResource(R.string.dollar_converts_later))
}

@Composable
private fun MinimumRow(state: DollarViewModel.State) {
    val minimum = state.minimumFiat?.let { fiatText(it) } ?: satsText(state.minimumSats)
    KeyValueRow(stringResource(R.string.dollar_minimum), minimum)
}

@Composable
private fun OnContent(
    state: DollarViewModel.State,
    isFailing: Boolean,
    onWithdraw: () -> Unit,
    onTurnOff: () -> Unit,
) {
    Page(
        problem = state.problem,
        buttons = {
            if (state.dollars > DollarAmount.ZERO) {
                PrimaryButton(
                    label = stringResource(R.string.payout_title),
                    onClick = onWithdraw,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
            SecondaryButton(label = stringResource(R.string.dollar_turn_off), onClick = onTurnOff)
        },
    ) {
        if (isFailing) InfoBanner(text = stringResource(R.string.dollar_failing), isWarning = true)
        PosCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = stringResource(R.string.dollar_kept), fontSize = 14.sp, color = PosMuted)
                Text(text = dollarText(state.dollars), fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                state.dollarsFiat?.let { Text(text = fiatText(it), fontSize = 15.sp, color = PosMuted) }
            }
        }
        PosCard {
            KeyValueRow(stringResource(R.string.dollar_still_bitcoin), satsText(state.waitingSats))
            MinimumRow(state)
        }
        InfoBanner(
            text =
                stringResource(
                    if (state.isConverting && !isFailing) R.string.dollar_converting else R.string.dollar_small_sales,
                ),
        )
    }
}

@Composable
private fun TurnOffContent(
    state: DollarViewModel.State,
    quote: DeactivationQuote,
    unlock: DeviceUnlock,
    onKeep: () -> Unit,
) {
    Page(
        problem = state.problem,
        buttons = {
            SecondaryButton(
                label = stringResource(R.string.dollar_keep_on),
                onClick = onKeep,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            UnlockButton(
                label = stringResource(R.string.dollar_turn_off_confirm),
                enabled = !state.isWorking,
                isLoading = state.isWorking,
                unlock = unlock,
            )
        },
    ) {
        Text(
            text = stringResource(R.string.dollar_turn_off_title),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = PosInk,
        )
        Text(
            text =
                stringResource(
                    if (quote.leavesDollarsBehind) R.string.dollar_turn_off_small else R.string.dollar_turn_off_message,
                ),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = PosMuted,
        )
        PosCard {
            KeyValueRow(stringResource(R.string.dollar_kept), dollarText(quote.balance))
            quote.receivesSats?.let {
                KeyValueRow(
                    stringResource(R.string.dollar_becomes),
                    stringResource(R.string.approximately, satsText(it)),
                )
            }
        }
    }
}

@Composable
private fun UnlockButton(
    label: String,
    enabled: Boolean,
    isLoading: Boolean,
    unlock: DeviceUnlock,
) {
    val context = LocalContext.current
    var isSecured by remember(unlock) { mutableStateOf(unlock.isSecured) }
    LifecycleResumeEffect(unlock) {
        isSecured = unlock.isSecured
        onPauseOrDispose { }
    }
    if (isSecured) {
        PrimaryButton(
            label = label,
            onClick = { if (unlock.isSecured) unlock.request() else isSecured = false },
            enabled = enabled,
            isLoading = isLoading,
        )
    } else {
        InfoBanner(
            text = stringResource(R.string.dollar_needs_lock),
            isWarning = true,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        PrimaryButton(
            label = stringResource(R.string.send_open_lock_settings),
            onClick = { openScreenLockSettings(context) },
        )
    }
}

private fun DollarProblem.message(): Int =
    when (this) {
        DollarProblem.OFFLINE -> R.string.dollar_problem_offline
        DollarProblem.SEND_IN_PROGRESS -> R.string.dollar_problem_send
        DollarProblem.NOT_CHANGED -> R.string.dollar_problem_not_changed
    }
