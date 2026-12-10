package com.rollthedice.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest

/**
 * A short confetti burst over the screen. Drawn with a single Canvas; does not intercept touches.
 * Particles live in primitive arrays, so nothing is allocated during a burst.
 */
@Composable
fun ConfettiOverlay(bursts: Flow<Unit>, theme: DiceTheme, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val state = remember { ConfettiState() }
    var frameNanos by remember { mutableLongStateOf(0L) }
    val palette = remember(theme.id) { confettiPalette(theme) }

    // Frames run only during a burst; a new burst restarts the animation. A burst stops (and is
    // dropped) when the app leaves the screen, so no frames are requested in the background.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(bursts, palette, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                bursts.collectLatest {
                    if (state.width <= 0f) return@collectLatest
                    state.spawn(density, palette.size)
                    while (state.active) {
                        withFrameNanos { now ->
                            state.step(now, density)
                            frameNanos = now
                        }
                    }
                    frameNanos = 0L
                }
            } finally {
                state.active = false
                frameNanos = 0L
            }
        }
    }

    Canvas(modifier) {
        state.width = size.width
        state.height = size.height
        frameNanos // subscribe to frames: the Canvas redraws without recomposition
        if (!state.active) return@Canvas
        val w = 7f * density
        val h = 11f * density
        val r = 3.6f * density
        for (i in 0 until state.count) {
            val a = state.alpha(i)
            if (a <= 0f) continue
            val c = palette[state.color[i]].copy(alpha = a)
            val center = Offset(state.x[i], state.y[i])
            rotate(state.rot[i], center) {
                // Paper "flip": squash the width by the cosine of the phase.
                scale(scaleX = 0.25f + 0.75f * abs(cos(state.flip[i])), scaleY = 1f, pivot = center) {
                    if (state.round[i]) {
                        drawCircle(c, r, center)
                    } else {
                        drawRect(c, Offset(center.x - w / 2, center.y - h / 2), Size(w, h))
                    }
                }
            }
        }
    }
}

private class ConfettiState {
    val count = 110
    val x = FloatArray(count)
    val y = FloatArray(count)
    val vx = FloatArray(count)
    val vy = FloatArray(count)
    val rot = FloatArray(count)
    val vrot = FloatArray(count)
    val flip = FloatArray(count)
    val vflip = FloatArray(count)
    val life = FloatArray(count)
    val maxLife = FloatArray(count)
    val color = IntArray(count)
    val round = BooleanArray(count)

    var width = 0f
    var height = 0f
    var active = false
    private var lastNanos = 0L

    fun spawn(d: Float, colors: Int) {
        val rnd = Random
        val ox = width / 2
        val oy = height * 0.18f
        for (i in 0 until count) {
            // Fan up and sideways: angle from −165° to −15°.
            val ang = (-165f + rnd.nextFloat() * 150f) * (PI.toFloat() / 180f)
            val speed = (260f + rnd.nextFloat() * 520f) * d
            x[i] = ox + (rnd.nextFloat() - 0.5f) * 40f * d
            y[i] = oy + (rnd.nextFloat() - 0.5f) * 16f * d
            vx[i] = cos(ang) * speed
            vy[i] = sin(ang) * speed
            rot[i] = rnd.nextFloat() * 360f
            vrot[i] = (rnd.nextFloat() - 0.5f) * 720f
            flip[i] = rnd.nextFloat() * 6.28f
            vflip[i] = 4f + rnd.nextFloat() * 8f
            life[i] = 0f
            maxLife[i] = 1.4f + rnd.nextFloat() * 0.6f
            color[i] = rnd.nextInt(colors)
            round[i] = rnd.nextFloat() < 0.3f
        }
        active = true
        lastNanos = 0L
    }

    fun step(now: Long, d: Float) {
        if (!active) { lastNanos = 0L; return }
        val dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1e9f).coerceAtMost(0.05f)
        lastNanos = now
        if (dt == 0f) return
        val g = 900f * d
        val drag = 1f - 1.6f * dt
        var alive = false
        for (i in 0 until count) {
            if (life[i] >= maxLife[i]) continue
            life[i] += dt
            vx[i] *= drag
            vy[i] = vy[i] * drag + g * dt
            // Terminal velocity: paper floats rather than dropping like a stone.
            if (vy[i] > 340f * d) vy[i] = 340f * d
            x[i] += vx[i] * dt
            y[i] += vy[i] * dt
            rot[i] += vrot[i] * dt
            flip[i] += vflip[i] * dt
            alive = true
        }
        active = alive
    }

    /** Fade in, and fade out over the last 35% of the lifetime. */
    fun alpha(i: Int): Float {
        val t = life[i] / maxLife[i]
        if (t >= 1f) return 0f
        val fadeIn = (life[i] / 0.08f).coerceAtMost(1f)
        val fadeOut = if (t < 0.65f) 1f else (1f - t) / 0.35f
        return fadeIn * fadeOut
    }
}

/** The theme accent plus a few muted pastel shades that match it. */
private fun confettiPalette(theme: DiceTheme): List<Color> {
    val hues = floatArrayOf(8f, 38f, 150f, 200f, 262f)
    val (s, v) = if (theme.isDark) 0.42f to 0.96f else 0.55f to 0.86f
    return listOf(theme.accent) + hues.map { Color.hsv(it, s, v) }
}
