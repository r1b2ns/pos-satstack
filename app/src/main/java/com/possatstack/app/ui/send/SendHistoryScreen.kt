package com.possatstack.app.ui.send

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.ui.components.StatusTag
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.send.SendRecord

@Composable
fun SendHistoryScreen(
    onOpen: (sendId: String) -> Unit,
    viewModel: SendHistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.records.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            if (state.isLoading) {
                CircularProgressIndicator(color = BitcoinOrange)
            } else {
                Text(
                    text = stringResource(R.string.sends_empty),
                    fontSize = 15.sp,
                    color = PosMuted,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
    ) {
        items(state.records, key = { it.id }) { record ->
            SendRow(record = record, onClick = { onOpen(record.id) })
            HorizontalDivider(color = PosLine)
        }
    }
}

@Composable
private fun SendRow(
    record: SendRecord,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = sendLabel(record),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = PosInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = PosDateFormat.dateTime(record.createdAtEpochMs), fontSize = 13.sp, color = PosMuted)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = record.fiatAmount?.let { fiatText(it) } ?: satsText(record.amountSats),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = PosInk,
            )
            StatusTag(sendStatusText(record.status), sendStatusTone(record.status))
        }
    }
}
