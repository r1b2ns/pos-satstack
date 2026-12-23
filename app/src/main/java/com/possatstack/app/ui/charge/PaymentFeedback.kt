package com.possatstack.app.ui.charge

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationEffect
import android.os.Vibrator
import com.possatstack.app.util.AppLogger
import kotlinx.coroutines.delay

private const val TAG = "PaymentFeedback"
private const val TONE_MS = 400
private const val VOLUME = 100
private val VIBRATION_PATTERN = longArrayOf(0, 120, 80, 200)

suspend fun announcePayment(context: Context) {
    try {
        context.getSystemService(Vibrator::class.java)
            ?.takeIf { it.hasVibrator() }
            ?.vibrate(VibrationEffect.createWaveform(VIBRATION_PATTERN, -1))
    } catch (exception: RuntimeException) {
        AppLogger.warning(TAG, "Vibration failed: ${exception.javaClass.simpleName}")
    }

    val generator =
        try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, VOLUME)
        } catch (exception: RuntimeException) {
            AppLogger.warning(TAG, "Sound failed: ${exception.javaClass.simpleName}")
            return
        }
    try {
        generator.startTone(ToneGenerator.TONE_PROP_ACK, TONE_MS)
        delay(TONE_MS + 100L)
    } finally {
        generator.release()
    }
}
