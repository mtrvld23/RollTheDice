package com.rollthedice.audio

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Short haptic feedback.
 * [tick] is a light click on a roll, [celebrate] is a noticeable but soft double pulse
 * on a new achievement or rank.
 */
class Haptics(context: Context) {

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    /** The "Vibration" switch in Settings. */
    @Volatile var enabled: Boolean = true

    private val available: Boolean get() = enabled && vibrator?.hasVibrator() == true

    private val tickEffect: VibrationEffect by lazy {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            vibrator?.hasAmplitudeControl() == true -> VibrationEffect.createOneShot(12, 70)
            else -> VibrationEffect.createOneShot(10, VibrationEffect.DEFAULT_AMPLITUDE)
        }
    }

    private val celebrateEffect: VibrationEffect by lazy {
        if (vibrator?.hasAmplitudeControl() == true) {
            // pause, pulse, pause, stronger pulse
            VibrationEffect.createWaveform(longArrayOf(0, 28, 70, 42), intArrayOf(0, 150, 0, 230), -1)
        } else {
            VibrationEffect.createWaveform(longArrayOf(0, 25, 70, 35), -1)
        }
    }

    fun tick() {
        if (available) vibrator?.vibrate(tickEffect)
    }

    fun celebrate() {
        if (available) vibrator?.vibrate(celebrateEffect)
    }
}
