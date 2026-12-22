package com.possatstack.app.ui.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

interface DeviceUnlock {
    val isSecured: Boolean

    fun request()
}

@Composable
fun rememberDeviceUnlock(
    title: String,
    description: String,
    onUnlocked: () -> Unit,
): DeviceUnlock {
    val context = LocalContext.current
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) onUnlocked()
        }
    return remember(context, launcher, title, description) {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        object : DeviceUnlock {
            override val isSecured: Boolean
                get() = keyguard.isDeviceSecure

            override fun request() {
                @Suppress("DEPRECATION")
                keyguard.createConfirmDeviceCredentialIntent(title, description)?.let(launcher::launch)
            }
        }
    }
}

fun openScreenLockSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    } catch (_: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}
