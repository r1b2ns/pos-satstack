package com.possatstack.app.ui.security

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.possatstack.app.R
import com.possatstack.app.ui.components.InfoBanner
import com.possatstack.app.ui.components.PrimaryButton

@Composable
internal fun UnlockButton(
    label: String,
    enabled: Boolean,
    isLoading: Boolean,
    unlock: DeviceUnlock,
) {
    val context = LocalContext.current
    var isSecured by remember(unlock) { mutableStateOf(unlock.isSecured) }
    LifecycleResumeEffect(unlock) {
        isSecured = unlock.isSecured
        onPauseOrDispose { }
    }
    if (isSecured) {
        PrimaryButton(
            label = label,
            onClick = { if (unlock.isSecured) unlock.request() else isSecured = false },
            enabled = enabled,
            isLoading = isLoading,
        )
    } else {
        InfoBanner(
            text = stringResource(R.string.dollar_needs_lock),
            isWarning = true,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        PrimaryButton(
            label = stringResource(R.string.send_open_lock_settings),
            onClick = { openScreenLockSettings(context) },
        )
    }
}
