package com.possatstack.app.ui.charge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.possatstack.app.R
import com.possatstack.app.ui.components.AmountDisplay
import com.possatstack.app.ui.components.KeyValueRow
import com.possatstack.app.ui.components.Keypad
import com.possatstack.app.ui.components.PosCard
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.fiatText
import com.possatstack.app.ui.components.satsText
import com.possatstack.app.ui.theme.PosMuted
import com.possatstack.app.util.FiatFormatter
import com.possatstack.app.wallet.rate.FiatAmount

private const val MEMO_MAX_LENGTH = 100
private val COMPACT_HEIGHT = 520.dp
private val COMPACT_FIXED_HEIGHT = 250.dp

@Composable
fun ChargeScreen(
    onChargeCreated: (chargeId: String) -> Unit,
    onOpenSales: () -> Unit,
    viewModel: ChargeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isEditingMemo by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    state.problem?.let { problem ->
        BackHandler(onBack = viewModel::dismissProblem)
        ChargeProblemContent(
            problem = problem,
            isRetrying = state.isCreating,
            onRetry = { viewModel.createCharge(onChargeCreated) },
            onBack = viewModel::dismissProblem,
        )
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.White)) {
        val isCompact = maxHeight < COMPACT_HEIGHT
        val keyHeight = if (isCompact) ((maxHeight - COMPACT_FIXED_HEIGHT) / 4).coerceIn(40.dp, 56.dp) else 56.dp

        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp).padding(bottom = 12.dp)) {
            TodaySales(total = state.todayTotal, onClick = onOpenSales)

            AmountDisplay(
                text = FiatFormatter.format(state.amount),
                caption = amountCaption(state.amount, state.estimatedSats),
                maxFontSize = if (isCompact) 36.sp else 52.sp,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            MemoButton(memo = state.memo, onClick = { isEditingMemo = true })

            Keypad(
                keyHeight = keyHeight,
                showEditKeys = state.amount.minorUnits > 0,
                onDigit = viewModel::appendDigit,
                onClear = viewModel::clearAmount,
                onBackspace = viewModel::backspace,
            )

            Spacer(Modifier.height(if (isCompact) 4.dp else 12.dp))

            PrimaryButton(
                label =
                    if (state.amount.minorUnits > 0) {
                        stringResource(R.string.charge_amount, FiatFormatter.format(state.amount))
                    } else {
                        stringResource(R.string.charge)
                    },
                enabled = state.canCharge,
                isLoading = state.isCreating,
                onClick = { viewModel.createCharge(onChargeCreated) },
            )
        }
    }

    if (isEditingMemo) {
        MemoDialog(
            memo = state.memo,
            onDismiss = { isEditingMemo = false },
            onSave = {
                viewModel.setMemo(it)
                isEditingMemo = false
            },
        )
    }
}

@Composable
private fun TodaySales(
    total: FiatAmount?,
    onClick: () -> Unit,
) {
    PosCard(modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)) {
        KeyValueRow(label = stringResource(R.string.sales_today), value = fiatText(total))
    }
}

@Composable
private fun MemoButton(
    memo: String,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(
            imageVector = Icons.Default.Edit,
            contentDescription = null,
            tint = PosMuted,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = memo.ifEmpty { stringResource(R.string.charge_memo_add) },
            color = PosMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MemoDialog(
    memo: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(memo) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.charge_memo_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MEMO_MAX_LENGTH) },
                supportingText = { Text(stringResource(R.string.charge_memo_hint)) },
                singleLine = true,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { onSave(text) }),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun amountCaption(
    amount: FiatAmount,
    estimatedSats: Long?,
): String =
    when {
        amount.minorUnits == 0L -> stringResource(R.string.charge_enter_amount)
        estimatedSats != null -> stringResource(R.string.approximately, satsText(estimatedSats))
        else -> ""
    }
