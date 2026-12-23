package com.possatstack.app.ui.sales

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.sales.LightningBalance
import com.possatstack.app.sales.Sale
import com.possatstack.app.sales.SaleStatus
import com.possatstack.app.sales.SalesDay
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.SectionTitle
import com.possatstack.app.ui.components.dollarText
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.ui.theme.PosNeutralContainer
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.ui.theme.PosSuccessContainer
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.dollar.DollarAmount

@Composable
fun SalesScreen(
    onOpenSale: (saleId: String) -> Unit,
    onSend: () -> Unit,
    viewModel: SalesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    val day = state.day
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
    ) {
        if (state.isUnavailable) {
            item {
                InfoBanner(
                    text = stringResource(R.string.sales_unavailable),
                    isWarning = true,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
        if (state.isDollarFailing) {
            item {
                InfoBanner(
                    text = stringResource(R.string.dollar_failing),
                    isWarning = true,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
            }
        }
        item { BalanceCard(state.balance, onSend) }
        item { DaySummary(day) }
        item { SectionTitle(stringResource(R.string.sales_list_title)) }
        if (day != null && day.sales.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.sales_empty),
                    fontSize = 15.sp,
                    color = PosMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                )
            }
        }
        items(day?.sales.orEmpty(), key = { it.id }) { sale ->
            SaleRow(sale = sale, onClick = { onOpenSale(sale.id) })
            HorizontalDivider(color = PosLine)
        }
    }
}

@Composable
private fun BalanceCard(
    balance: LightningBalance?,
    onSend: () -> Unit,
) {
    PosCard {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(text = stringResource(R.string.balance_title), fontSize = 14.sp, color = PosMuted)
            Text(text = fiatText(balance?.fiat), fontSize = 36.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (balance != null) {
                Text(text = balanceParts(balance), fontSize = 14.sp, color = PosMuted)
            }
            if (balance != null && !balance.isEmpty) {
                SecondaryButton(
                    label = stringResource(R.string.send_title),
                    onClick = onSend,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun balanceParts(balance: LightningBalance): String {
    val dollars = balance.dollars?.takeIf { it > DollarAmount.ZERO }
    return if (dollars == null) {
        stringResource(R.string.balance_kept_in_bitcoin, satsText(balance.sats))
    } else {
        stringResource(R.string.balance_in_dollar_and_bitcoin, dollarText(dollars), satsText(balance.sats))
    }
}

@Composable
private fun DaySummary(day: SalesDay?) {
    Row(
        modifier = Modifier.padding(top = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SummaryCard(stringResource(R.string.today), fiatText(day?.total), Modifier.weight(1f))
        SummaryCard(
            label = stringResource(R.string.tab_sales),
            value = day?.paidCount?.toString() ?: stringResource(R.string.value_unavailable),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SummaryCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    PosCard(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(text = label, fontSize = 13.sp, color = PosMuted)
            Text(text = value, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun SaleRow(
    sale: Sale,
    onClick: () -> Unit,
) {
    val isPaid = sale.status == SaleStatus.PAID
    val time = PosDateFormat.time(sale.atEpochMs)
    val kind =
        stringResource(
            when {
                !isPaid -> R.string.sale_expired
                sale.refund == null -> R.string.sale_lightning
                sale.refund.isFull -> R.string.sale_refunded
                else -> R.string.sale_partly_refunded
            },
        )
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .background(if (isPaid) PosSuccessContainer else PosNeutralContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isPaid) Icons.Default.Bolt else Icons.Default.TimerOff,
                contentDescription = null,
                tint = if (isPaid) PosSuccess else PosMuted,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sale.memo ?: stringResource(R.string.sale_title),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = PosInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = "$time · $kind", fontSize = 13.sp, color = PosMuted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = saleFiatText(sale),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isPaid) Color.Unspecified else PosMuted,
                textDecoration = if (isPaid) null else TextDecoration.LineThrough,
            )
            Text(text = satsText(sale.amountSats), fontSize = 13.sp, color = PosMuted)
        }
    }
}

@Composable
fun saleFiatText(sale: Sale): String {
    val amount = fiatText(sale.fiatAmount)
    return if (sale.isFiatEstimated && sale.fiatAmount != null) {
        stringResource(R.string.approximately, amount)
    } else {
        amount
    }
}
