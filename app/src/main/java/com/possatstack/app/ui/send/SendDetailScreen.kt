package com.possatstack.app.ui.send

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.rateText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.ui.theme.PosWarning
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.lightning.SendStatus
import com.possatstack.app.wallet.send.SendRecord

@Composable
fun SendDetailScreen(
    onDone: () -> Unit,
    onRetry: (sendId: String) -> Unit,
    viewModel: SendDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val record = state.record
    if (record == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            if (state.isLoading) {
                CircularProgressIndicator(color = BitcoinOrange)
            } else {
                Text(text = stringResource(R.string.send_missing), color = PosMuted)
            }
        }
        return
    }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StatusHeader(record, state.isSlow)
            SendRows(record)
        }
        if (record.status == SendStatus.FAILED && record.failure != null) {
            SecondaryButton(
                label = stringResource(R.string.try_again),
                onClick = { onRetry(record.id) },
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        PrimaryButton(label = stringResource(R.string.done), onClick = onDone)
    }
}

@Composable
private fun StatusHeader(
    record: SendRecord,
    isSlow: Boolean,
) {
    val isSending = record.status == SendStatus.PENDING && !isSlow
    Box(modifier = Modifier.padding(top = 16.dp).size(72.dp), contentAlignment = Alignment.Center) {
        when {
            isSending -> CircularProgressIndicator(color = BitcoinOrange, modifier = Modifier.size(56.dp))
            else ->
                Icon(
                    imageVector =
                        when (record.status) {
                            SendStatus.SENT -> Icons.Default.CheckCircle
                            SendStatus.PENDING -> Icons.Default.Schedule
                            SendStatus.FAILED -> Icons.Default.ErrorOutline
                        },
                    contentDescription = null,
                    tint =
                        when (record.status) {
                            SendStatus.SENT -> PosSuccess
                            SendStatus.PENDING -> PosWarning
                            SendStatus.FAILED -> PosInk
                        },
                    modifier = Modifier.size(72.dp),
                )
        }
    }
    Text(
        text = if (isSending) stringResource(R.string.send_status_sending) else sendStatusText(record.status),
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        color = PosInk,
        textAlign = TextAlign.Center,
    )
    val message =
        when (record.status) {
            SendStatus.PENDING -> stringResource(if (isSlow) R.string.send_pending_message else R.string.send_stay_hint)
            SendStatus.FAILED -> stringResource(record.failure.message())
            SendStatus.SENT -> null
        }
    if (message != null) {
        Text(text = message, fontSize = 15.sp, lineHeight = 22.sp, color = PosMuted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun SendRows(record: SendRecord) {
    PosCard {
        KeyValueRow(stringResource(R.string.receipt_amount), amountWithSats(record.fiatAmount, record.amountSats))
        if (record.status != SendStatus.FAILED) {
            KeyValueRow(stringResource(R.string.send_fee), satsText(record.feeSats))
            KeyValueRow(stringResource(R.string.send_total), satsText(record.totalSats))
        }
        record.dollars?.let { KeyValueRow(stringResource(R.string.send_from_dollars), dollarText(it)) }
        KeyValueRow(stringResource(R.string.receipt_time), PosDateFormat.dateTime(record.createdAtEpochMs))
        record.recipient?.let { KeyValueRow(stringResource(R.string.send_recipient), it) }
        record.description?.let { KeyValueRow(stringResource(R.string.receipt_memo), it) }
        record.rate?.let { KeyValueRow(stringResource(R.string.receipt_rate), rateText(it)) }
        record.refundOf?.let { KeyValueRow(stringResource(R.string.refund_of_sale), it) }
        KeyValueRow(stringResource(R.string.sale_id), record.id)
    }
}
