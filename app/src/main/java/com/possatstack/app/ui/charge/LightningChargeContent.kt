package com.possatstack.app.ui.charge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.TimerOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.possatstack.app.R
import com.possatstack.app.ui.components.MessageState
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.SecondaryButton
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.rateText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.BitcoinOrange
import com.possatstack.app.ui.theme.PosInk
import com.possatstack.app.ui.theme.PosLine
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.PosDateFormat
import com.possatstack.app.util.generateQrBitmap
import com.possatstack.app.util.lightningQrContent
import com.possatstack.app.wallet.payment.Charge
import com.possatstack.app.wallet.payment.ChargeStatus

private const val QR_SIZE_PX = 720

@Composable
fun LightningChargeContent(
    charge: Charge,
    bolt11: String,
    state: ChargeDetailsViewModel.State,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onPaid: () -> Unit,
) {
    val isPaid = state.status is ChargeStatus.Paid
    LaunchedEffect(isPaid) {
        if (isPaid) onPaid()
    }

    when {
        state.problem != null ->
            ChargeProblemContent(
                problem = state.problem,
                isRetrying = state.isRetrying,
                onRetry = onRetry,
                onBack = onDismiss,
            )
        state.status is ChargeStatus.Expired || state.status is ChargeStatus.Failed ->
            ExpiredCharge(isRetrying = state.isRetrying, onRetry = onRetry, onDismiss = onDismiss)
        else -> WaitingForPayment(charge = charge, bolt11 = bolt11, state = state, onCancel = onCancel)
    }
}

@Composable
private fun WaitingForPayment(
    charge: Charge,
    bolt11: String,
    state: ChargeDetailsViewModel.State,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val isPending = state.status is ChargeStatus.Pending || state.status is ChargeStatus.Cancelled
    KeepScreenOn()
    BackHandler { if (isPending) onCancel() }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.White)
                .padding(horizontal = 24.dp)
                .padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        InvoiceQrCode(bolt11 = bolt11, modifier = Modifier.weight(1f))

        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.pay_with_any_wallet),
            fontSize = 14.sp,
            color = PosMuted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(text = fiatText(charge.fiatAmount), fontSize = 36.sp, fontWeight = FontWeight.Bold, color = PosInk)
        Text(text = satsText(charge.amountSats), fontSize = 15.sp, color = PosInk)
        charge.rate?.let { Text(text = rateText(it), fontSize = 13.sp, color = PosMuted) }

        Spacer(Modifier.height(12.dp))
        if (isPending) Countdown(charge = charge, remainingMs = state.remainingMs)
        Spacer(Modifier.height(8.dp))
        WaitingRow(
            text =
                stringResource(if (isPending) R.string.waiting_for_customer else R.string.payment_arriving),
        )

        Spacer(Modifier.height(16.dp))
        if (isPending) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SecondaryButton(
                    label = stringResource(R.string.copy_invoice),
                    onClick = { copyInvoice(context, bolt11) },
                    modifier = Modifier.weight(1f),
                )
                SecondaryButton(
                    label = stringResource(R.string.cancel),
                    onClick = onCancel,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun InvoiceQrCode(
    bolt11: String,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(bolt11) { generateQrBitmap(lightningQrContent(bolt11), QR_SIZE_PX).asImageBitmap() }
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(
            bitmap = bitmap,
            contentDescription = stringResource(R.string.invoice_qr_description),
            filterQuality = FilterQuality.None,
            modifier = Modifier.size(min(min(maxWidth, maxHeight), 340.dp)),
        )
    }
}

@Composable
private fun Countdown(
    charge: Charge,
    remainingMs: Long?,
) {
    val expiresAt = charge.expiresAtEpochMs
    if (expiresAt == null || remainingMs == null) return
    val total = (expiresAt - charge.createdAtEpochMs).coerceAtLeast(1)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.expires_in, PosDateFormat.countdown(remainingMs)),
            fontSize = 14.sp,
            color = PosMuted,
        )
        LinearProgressIndicator(
            progress = { (remainingMs.toFloat() / total).coerceIn(0f, 1f) },
            color = BitcoinOrange,
            trackColor = PosLine,
            drawStopIndicator = {},
            modifier = Modifier.width(110.dp),
        )
    }
}

@Composable
private fun WaitingRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(strokeWidth = 2.dp, color = BitcoinOrange, modifier = Modifier.size(16.dp))
        Text(text = text, fontSize = 15.sp, color = PosInk)
    }
}

@Composable
private fun ExpiredCharge(
    isRetrying: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MessageState(
            icon = Icons.Default.TimerOff,
            title = stringResource(R.string.expired_title),
            message = stringResource(R.string.expired_message),
            modifier = Modifier.weight(1f),
        )
        PrimaryButton(label = stringResource(R.string.generate_again), onClick = onRetry, isLoading = isRetrying)
        SecondaryButton(label = stringResource(R.string.back_to_keypad), onClick = onDismiss)
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

private fun copyInvoice(
    context: Context,
    bolt11: String,
) {
    context.getSystemService(ClipboardManager::class.java)
        .setPrimaryClip(ClipData.newPlainText("lightning", bolt11))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
    }
}
