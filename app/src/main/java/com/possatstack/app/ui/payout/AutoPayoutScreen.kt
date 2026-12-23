package com.possatstack.app.ui.payout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.RadioOption
import com.possatstack.app.ui.components.RadioOptionGroup
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.wholeDollarText
import com.possatstack.app.ui.security.DeviceUnlock
import com.possatstack.app.ui.security.UnlockButton
import com.possatstack.app.ui.security.rememberDeviceUnlock
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.wallet.payout.AutoPayoutPause
import com.possatstack.app.wallet.payout.AutoPayoutRule

@Composable
fun AutoPayoutScreen(
    onWithdraw: () -> Unit,
    viewModel: AutoPayoutViewModel = hiltViewModel(),
    unlock: DeviceUnlock =
        rememberDeviceUnlock(
            title = stringResource(R.string.auto_payout_title),
            description = stringResource(R.string.auto_payout_unlock_description),
            onUnlocked = viewModel::turnOn,
        ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val rule = state.rule
    when {
        state.isLoading ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = BitcoinOrange)
            }
        rule != null -> OnContent(state, rule, viewModel::turnOff)
        state.destinations.isEmpty() -> NoDestinationContent(state.hasFailed, onWithdraw)
        else -> OffContent(state, viewModel, unlock)
    }
}

@Composable
private fun Page(
    hasFailed: Boolean,
    buttons: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (hasFailed) InfoBanner(text = stringResource(R.string.dollar_problem_not_changed), isWarning = true)
            content()
        }
        Spacer(Modifier.height(12.dp))
        buttons()
    }
}

@Composable
private fun NoDestinationContent(
    hasFailed: Boolean,
    onWithdraw: () -> Unit,
) {
    Page(
        hasFailed = hasFailed,
        buttons = { PrimaryButton(label = stringResource(R.string.payout_title), onClick = onWithdraw) },
    ) {
        Explanation()
        InfoBanner(text = stringResource(R.string.auto_payout_needs_delivery))
    }
}

@Composable
private fun OffContent(
    state: AutoPayoutViewModel.State,
    viewModel: AutoPayoutViewModel,
    unlock: DeviceUnlock,
) {
    Page(
        hasFailed = state.hasFailed,
        buttons = {
            UnlockButton(
                label = stringResource(R.string.auto_payout_turn_on),
                enabled = state.canTurnOn,
                isLoading = state.isWorking,
                unlock = unlock,
            )
        },
    ) {
        InfoBanner(text = stringResource(R.string.auto_payout_warning), isWarning = true)
        Text(
            text = stringResource(R.string.auto_payout_threshold),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = PosInk,
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AutoPayoutViewModel.THRESHOLDS.forEach { threshold ->
                FilterChip(
                    selected = threshold == state.threshold,
                    onClick = { viewModel.chooseThreshold(threshold) },
                    label = { Text(text = wholeDollarText(threshold), fontSize = 15.sp, maxLines = 1) },
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BitcoinOrange.copy(alpha = 0.16f),
                            selectedLabelColor = PosInk,
                        ),
                )
            }
        }
        Text(
            text = stringResource(R.string.auto_payout_destination),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = PosInk,
        )
        RadioOptionGroup(
            options =
                state.destinations.map {
                    RadioOption(value = it, title = "${it.asset.name} · ${it.network.label}", subtitle = it.address)
                },
            selected = state.destination,
            onSelect = viewModel::chooseDestination,
        )
        Explanation()
    }
}

@Composable
private fun OnContent(
    state: AutoPayoutViewModel.State,
    rule: AutoPayoutRule,
    onTurnOff: () -> Unit,
) {
    Page(
        hasFailed = state.hasFailed,
        buttons = {
            SecondaryButton(
                label = stringResource(R.string.dollar_turn_off),
                onClick = onTurnOff,
            )
        },
    ) {
        when {
            state.pause != null -> InfoBanner(text = stringResource(state.pause.message()), isWarning = true)
            state.isCostTooHigh -> InfoBanner(text = stringResource(R.string.auto_payout_cost_high), isWarning = true)
            else -> InfoBanner(text = stringResource(R.string.auto_payout_is_on))
        }
        PosCard {
            KeyValueRow(stringResource(R.string.auto_payout_threshold), dollarText(rule.threshold))
            KeyValueRow(stringResource(R.string.payout_network), "${rule.asset.name} · ${rule.network.label}")
            KeyValueRow(stringResource(R.string.payout_address), rule.address)
        }
        Text(
            text = stringResource(R.string.auto_payout_change),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = PosMuted,
        )
    }
}

@Composable
private fun Explanation() {
    Text(
        text = stringResource(R.string.auto_payout_explanation),
        fontSize = 15.sp,
        lineHeight = 22.sp,
        color = PosMuted,
    )
}

private fun AutoPayoutPause.message(): Int =
    when (this) {
        AutoPayoutPause.NOT_CONFIRMED -> R.string.auto_payout_paused_unconfirmed
        AutoPayoutPause.RETURNED -> R.string.auto_payout_paused_returned
        AutoPayoutPause.FAILING -> R.string.auto_payout_paused_failing
    }
