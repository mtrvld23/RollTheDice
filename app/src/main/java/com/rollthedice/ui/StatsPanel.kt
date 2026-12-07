package com.rollthedice.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rollthedice.R
import com.rollthedice.data.DiceStats
import java.util.Locale
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
/** Stats right above the roll area: total rolls, average and face distribution. */
@Composable
fun StatsPanel(stats: DiceStats, theme: DiceTheme, rolling: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
        Row {
            Metric(stringResource(R.string.stat_rolls, stats.die.label), stats.total.toString(), theme)
            Spacer(Modifier.width(36.dp))
            Metric(
                stringResource(R.string.stat_average),
                if (stats.total == 0) "—" else String.format(numberLocale(), "%.2f", stats.average),
                theme,
            )
        }
        Spacer(Modifier.height(14.dp))
        Distribution(stats, theme, highlight = if (rolling) null else stats.last)
    }
}

@Composable
private fun Metric(label: String, value: String, theme: DiceTheme) {
    Column {
        Caption(label, theme)
        Text(value, color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Light)
    }
}

@Composable
private fun Distribution(stats: DiceStats, theme: DiceTheme, highlight: Int?) {
    val max = stats.faceCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
    val n = stats.faceCounts.size
    val gap = if (n <= 6) 10.dp else 6.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val fitWidth = (maxWidth - gap * (n - 1)) / n
        // Columns never get narrower than MIN_COLUMN: if they don't fit (D12, D20), the chart scrolls.
        val scrollable = fitWidth < MIN_COLUMN
        val column = if (scrollable) MIN_COLUMN else fitWidth
        val scroll = rememberScrollState()
        val density = LocalDensity.current

        // After each roll, bring the rolled number's column to the middle of the visible area.
        LaunchedEffect(stats.die, stats.total) {
            val face = stats.last ?: return@LaunchedEffect
            if (!scrollable) return@LaunchedEffect
            val target = with(density) {
                ((column + gap) * (face - 1) - (maxWidth - column) / 2).toPx()
            }
            scroll.animateScrollTo(target.roundToInt().coerceIn(0, scroll.maxValue))
        }

        Row(
            Modifier
                .fillMaxWidth()
                .then(if (scrollable) Modifier.edgeFade(scroll).horizontalScroll(scroll) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.Bottom,
        ) {
            for (v in 1..n) key(stats.die, v) {
                Bar(
                    value = v,
                    count = stats.faceCounts[v - 1],
                    max = max,
                    active = v == highlight,
                    barArea = BAR_AREA,
                    countSize = 11.sp,
                    labelSize = 13.sp,
                    theme = theme,
                    modifier = Modifier.width(column),
                )
            }
        }
    }
}

/** Fades the start/end edges while there is more content to scroll to in that direction. */
private fun Modifier.edgeFade(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fade = FADE_WIDTH.toPx().coerceAtMost(size.width / 4)
            val rtl = layoutDirection == LayoutDirection.Rtl
            val fadeStart = scroll.value > 0
            val fadeEnd = scroll.value < scroll.maxValue
            val fadeLeft = if (rtl) fadeEnd else fadeStart
            val fadeRight = if (rtl) fadeStart else fadeEnd
            if (fadeLeft) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = 0f, endX = fade),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (fadeRight) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = size.width - fade, endX = size.width),
                    topLeft = Offset(size.width - fade, 0f),
                    size = Size(fade, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
@Composable
private fun Bar(
    value: Int,
    count: Int,
    max: Int,
    active: Boolean,
    barArea: Float,
    countSize: TextUnit,
    labelSize: TextUnit,
    theme: DiceTheme,
    modifier: Modifier,
) {
    val barHeight by animateDpAsState((3f + (barArea - 3f) * count / max).dp, spring(dampingRatio = 0.7f), label = "bar$value")
    val color by animateColorAsState(
        if (active) theme.accent else theme.textMuted.copy(alpha = 0.3f),
        label = "barColor$value",
    )
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(count.toString(), color = theme.textMuted, fontSize = countSize, maxLines = 1, softWrap = false)
        Spacer(Modifier.height(4.dp))
        // Each bar lives in a fixed-height box, so labels are never pushed out.
        Box(
            Modifier.fillMaxWidth().height(barArea.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(barHeight.coerceIn(0.dp, barArea.dp))
                    .clip(RoundedCornerShape(3.dp))
                    .background(color),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            value.toString(),
            color = if (active) theme.text else theme.textMuted,
            fontSize = labelSize,
            maxLines = 1,
            softWrap = false,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

private val MIN_COLUMN = 30.dp
private val FADE_WIDTH = 28.dp
private const val BAR_AREA = 40f

/** The app language's locale, but always with Latin digits, like every other number on screen. */
@Composable
internal fun numberLocale(): Locale {
    val base = LocalConfiguration.current.locales[0]
    return remember(base) { Locale.Builder().setLocale(base).setUnicodeLocaleKeyword("nu", "latn").build() }
}
