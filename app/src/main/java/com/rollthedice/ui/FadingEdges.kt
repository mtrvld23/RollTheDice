package com.rollthedice.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Fades out the edges of a scrolling area on the sides where more content is hidden, so it is
 * clear that it can be scrolled. The content itself turns transparent there, so whatever is behind
 * it (the screen or the dialog in either theme) shows through. The fades appear and disappear
 * smoothly as the scroll reaches an end; in right-to-left layouts the horizontal start is on the right.
 *
 * Put it before the scroll modifier (or on the lazy list itself), so it covers the visible part.
 */
@Composable
fun Modifier.fadingEdges(state: ScrollableState, vertical: Boolean = false, width: Dp = FADE_EDGE): Modifier {
    val start by animateFloatAsState(if (state.canScrollBackward) 1f else 0f, tween(FADE_MS), label = "fadeStart")
    val end by animateFloatAsState(if (state.canScrollForward) 1f else 0f, tween(FADE_MS), label = "fadeEnd")
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val length = if (vertical) size.height else size.width
            val fade = width.toPx().coerceAtMost(length / 3f)
            if (fade <= 0f) return@drawWithContent
            if (vertical) {
                if (start > 0f) {
                    drawRect(
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 1f - start), Color.Black), startY = 0f, endY = fade),
                        size = Size(size.width, fade),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (end > 0f) {
                    drawRect(
                        Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - end)), startY = size.height - fade, endY = size.height),
                        topLeft = Offset(0f, size.height - fade),
                        size = Size(size.width, fade),
                        blendMode = BlendMode.DstIn,
                    )
                }
            } else {
                val rtl = layoutDirection == LayoutDirection.Rtl
                val left = if (rtl) end else start
                val right = if (rtl) start else end
                if (left > 0f) {
                    drawRect(
                        Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 1f - left), Color.Black), startX = 0f, endX = fade),
                        size = Size(fade, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (right > 0f) {
                    drawRect(
                        Brush.horizontalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1f - right)), startX = size.width - fade, endX = size.width),
                        topLeft = Offset(size.width - fade, 0f),
                        size = Size(fade, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
        }
}

private val FADE_EDGE = 24.dp
private const val FADE_MS = 200
