package com.possatstack.app.ui.charge

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.rateText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.PosSuccess
import com.possatstack.app.util.PosDateFormat

@Composable
fun ChargePaidScreen(
    onNewCharge: () -> Unit,
    viewModel: ChargePaidViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var isAnnounced by rememberSaveable { mutableStateOf(false) }
    val rows = receiptRows(state)
    val sharedRows = amountRows(state) + rows
    val receiptTitle = stringResource(R.string.receipt_title)

    LaunchedEffect(Unit) {
        if (!isAnnounced) {
            isAnnounced = true
            announcePayment(context)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(PosSuccess).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(112.dp),
            )
            Text(
                text = stringResource(R.string.charge_status_paid),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
            )
            state.charge?.let { charge ->
                Text(
                    text = fiatText(charge.fiatAmount),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(text = satsText(charge.amountSats), fontSize = 15.sp, color = Color.White)
            }
            Receipt(rows)
        }

        Button(
            onClick = onNewCharge,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = PosSuccess),
            shape = RoundedCornerShape(32.dp),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(
                text = stringResource(R.string.new_charge),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (state.charge != null) {
            SecondaryButton(
                label = stringResource(R.string.share_receipt),
                onClick = { shareReceipt(context, receiptTitle, sharedRows) },
                contentColor = Color.White,
                borderColor = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

@Composable
private fun receiptRows(state: ChargePaidViewModel.State): List<Pair<String, String>> {
    val charge = state.charge
    return buildList {
        state.storeName?.let { add(stringResource(R.string.receipt_store) to it) }
        state.paidAtEpochMs?.let { add(stringResource(R.string.receipt_time) to PosDateFormat.dateTime(it)) }
        if (charge != null) {
            charge.memo?.let { add(stringResource(R.string.receipt_memo) to it) }
            charge.rate?.let { add(stringResource(R.string.receipt_rate) to rateText(it)) }
            add(stringResource(R.string.receipt_charge) to charge.id.take(8).uppercase())
        }
    }
}

@Composable
private fun amountRows(state: ChargePaidViewModel.State): List<Pair<String, String>> {
    val charge = state.charge ?: return emptyList()
    val amount = "${fiatText(charge.fiatAmount)} (${satsText(charge.amountSats)})"
    return listOf(stringResource(R.string.receipt_amount) to amount)
}

@Composable
private fun Receipt(rows: List<Pair<String, String>>) {
    if (rows.isEmpty()) return
    Column(
        modifier =
            Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { (label, value) ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(text = label, fontSize = 14.sp, color = Color.White)
                Text(
                    text = value,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun shareReceipt(
    context: Context,
    title: String,
    rows: List<Pair<String, String>>,
) {
    val text = (listOf(title) + rows.map { (label, value) -> "$label: $value" }).joinToString("\n")
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, title))
}
