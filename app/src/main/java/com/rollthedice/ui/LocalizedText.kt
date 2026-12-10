package com.rollthedice.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import java.util.Locale
import kotlin.math.roundToInt

private const val LANGUAGE_FADE_MS = 360

/** What a [Text] showed in the previous language, while it fades into the new one. */
private class LanguageSwap(var locale: Locale) {
    var text: String? = null
    val from: MutableState<String?> = mutableStateOf(null)
    val progress: MutableFloatState = mutableFloatStateOf(1f)
}

/**
 * The app's text. It is Material's text, except when the language changes: then the old wording
 * fades into the new one and the text's size eases from one to the other, so whatever holds it (a
 * button, a chip, a row) changes size smoothly and is not redrawn. Any other change is immediate.
 */
@Composable
internal fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    val locale = LocalConfiguration.current.locales[0]
    val swap = remember { LanguageSwap(locale) }
    if (swap.locale != locale) {
        // Written before anything reads it in this pass, so no extra recomposition.
        swap.locale = locale
        val old = swap.text
        if (old != null && old != text) {
            swap.from.value = old
            swap.progress.floatValue = 0f
        }
    }
    swap.text = text
    LaunchedEffect(locale) {
        if (swap.from.value != null) {
            animate(0f, 1f, animationSpec = tween(LANGUAGE_FADE_MS, easing = FastOutSlowInEasing)) { v, _ ->
                swap.progress.floatValue = v
            }
            swap.from.value = null
        }
    }

    @Composable
    fun Plain(value: String, layer: Modifier, layout: ((TextLayoutResult) -> Unit)?) = MaterialText(
        value, layer, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration,
        textAlign, lineHeight, overflow, softWrap, maxLines, minLines, layout, style,
    )

    val from = swap.from.value
    if (from == null) {
        Plain(text, modifier, onTextLayout)
        return
    }
    val progress = swap.progress
    val align = textAlign ?: style.textAlign
    Layout(
        content = {
            Plain(from, Modifier.graphicsLayer { alpha = 1f - progress.floatValue }, null)
            Plain(text, Modifier.graphicsLayer { alpha = progress.floatValue }, onTextLayout)
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val old = measurables[0].measure(loose)
        val new = measurables[1].measure(loose)
        val k = progress.floatValue
        fun mix(a: Int, b: Int) = (a + (b - a) * k).roundToInt()
        val w = mix(old.width, new.width).coerceIn(constraints.minWidth, constraints.maxWidth)
        val h = mix(old.height, new.height).coerceIn(constraints.minHeight, constraints.maxHeight)
        fun x(width: Int) = when (align) {
            TextAlign.Center -> (w - width) / 2
            TextAlign.End, TextAlign.Right -> w - width
            else -> 0
        }
        layout(w, h) {
            old.placeRelative(x(old.width), 0)
            new.placeRelative(x(new.width), 0)
        }
    }
}
