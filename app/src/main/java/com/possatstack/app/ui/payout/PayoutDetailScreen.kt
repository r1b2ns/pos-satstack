package com.possatstack.app.ui.payout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.ui.theme.PosWarning
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.dollar.DollarAmount
import com.possatstack.app.wallet.payout.PayoutRecord
import com.possatstack.app.wallet.payout.PayoutSource
import com.possatstack.app.wallet.payout.PayoutStatus

@Composable
fun PayoutDetailScreen(
    onDone: () -> Unit,
    viewModel: PayoutDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val record = state.record
    if (record == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            if (state.isLoading) {
                CircularProgressIndicator(color = BitcoinOrange)
            } else {
                Text(text = stringResource(R.string.payout_missing), color = PosMuted)
            }
        }
        return
    }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusHeader(record)
            SelectionContainer { PayoutRows(record) }
        }
        PrimaryButton(label = stringResource(R.string.done), onClick = onDone)
    }
}

@Composable
private fun StatusHeader(record: PayoutRecord) {
    val status = record.status
    val (icon, tint) =
        when (status) {
            PayoutStatus.DELIVERED -> Icons.Default.CheckCircle to PosSuccess
            PayoutStatus.FAILED, PayoutStatus.REFUNDED -> Icons.Default.ErrorOutline to PosInk
            else -> Icons.Default.Schedule to PosWarning
        }
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.padding(top = 16.dp).size(72.dp),
    )
    Text(
        text = stringResource(status.label()),
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        color = PosInk,
        textAlign = TextAlign.Center,
    )
    val message = if (status == PayoutStatus.FAILED) record.failure.message() else status.message()
    if (message != null) {
        Text(
            text = stringResource(message),
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = PosMuted,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PayoutRows(record: PayoutRecord) {
    val isUndone = record.status == PayoutStatus.FAILED || record.status == PayoutStatus.REFUNDED
    PosCard {
        if (!isUndone) {
            KeyValueRow(stringResource(R.string.payout_arrives), assetText(record.receives, record.asset))
        }
        KeyValueRow(
            label = stringResource(if (isUndone) R.string.payout_amount else R.string.payout_leaves),
            value =
                when (record.source) {
                    PayoutSource.DOLLARS -> dollarText(DollarAmount(record.amountIn))
                    PayoutSource.BITCOIN -> satsText(record.amountIn)
                },
        )
        KeyValueRow(stringResource(R.string.payout_network), record.network.label)
        KeyValueRow(stringResource(R.string.payout_address), record.address)
        KeyValueRow(stringResource(R.string.receipt_time), PosDateFormat.dateTime(record.createdAtEpochMs))
        if (record.isAutomatic) {
            KeyValueRow(stringResource(R.string.payout_origin), stringResource(R.string.payout_origin_automatic))
        }
        record.transaction?.let { KeyValueRow(stringResource(R.string.payout_transaction), it) }
        KeyValueRow(stringResource(R.string.payout_reference), record.reference)
    }
}
