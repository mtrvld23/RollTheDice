package com.rollthedice.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Fades out the edges of a scrolling area on the sides where more content is hidden, so it is
 * clear that it can be scrolled. The content itself turns transparent there, so whatever is behind
 * it (the screen or the dialog in either theme) shows through. The fades appear and disappear
 * smoothly as the scroll reaches an end; in right-to-left layouts the horizontal start is on the right.
 *
 * Put it before the scroll modifier (or on the lazy list itself), so it covers the visible part.
 * With [arrowColor], a horizontal area also gets a small chevron over each fade, pointing to the hidden content.
 */
@Composable
fun Modifier.fadingEdges(
    state: ScrollableState,
    vertical: Boolean = false,
    width: Dp = FADE_EDGE,
    arrowColor: Color = Color.Unspecified,
    arrowCenter: Dp = Dp.Unspecified,
): Modifier {
    // A ScrollState that hasn't been measured yet reports "more to scroll" (its maximum is still
    // Int.MAX_VALUE): don't show fades or arrows for it, or every new row of a fast-scrolled list
    // would flash them before it knows whether it fits.
    val measured = state !is ScrollState || state.maxValue != Int.MAX_VALUE
    val start by animateFloatAsState(if (measured && state.canScrollBackward) 1f else 0f, tween(FADE_MS), label = "fadeStart")
    val end by animateFloatAsState(if (measured && state.canScrollForward) 1f else 0f, tween(FADE_MS), label = "fadeEnd")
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
                // With an arrow, the content is cleared completely under it and fades out over a wider
                // band, so the arrow never sits on top of a half-visible item.
                val arrow = arrowColor.isSpecified
                val band = if (arrow) (width * ARROW_FADE_SCALE + ARROW_CLEAR).toPx().coerceAtMost(size.width / 3f) else fade
                val clear = if (arrow) (ARROW_CLEAR.toPx() / band).coerceAtMost(0.6f) else 0f
                if (left > 0f) {
                    val edge = Color.Black.copy(alpha = 1f - left)
                    drawRect(
                        Brush.horizontalGradient(0f to edge, clear to edge, 1f to Color.Black, startX = 0f, endX = band),
                        size = Size(band, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (right > 0f) {
                    val edge = Color.Black.copy(alpha = 1f - right)
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Black, 1f - clear to edge, 1f to edge, startX = size.width - band, endX = size.width),
                        topLeft = Offset(size.width - band, 0f),
                        size = Size(band, size.height),
                        blendMode = BlendMode.DstIn,
                    )
                }
                if (arrowColor.isSpecified) {
                    val cy = if (arrowCenter.isSpecified) arrowCenter.toPx() else size.height / 2f
                    if (left > 0f) chevron(pointsLeft = true, arrowColor.copy(alpha = arrowColor.alpha * left), cy)
                    if (right > 0f) chevron(pointsLeft = false, arrowColor.copy(alpha = arrowColor.alpha * right), cy)
                }
            }
        }
}

/** A thin chevron without a tail ("<" or ">") at the left or right edge, centred at [cy]. */
private fun DrawScope.chevron(pointsLeft: Boolean, color: Color, cy: Float) {
    val h = ARROW_HEIGHT.toPx().coerceAtMost(size.height * 0.6f)
    val w = h * 0.5f
    val inset = ARROW_INSET.toPx()
    val tip = if (pointsLeft) inset else size.width - inset
    val back = if (pointsLeft) tip + w else tip - w
    val path = Path().apply {
        moveTo(back, cy - h / 2f)
        lineTo(tip, cy)
        lineTo(back, cy + h / 2f)
    }
    drawPath(path, color, style = Stroke(width = ARROW_STROKE.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Width of the fully cleared strip under an arrow. */
private val ARROW_CLEAR = 22.dp
/** With an arrow, the fade next to the cleared strip is this much wider than without one. */
private const val ARROW_FADE_SCALE = 1.6f
private val ARROW_HEIGHT = 12.dp
private val ARROW_INSET = 3.dp
private val ARROW_STROKE = 1.6.dp
private val FADE_EDGE = 24.dp
private const val FADE_MS = 200
