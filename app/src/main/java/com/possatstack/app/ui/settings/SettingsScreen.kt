package com.possatstack.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.possatstack.app.navigation.AppDestination
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.SectionTitle
import com.possatstack.app.ui.components.StatusTag
import com.possatstack.app.ui.components.TagTone
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.FiatFormatter
import com.possatstack.app.wallet.dollar.DollarState
import com.possatstack.app.wallet.lightning.LightningEngineState

@Composable
fun SettingsScreen(
    onNavigate: (AppDestination) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val isBackupConfirmed by viewModel.isBackupConfirmed.collectAsStateWithLifecycle()
    val engineState by viewModel.engineState.collectAsStateWithLifecycle()
    val dollarState by viewModel.dollarState.collectAsStateWithLifecycle()
    val comingSoon = stringResource(R.string.coming_soon)

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
    ) {
        SectionTitle(stringResource(R.string.settings_conversion))
        PosCard {
            SettingsRow(
                title = stringResource(R.string.settings_dollar),
                subtitle = stringResource(R.string.settings_dollar_subtitle),
                tag = dollarStateText(dollarState),
                tone = dollarStateTone(dollarState),
                onClick = { onNavigate(AppDestination.Dollar) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.payout_title),
                subtitle = stringResource(R.string.payout_subtitle),
                onClick = { onNavigate(AppDestination.Payout) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.auto_payout_title),
                subtitle = stringResource(R.string.auto_payout_subtitle),
                onClick = { onNavigate(AppDestination.AutoPayout) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.payouts_title),
                subtitle = stringResource(R.string.payouts_subtitle),
                onClick = { onNavigate(AppDestination.PayoutHistory) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.settings_fiat),
                subtitle = stringResource(R.string.settings_fiat_subtitle),
                tag = comingSoon,
            )
        }

        SectionTitle(stringResource(R.string.wallet))
        PosCard {
            SettingsRow(
                title = stringResource(R.string.recovery_phrase),
                subtitle = stringResource(R.string.recovery_phrase_subtitle),
                tag = stringResource(if (isBackupConfirmed) R.string.backup_done else R.string.backup_pending),
                tone = if (isBackupConfirmed) TagTone.SUCCESS else TagTone.WARNING,
                onClick = { onNavigate(AppDestination.SeedPhraseWarning) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.send_title),
                subtitle = stringResource(R.string.send_settings_subtitle),
                onClick = { onNavigate(AppDestination.Send()) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.sends_title),
                subtitle = stringResource(R.string.sends_subtitle),
                onClick = { onNavigate(AppDestination.SendHistory) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.lightning_engine),
                subtitle = stringResource(R.string.lightning_engine_subtitle),
                tag = engineStateText(engineState),
                tone = engineStateTone(engineState),
                onClick = { onNavigate(AppDestination.LightningEngine) },
            )
        }

        SectionTitle(stringResource(R.string.settings_store))
        PosCard {
            SettingsRow(
                title = stringResource(R.string.settings_store_name),
                subtitle =
                    profile?.let { "${it.name} · ${FiatFormatter.symbol(it.currency)}" }
                        ?: stringResource(R.string.value_unavailable),
                onClick = { onNavigate(AppDestination.StoreEdit) },
            )
            HorizontalDivider(color = PosLine)
            SettingsRow(
                title = stringResource(R.string.settings_cashier),
                subtitle = stringResource(R.string.settings_cashier_subtitle),
                tag = comingSoon,
            )
        }

        SectionTitle(stringResource(R.string.settings_advanced))
        PosCard {
            SettingsRow(
                title = stringResource(R.string.wallet_management),
                subtitle = stringResource(R.string.wallet_settings_subtitle),
                onClick = { onNavigate(AppDestination.Wallet) },
            )
        }
    }
}

@Composable
fun engineStateText(state: LightningEngineState): String =
    stringResource(
        when (state) {
            LightningEngineState.Ready -> R.string.engine_ready
            LightningEngineState.Starting -> R.string.engine_starting
            LightningEngineState.Stopped -> R.string.engine_stopped
            is LightningEngineState.Unavailable -> R.string.engine_unavailable
        },
    )

fun engineStateTone(state: LightningEngineState): TagTone =
    when (state) {
        LightningEngineState.Ready -> TagTone.SUCCESS
        LightningEngineState.Starting -> TagTone.NEUTRAL
        LightningEngineState.Stopped, is LightningEngineState.Unavailable -> TagTone.WARNING
    }

@Composable
private fun dollarStateText(state: DollarState): String =
    stringResource(
        when {
            state !is DollarState.Available -> R.string.engine_unavailable
            !state.isOn -> R.string.dollar_tag_off
            state.isFailing -> R.string.dollar_tag_failing
            else -> R.string.dollar_tag_on
        },
    )

private fun dollarStateTone(state: DollarState): TagTone =
    when {
        state !is DollarState.Available || !state.isOn -> TagTone.NEUTRAL
        state.isFailing -> TagTone.WARNING
        else -> TagTone.SUCCESS
    }

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    tag: String? = null,
    tone: TagTone = TagTone.NEUTRAL,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (onClick != null) PosInk else PosMuted,
            )
            Text(text = subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = PosMuted)
        }
        if (tag != null) StatusTag(tag, tone)
        if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = PosMuted,
            )
        }
    }
}
