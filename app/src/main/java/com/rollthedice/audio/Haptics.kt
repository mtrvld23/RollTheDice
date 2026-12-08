package com.rollthedice.audio

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Haptic feedback of the dice: a click on a throw, taps on strong impacts, a click on landing
 * and a soft double pulse on a new achievement or rank.
 *
 * All of it goes through the [Vibrator] with game (media) usage. View.performHapticFeedback and
 * the predefined tick/click effects without attributes count as touch feedback, and the system
 * drops them when the phone's "Touch feedback" is off (or its intensity is zero); the app has
 * its own "Vibration" switch for that, [enabled].
 *
 * The decisions (switch, impact threshold, rate limit) are kept apart from the platform
 * in [output] and [clock], so they can be unit tested.
 */
class Haptics internal constructor(
    private val output: Output,
    private val clock: () -> Long,
) {
    constructor(context: Context) : this(PlatformOutput(context), SystemClock::uptimeMillis)

    enum class Kind { THROW, IMPACT, LAND, CELEBRATE }

    /** Plays one effect. */
    interface Output {
        val hasVibrator: Boolean
        fun play(kind: Kind, strength: Float = 0f)
    }

    /** The "Vibration" switch in Settings. */
    @Volatile var enabled: Boolean = true

    @Volatile private var lastImpactMs = Long.MIN_VALUE / 2

    private val available: Boolean get() = enabled && output.hasVibrator

    /** The dice were thrown. */
    fun tick() {
        if (available) output.play(Kind.THROW)
    }

    /** A die hit the floor, a wall or another die; [strength] is the impact speed. May be called from any thread. */
    fun impact(strength: Float) {
        if (!available || strength < MIN_IMPACT) return
        val now = clock()
        if (now - lastImpactMs < IMPACT_GAP_MS) return
        lastImpactMs = now
        output.play(Kind.IMPACT, strength)
    }

    /** All dice have settled. */
    fun land() {
        if (available) output.play(Kind.LAND)
    }

    fun celebrate() {
        if (available) output.play(Kind.CELEBRATE)
    }

    internal companion object {
        /** Weaker hits only make a sound. */
        const val MIN_IMPACT = 4f
        /** Hits closer than this are merged, so many dice don't buzz nonstop. */
        const val IMPACT_GAP_MS = 70L
    }

    private class PlatformOutput(context: Context) : Output {
        private val vibrator: Vibrator? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)
            }

        override val hasVibrator: Boolean get() = vibrator?.hasVibrator() == true

        private val amplitude: Boolean by lazy { vibrator?.hasAmplitudeControl() == true }

        private val throwEffect: VibrationEffect by lazy { click(18, 140) }
        private val landEffect: VibrationEffect by lazy { click(22, 170) }
        private val celebrateEffect: VibrationEffect by lazy {
            if (amplitude) {
                // pause, pulse, pause, stronger pulse
                VibrationEffect.createWaveform(longArrayOf(0, 28, 70, 42), intArrayOf(0, 150, 0, 230), -1)
            } else {
                VibrationEffect.createWaveform(longArrayOf(0, 25, 70, 35), -1)
            }
        }

        /** A short pulse; without amplitude control the strength comes from the length alone. */
        private fun click(ms: Long, amp: Int): VibrationEffect =
            if (amplitude) VibrationEffect.createOneShot(ms, amp)
            else VibrationEffect.createOneShot((ms * 2 / 3).coerceAtLeast(10), VibrationEffect.DEFAULT_AMPLITUDE)

        override fun play(kind: Kind, strength: Float) {
            val v = vibrator ?: return
            val effect = when (kind) {
                Kind.THROW -> throwEffect
                Kind.LAND -> landEffect
                Kind.CELEBRATE -> celebrateEffect
                // 4..12 speed → amplitude 70..200
                Kind.IMPACT -> click(12, (70 + (strength - MIN_IMPACT) / 8f * 130).toInt().coerceIn(70, 200))
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
                } else {
                    @Suppress("DEPRECATION")
                    v.vibrate(effect, GAME_AUDIO)
                }
            } catch (_: RuntimeException) {
                // A vendor service refusing a vibration must not crash a throw.
            }
        }

        companion object {
            private val GAME_AUDIO: AudioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        }
    }
}
