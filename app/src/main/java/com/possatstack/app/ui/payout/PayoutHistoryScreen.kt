package com.possatstack.app.ui.payout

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
import androidx.compose.material3.HorizontalDivider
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.possatstack.app.R
import com.possatstack.app.ui.components.StatusTag
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.payout.PayoutCoordinator
import com.possatstack.app.wallet.payout.PayoutRecord
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class PayoutHistoryViewModel
    @Inject
    constructor(payouts: PayoutCoordinator) : ViewModel() {
        val records: StateFlow<List<PayoutRecord>> = payouts.records

        init {
            viewModelScope.launch { runCatching { payouts.history() } }
        }
    }

@Composable
fun PayoutHistoryScreen(
    onOpen: (payoutId: String) -> Unit,
    viewModel: PayoutHistoryViewModel = hiltViewModel(),
) {
    val records by viewModel.records.collectAsStateWithLifecycle()
    if (records.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(text = stringResource(R.string.payouts_empty), fontSize = 15.sp, color = PosMuted)
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
    ) {
        items(records.sortedByDescending { it.createdAtEpochMs }, key = { it.id }) { record ->
            PayoutRow(record, onClick = { onOpen(record.id) })
            HorizontalDivider(color = PosLine)
        }
    }
}

@Composable
private fun PayoutRow(
    record: PayoutRecord,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "${record.asset.name} · ${record.network.label}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = PosInk,
            )
            Text(text = PosDateFormat.dateTime(record.createdAtEpochMs), fontSize = 13.sp, color = PosMuted)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = dollarText(record.receives),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = PosInk,
            )
            StatusTag(stringResource(record.status.label()), record.status.tone())
        }
    }
}
