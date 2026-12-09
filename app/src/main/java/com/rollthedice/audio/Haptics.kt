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
 * and a soft double pulse on a new achievement or rank; a light tick when an element is held.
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

    enum class Kind { THROW, IMPACT, LAND, CELEBRATE, HOLD, REFUSE }

    /** Plays one effect. */
    interface Output {
        val hasVibrator: Boolean
        fun play(kind: Kind, strength: Float = 0f)
        /** Stops a vibration of this app that is still playing. */
        fun cancel() {}
    }

    /** The app went to the background or closed: stop any vibration still playing. */
    fun cancel() = output.cancel()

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

    /** A light tick when an element is held (long-pressed) in the interface. */
    fun hold() {
        if (available) output.play(Kind.HOLD)
    }

    /** Something can't be done (no room for another die): a short double buzz. */
    fun refuse() {
        if (available) output.play(Kind.REFUSE)
    }

    internal companion object {
        /** Weaker hits only make a sound. */
        const val MIN_IMPACT = 4f
        /** Hits closer than this are merged, so many dice don't buzz nonstop. */
        const val IMPACT_GAP_MS = 70L
        /** Hits at least this fast get a full click, weaker ones a tick. */
        const val STRONG_IMPACT = 8f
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

        // The phone's own click effects where it has them (Android 10+): tuned to its motor, they are
        // felt clearly, while very short raw pulses at partial strength can be lost on real motors.
        private val throwEffect: VibrationEffect by lazy { predefined(VibrationEffect.EFFECT_CLICK) ?: click(30, 200) }
        private val landEffect: VibrationEffect by lazy { predefined(VibrationEffect.EFFECT_HEAVY_CLICK) ?: click(40, 255) }
        private val strongImpact: VibrationEffect by lazy { predefined(VibrationEffect.EFFECT_CLICK) ?: click(25, 220) }
        private val lightImpact: VibrationEffect by lazy { predefined(VibrationEffect.EFFECT_TICK) ?: click(20, 150) }
        private val holdEffect: VibrationEffect by lazy { predefined(VibrationEffect.EFFECT_TICK) ?: click(15, 120) }
        private val celebrateEffect: VibrationEffect by lazy {
            if (amplitude) {
                // pause, pulse, pause, stronger pulse
                VibrationEffect.createWaveform(longArrayOf(0, 40, 80, 60), intArrayOf(0, 190, 0, 255), -1)
            } else {
                VibrationEffect.createWaveform(longArrayOf(0, 35, 80, 50), -1)
            }
        }

        private val refuseEffect: VibrationEffect by lazy {
            if (amplitude) VibrationEffect.createWaveform(longArrayOf(0, 35, 70, 35), intArrayOf(0, 230, 0, 230), -1)
            else VibrationEffect.createWaveform(longArrayOf(0, 30, 70, 30), -1)
        }

        private fun predefined(id: Int): VibrationEffect? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) VibrationEffect.createPredefined(id) else null

        /** A short pulse; without amplitude control the strength comes from the length alone. */
        private fun click(ms: Long, amp: Int): VibrationEffect =
            if (amplitude) VibrationEffect.createOneShot(ms, amp)
            else VibrationEffect.createOneShot((ms * 3 / 4).coerceAtLeast(15), VibrationEffect.DEFAULT_AMPLITUDE)

        override fun play(kind: Kind, strength: Float) {
            val v = vibrator ?: return
            val effect = when (kind) {
                Kind.THROW -> throwEffect
                Kind.LAND -> landEffect
                Kind.CELEBRATE -> celebrateEffect
                Kind.HOLD -> holdEffect
                Kind.REFUSE -> refuseEffect
                Kind.IMPACT -> if (strength >= STRONG_IMPACT) strongImpact else lightImpact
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

        override fun cancel() {
            try {
                vibrator?.cancel()
            } catch (_: RuntimeException) {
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
