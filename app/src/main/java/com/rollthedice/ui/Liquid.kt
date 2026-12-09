package com.rollthedice.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch

/**
 * The two edges of a sliding switch mark, as they flow to [left]..[right] (pixels): the edge in front
 * runs ahead and the one behind catches up, so the mark stretches on the way and gathers again at the
 * end, like a drop flowing over. The first value is taken as it is.
 */
@Composable
internal fun liquidSpan(left: Float, right: Float): Pair<Float, Float> {
    val l = remember { Animatable(left) }
    val r = remember { Animatable(right) }
    LaunchedEffect(left, right) {
        if (r.value - l.value <= 0f || right - left <= 0f) {
            l.snapTo(left)
            r.snapTo(right)
            return@LaunchedEffect
        }
        val forward = right > r.value
        launch { l.animateTo(left, tween(if (forward) LIQUID_SLOW_MS else LIQUID_FAST_MS, easing = FastOutSlowInEasing)) }
        launch { r.animateTo(right, tween(if (forward) LIQUID_FAST_MS else LIQUID_SLOW_MS, easing = FastOutSlowInEasing)) }
    }
    return l.value to r.value
}

private const val LIQUID_FAST_MS = 170
private const val LIQUID_SLOW_MS = 330