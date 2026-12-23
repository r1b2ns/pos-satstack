package com.possatstack.app.ui.sales

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import com.possatstack.app.sales.Sale
import com.possatstack.app.sales.SaleStatus
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.rateText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.statement.ConversionRows
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.ui.theme.PosWarning
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.wallet.lightning.KeptIn

@Composable
fun SaleDetailScreen(
    onRefund: (saleId: String) -> Unit,
    viewModel: SaleDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sale = state.sale
    if (sale == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            if (state.isLoading) {
                CircularProgressIndicator(color = BitcoinOrange)
            } else {
                Text(text = stringResource(R.string.sale_missing), color = PosMuted)
            }
        }
        return
    }
    SaleDetailContent(sale, onRefund = { onRefund(sale.id) })
}

@Composable
private fun SaleDetailContent(
    sale: Sale,
    onRefund: () -> Unit,
) {
    val isPaid = sale.status == SaleStatus.PAID
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PosCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(if (isPaid) R.string.sale_received else R.string.sale_unpaid),
                    fontSize = 14.sp,
                    color = PosMuted,
                )
                Text(text = saleFiatText(sale), fontSize = 34.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(text = satsText(sale.amountSats), fontSize = 15.sp, color = PosMuted)
            }
        }
        PosCard {
            KeyValueRow(
                label = stringResource(R.string.sale_status),
                value = stringResource(if (isPaid) R.string.sale_status_paid else R.string.sale_status_expired),
                valueColor = if (isPaid) PosSuccess else PosMuted,
            )
            sale.refund?.let {
                KeyValueRow(
                    label = stringResource(if (it.isFull) R.string.sale_refunded else R.string.sale_partly_refunded),
                    value =
                        if (it.isPending) {
                            stringResource(R.string.refund_pending_value, fiatText(it.amount))
                        } else {
                            fiatText(it.amount)
                        },
                    valueColor = PosWarning,
                )
            }
            KeyValueRow(stringResource(R.string.receipt_time), PosDateFormat.dateTime(sale.atEpochMs))
            sale.memo?.let { KeyValueRow(stringResource(R.string.receipt_memo), it) }
            sale.rate?.let { KeyValueRow(stringResource(R.string.receipt_rate), rateText(it)) }
            sale.keptIn?.let { KeyValueRow(stringResource(R.string.sale_kept_in), stringResource(it.label())) }
            sale.conversion?.let { ConversionRows(it) }
            KeyValueRow(stringResource(R.string.sale_network), stringResource(R.string.sale_lightning))
            KeyValueRow(stringResource(R.string.sale_id), sale.id)
        }
        if (sale.conversion != null) {
            Text(
                text = stringResource(R.string.statement_cost_note),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = PosMuted,
            )
        }
        if (sale.isFiatEstimated) {
            Text(text = stringResource(R.string.sale_estimated_hint), fontSize = 13.sp, color = PosMuted)
        }
        if (sale.refundable != null) {
            SecondaryButton(label = stringResource(R.string.refund_action), onClick = onRefund)
        }
    }
}

private fun KeptIn.label(): Int =
    when (this) {
        KeptIn.DOLLAR -> R.string.sale_kept_dollar
        KeptIn.CONVERTING -> R.string.sale_kept_converting
        KeptIn.BITCOIN -> R.string.sale_kept_bitcoin
    }
