package com.possatstack.app.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.BuildConfig
import com.possatstack.app.R
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.TagTone
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.ui.theme.PosWarning
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.lightning.LightningEngineState
import com.possatstack.app.wallet.lightning.LightningUnavailableReason

@Composable
fun LightningEngineScreen(viewModel: SettingsViewModel = hiltViewModel()) {
    val state by viewModel.engineState.collectAsStateWithLifecycle()
    val lastSynced by viewModel.lastSyncedAtEpochMs.collectAsStateWithLifecycle()
    val isMainnet = BuildConfig.LIGHTNING_NETWORK == "mainnet"

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PosCard {
            KeyValueRow(stringResource(R.string.engine_kind), stringResource(R.string.engine_embedded))
            KeyValueRow(stringResource(R.string.engine_technology), "Breez SDK · Spark")
            KeyValueRow(
                label = stringResource(R.string.engine_state),
                value = engineStateText(state),
                valueColor =
                    when (engineStateTone(state)) {
                        TagTone.SUCCESS -> PosSuccess
                        TagTone.WARNING -> PosWarning
                        TagTone.NEUTRAL -> PosInk
                    },
            )
            KeyValueRow(
                label = stringResource(R.string.engine_network),
                value = stringResource(if (isMainnet) R.string.network_mainnet else R.string.network_regtest),
            )
            KeyValueRow(
                label = stringResource(R.string.engine_last_sync),
                value = lastSynced?.let { PosDateFormat.time(it) } ?: stringResource(R.string.value_unavailable),
            )
        }

        (state as? LightningEngineState.Unavailable)?.let {
            InfoBanner(text = stringResource(it.reason.message()), isWarning = true)
        }
        if (state is LightningEngineState.Unavailable || state is LightningEngineState.Stopped) {
            SecondaryButton(label = stringResource(R.string.engine_restart), onClick = viewModel::restartEngine)
        }
    }
}

@StringRes
private fun LightningUnavailableReason.message(): Int =
    when (this) {
        LightningUnavailableReason.NO_NETWORK -> R.string.problem_network_message
        LightningUnavailableReason.NO_WALLET -> R.string.problem_wallet_message
        LightningUnavailableReason.INVALID_API_KEY -> R.string.problem_key_message
        LightningUnavailableReason.NOT_STARTED -> R.string.problem_starting_message
        LightningUnavailableReason.SDK_ERROR -> R.string.problem_other_message
    }
