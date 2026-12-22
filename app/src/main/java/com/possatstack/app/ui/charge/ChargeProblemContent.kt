package com.possatstack.app.ui.charge

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.possatstack.app.R
import com.possatstack.app.ui.components.MessageState
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.components.SecondaryButton

private data class ProblemText(
    val icon: ImageVector,
    @StringRes val title: Int,
    @StringRes val message: Int,
)

private fun ChargeProblem.text(): ProblemText =
    when (this) {
        ChargeProblem.NO_NETWORK ->
            ProblemText(Icons.Default.WifiOff, R.string.problem_network_title, R.string.problem_network_message)
        ChargeProblem.NO_RATE ->
            ProblemText(Icons.Default.WifiOff, R.string.problem_rate_title, R.string.problem_rate_message)
        ChargeProblem.STARTING ->
            ProblemText(
                icon = Icons.Default.HourglassEmpty,
                title = R.string.problem_starting_title,
                message = R.string.problem_starting_message,
            )
        ChargeProblem.NO_WALLET ->
            ProblemText(Icons.Default.ErrorOutline, R.string.problem_wallet_title, R.string.problem_wallet_message)
        ChargeProblem.INVALID_API_KEY ->
            ProblemText(Icons.Default.ErrorOutline, R.string.problem_key_title, R.string.problem_key_message)
        ChargeProblem.OTHER ->
            ProblemText(Icons.Default.ErrorOutline, R.string.problem_other_title, R.string.problem_other_message)
    }

@Composable
fun ChargeProblemContent(
    problem: ChargeProblem,
    isRetrying: Boolean,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val text = problem.text()
    Column(
        modifier = Modifier.fillMaxSize().background(Color.White).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MessageState(
            icon = text.icon,
            title = stringResource(text.title),
            message = stringResource(text.message),
            modifier = Modifier.weight(1f),
        )
        PrimaryButton(label = stringResource(R.string.try_again), onClick = onRetry, isLoading = isRetrying)
        SecondaryButton(label = stringResource(R.string.back_to_keypad), onClick = onBack)
    }
}
