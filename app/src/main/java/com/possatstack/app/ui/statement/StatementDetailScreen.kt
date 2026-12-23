package com.possatstack.app.ui.statement

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import com.possatstack.app.statement.StatementEntry
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.history.MovementKind

@Composable
fun StatementDetailScreen(viewModel: StatementDetailViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val entry = state.entry
    if (entry == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            if (state.isLoading) {
                CircularProgressIndicator(color = BitcoinOrange)
            } else {
                Text(text = stringResource(R.string.statement_missing), color = PosMuted)
            }
        }
        return
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PosCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = stringResource(entry.title()), fontSize = 14.sp, color = PosMuted)
                Text(text = entry.mainAmount(), fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                entry.secondAmount()?.let { Text(text = it, fontSize = 15.sp, color = PosMuted) }
            }
        }
        SelectionContainer { DetailRows(entry) }
        if (entry.movement?.conversion != null) {
            Text(
                text = stringResource(R.string.statement_cost_note),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = PosMuted,
            )
        }
    }
}

@Composable
private fun DetailRows(entry: StatementEntry) {
    PosCard {
        KeyValueRow(
            label = stringResource(R.string.sale_status),
            value = stringResource(entry.status.label() ?: R.string.statement_done),
        )
        KeyValueRow(stringResource(R.string.receipt_time), PosDateFormat.dateTime(entry.atEpochMs))
        entry.movement?.kind?.path()?.let { KeyValueRow(stringResource(R.string.sale_network), stringResource(it)) }
        entry.movement?.conversion?.let { ConversionRows(it) }
        entry.movement?.fee?.let { KeyValueRow(stringResource(R.string.statement_fee), amountText(it)) }
        entry.description?.let { KeyValueRow(stringResource(R.string.receipt_memo), it) }
        KeyValueRow(stringResource(R.string.sale_id), entry.id)
    }
}

@StringRes
private fun MovementKind.path(): Int? =
    when (this) {
        MovementKind.LIGHTNING_RECEIVED, MovementKind.LIGHTNING_SENT -> R.string.sale_lightning
        MovementKind.SPARK_RECEIVED, MovementKind.SPARK_SENT -> R.string.statement_spark
        MovementKind.ONCHAIN_RECEIVED, MovementKind.ONCHAIN_SENT -> R.string.statement_onchain
        MovementKind.CONVERSION,
        MovementKind.CONVERSION_RETURNED,
        MovementKind.PAYOUT,
        MovementKind.OTHER,
        -> null
    }
