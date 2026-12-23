package com.possatstack.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.possatstack.app.R
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.MessageState
import com.possatstack.app.ui.components.PrimaryButton

@Composable
fun OnboardingSetupScreen(
    onCreate: () -> Unit,
    isLoading: Boolean = false,
    hasFailed: Boolean = false,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        MessageState(
            icon = Icons.Default.Key,
            title = stringResource(R.string.create_wallet_title),
            message = stringResource(R.string.create_wallet_message),
            modifier = Modifier.weight(1f),
        )
        if (hasFailed) InfoBanner(stringResource(R.string.create_wallet_failed), isWarning = true)
        PrimaryButton(
            label = stringResource(R.string.create_my_wallet),
            onClick = onCreate,
            isLoading = isLoading,
        )
    }
}
