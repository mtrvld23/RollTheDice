package com.rollthedice.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlin.random.Random

private const val SAND_MS = 900
private const val COLLAPSE_MS = 180
/** How much of the time the sweep across the element takes; the rest lets the last grains fly. */
private const val SWEEP = 0.5f
/** How much a grain's start may vary around the sweep. */
private const val JITTER = 0.14f
private val GRAIN = 2.5.dp

/** The grains of an element: its picture cut into small cells, each with its color and its flight. */
private class Grains(val picture: ImageBitmap, val cell: Float, seed: Int) {
    val x: FloatArray
    val y: FloatArray
    val color: IntArray
    val start: FloatArray
    val dx: FloatArray
    val dy: FloatArray

    init {
        val pixels = picture.toPixelMap()
        val w = picture.width
        val h = picture.height
        val step = cell.roundToInt().coerceAtLeast(1)
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        val cs = ArrayList<Int>()
        for (cy in 0 until h step step) for (cx in 0 until w step step) {
            val c = pixels[(cx + step / 2).coerceAtMost(w - 1), (cy + step / 2).coerceAtMost(h - 1)]
            if (c.alpha < 0.08f) continue
            xs += cx.toFloat(); ys += cy.toFloat(); cs += c.toArgb()
        }
        val rnd = Random(seed)
        x = xs.toFloatArray()
        y = ys.toFloatArray()
        color = cs.toIntArray()
        // The element goes from its start edge to its end edge, each grain a little sooner or later.
        start = FloatArray(x.size) { i -> (x[i] / w * SWEEP + rnd.nextFloat() * JITTER).coerceAtMost(1f - 0.3f) }
        // Blown away to the end and a little up, like sand in the wind.
        dx = FloatArray(x.size) { w * (0.12f + rnd.nextFloat() * 0.22f) }
        dy = FloatArray(x.size) { h * (-0.9f + rnd.nextFloat() * 0.7f) }
    }

    fun draw(scope: DrawScope, p: Float) = with(scope) {
        // What hasn't started yet is still the element itself.
        val whole = ((p - JITTER) / SWEEP).coerceIn(0f, 1f) * picture.width
        clipRect(left = whole) { drawImage(picture) }
        val size = Size(cell, cell)
        for (i in x.indices) {
            val t = (p - start[i]) / (1f - start[i])
            if (t <= 0f) continue
            val e = t * t
            val alpha = (1f - t).coerceIn(0f, 1f)
            drawRect(
                Color(color[i]).let { it.copy(alpha = it.alpha * alpha) },
                topLeft = Offset(x[i] + dx[i] * e * 3f, y[i] + dy[i] * e),
                size = size,
            )
        }
    }
}

/**
 * Its content turns to sand when [dissolving]: from its start edge on, it breaks into grains that
 * blow away; then the place it took closes up and [onGone] is called.
 */
@Composable
internal fun SandDissolve(dissolving: Boolean, onGone: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    var grains by remember { mutableStateOf<Grains?>(null) }
    val progress = remember { Animatable(0f) }
    val collapse = remember { Animatable(0f) }
    val gone by rememberUpdatedState(onGone)
    val cell = with(androidx.compose.ui.platform.LocalDensity.current) { GRAIN.toPx() }
    LaunchedEffect(dissolving) {
        if (!dissolving) return@LaunchedEffect
        // A software copy: the layer's picture may be a hardware bitmap, whose pixels can't be read.
        val picture = layer.toImageBitmap().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false).asImageBitmap()
        grains = Grains(picture, cell, picture.hashCode())
        progress.animateTo(1f, tween(SAND_MS, easing = LinearEasing))
        collapse.animateTo(1f, tween(COLLAPSE_MS, easing = FastOutSlowInEasing))
        gone()
    }
    Box(
        modifier
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                val h = (p.height * (1f - collapse.value)).roundToInt()
                layout(p.width, h) { p.place(0, 0) }
            }
            .drawWithContent {
                val g = grains
                if (g == null) {
                    // Recorded as it is drawn, so its picture is at hand the moment it turns to sand.
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                } else {
                    g.draw(this, progress.value)
                }
            },
    ) { content() }
}
