package com.possatstack.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.possatstack.app.R
import com.possatstack.app.ui.theme.PosMuted

private val KeypadTextColor = Color.Black
private val KeypadDividerColor = Color(0xFFEEEEEE)
private val BackspaceIconColor = Color(0xFFE53935)

@Composable
fun AmountDisplay(
    text: String,
    caption: String,
    maxFontSize: TextUnit,
    modifier: Modifier = Modifier,
) {
    var amountFontSize by remember(text.length, maxFontSize) { mutableStateOf(maxFontSize) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            fontSize = amountFontSize,
            fontWeight = FontWeight.Bold,
            color = KeypadTextColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            onTextLayout = { result ->
                if (result.didOverflowWidth && amountFontSize.value > 24f) {
                    amountFontSize = (amountFontSize.value * 0.9f).sp
                }
            },
        )
        Text(
            text = caption,
            fontSize = 15.sp,
            color = PosMuted,
        )
    }
}

@Composable
fun Keypad(
    keyHeight: Dp,
    showEditKeys: Boolean,
    onDigit: (Int) -> Unit,
    onClear: () -> Unit,
    onBackspace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        KeypadRow(keyHeight) {
            DigitKey(1, onDigit)
            KeypadColumnDivider()
            DigitKey(2, onDigit)
            KeypadColumnDivider()
            DigitKey(3, onDigit)
        }
        KeypadRowDivider()
        KeypadRow(keyHeight) {
            DigitKey(4, onDigit)
            KeypadColumnDivider()
            DigitKey(5, onDigit)
            KeypadColumnDivider()
            DigitKey(6, onDigit)
        }
        KeypadRowDivider()
        KeypadRow(keyHeight) {
            DigitKey(7, onDigit)
            KeypadColumnDivider()
            DigitKey(8, onDigit)
            KeypadColumnDivider()
            DigitKey(9, onDigit)
        }
        KeypadRowDivider()
        KeypadRow(keyHeight) {
            if (showEditKeys) {
                TextKey(label = stringResource(R.string.charge_key_clear), onClick = onClear)
            } else {
                EmptyKey()
            }
            KeypadColumnDivider()
            DigitKey(0, onDigit)
            KeypadColumnDivider()
            if (showEditKeys) {
                BackspaceKey(onClick = onBackspace)
            } else {
                EmptyKey()
            }
        }
    }
}

@Composable
private fun RowScope.EmptyKey() {
    Box(modifier = Modifier.weight(1f))
}

@Composable
private fun KeypadRow(
    height: Dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(height),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun KeypadRowDivider() {
    HorizontalDivider(
        thickness = 1.dp,
        color = KeypadDividerColor,
    )
}

@Composable
private fun KeypadColumnDivider() {
    VerticalDivider(
        modifier = Modifier.fillMaxHeight(0.7f),
        thickness = 1.dp,
        color = KeypadDividerColor,
    )
}

@Composable
private fun RowScope.DigitKey(
    digit: Int,
    onDigit: (Int) -> Unit,
) {
    TextKey(label = digit.toString(), onClick = { onDigit(digit) })
}

@Composable
private fun RowScope.TextKey(
    label: String,
    onClick: () -> Unit,
) {
    KeyContainer(onClick = onClick) {
        Text(
            text = label,
            fontSize = 32.sp,
            color = KeypadTextColor,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun RowScope.BackspaceKey(onClick: () -> Unit) {
    KeyContainer(onClick = onClick) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Backspace,
            contentDescription = stringResource(R.string.charge_key_backspace),
            tint = BackspaceIconColor,
        )
    }
}

@Composable
private fun RowScope.KeyContainer(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .fillMaxHeight()
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = { content() },
    )
}
