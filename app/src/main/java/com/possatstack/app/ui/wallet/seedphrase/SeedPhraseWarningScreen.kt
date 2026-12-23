package com.possatstack.app.ui.wallet.seedphrase

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.possatstack.app.R
import com.possatstack.app.ui.components.MessageState
import com.possatstack.app.ui.components.PrimaryButton
import com.possatstack.app.ui.security.rememberDeviceUnlock

@Composable
fun SeedPhraseWarningScreen(onConfirmed: () -> Unit) {
    val unlock =
        rememberDeviceUnlock(
            title = stringResource(R.string.recovery_phrase),
            description = stringResource(R.string.recovery_unlock_description),
            onUnlocked = onConfirmed,
        )

    Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
        MessageState(
            icon = Icons.Default.Lock,
            title = stringResource(R.string.recovery_warning_title),
            message = stringResource(R.string.recovery_warning_message),
            modifier = Modifier.weight(1f),
        )
        PrimaryButton(
            label = stringResource(R.string.recovery_show),
            onClick = { if (unlock.isSecured) unlock.request() else onConfirmed() },
        )
    }
}
