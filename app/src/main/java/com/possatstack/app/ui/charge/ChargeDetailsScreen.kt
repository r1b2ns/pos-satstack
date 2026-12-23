package com.possatstack.app.ui.charge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.wallet.payment.ChargePayload

@Composable
fun ChargeDetailsScreen(
    onDismiss: () -> Unit,
    onPaid: (chargeId: String) -> Unit,
    onRetried: (chargeId: String) -> Unit,
    viewModel: ChargeDetailsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val charge = state.charge
    if (charge == null) {
        MissingCharge(onDismiss)
        return
    }

    when (val payload = charge.payload) {
        is ChargePayload.LightningInvoice ->
            LightningChargeContent(
                charge = charge,
                bolt11 = payload.bolt11,
                state = state,
                onCancel = {
                    viewModel.cancel()
                    onDismiss()
                },
                onDismiss = onDismiss,
                onRetry = { viewModel.retry(onRetried) },
                onPaid = { onPaid(charge.id) },
            )
    }
}

@Composable
private fun MissingCharge(onDismiss: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.charge_details_missing),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onDismiss) { Text(stringResource(R.string.back)) }
    }
}
