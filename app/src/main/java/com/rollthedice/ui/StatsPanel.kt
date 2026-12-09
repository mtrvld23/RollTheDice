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
import androidx.compose.foundation.layout.wrapContentWidth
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
import com.rollthedice.engine.DieRoll
import java.util.Locale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.layout
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt
/** Stats right above the roll area: total rolls, average and face distribution. */
@Composable
fun StatsPanel(
    stats: DiceStats,
    theme: DiceTheme,
    rolling: Boolean,
    history: List<List<DieRoll>>,
    onHistory: () -> Unit,
    onMatrixPlaced: (Rect) -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 18.dp)) {
        // Metrics on the start side take the free width (and wrap their captions); the matrix of
        // recent rolls sits on the end side. Its faded top row ends level with the bottom of the
        // metrics' captions (it reaches up into the free space under the achievements block), and
        // its three clear rows go on down from there; the last one hangs into the gap above the chart
        // (beside its caption), so the chart stays where it was.
        var rollsCaption by remember { mutableIntStateOf(0) }
        var averageCaption by remember { mutableIntStateOf(0) }
        val captionHeight = maxOf(rollsCaption, averageCaption)
        val rowHeight = MATRIX_ROW
        Row(verticalAlignment = Alignment.Top) {
            Row(Modifier.weight(1f)) {
                Metric(
                    stringResource(R.string.stat_rolls, stats.die.label), stats.total.toString(), theme, Modifier.weight(1f, fill = false),
                    onCaptionHeight = { rollsCaption = it },
                )
                Spacer(Modifier.width(28.dp))
                Metric(
                    stringResource(R.string.stat_average),
                    if (stats.total == 0) "—" else String.format(numberLocale(), "%.2f", stats.average),
                    theme,
                    Modifier.weight(1f, fill = false),
                    onCaptionHeight = { averageCaption = it },
                )
            }
            Spacer(Modifier.width(8.dp))
            RollMatrix(
                history, theme, onHistory, rowHeight = rowHeight, onTickerPlaced = onMatrixPlaced,
                modifier = Modifier.layout { measurable, constraints ->
                    val p = measurable.measure(constraints.copy(maxHeight = Constraints.Infinity))
                    // Where the matrix starts: one row (and its top padding) above the captions' bottom.
                    val y = captionHeight - (MATRIX_PAD / 2 + rowHeight).roundToPx()
                    layout(p.width, (p.height + y - rowHeight.roundToPx()).coerceAtLeast(0)) { p.place(0, y) }
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        Caption(stringResource(R.string.caption_distribution), theme)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.padding(end = 6.dp)) {
            Distribution(stats, theme, highlight = if (rolling) null else stats.last)
        }
    }
}

@Composable
private fun Metric(label: String, value: String, theme: DiceTheme, modifier: Modifier = Modifier, onCaptionHeight: (Int) -> Unit = {}) {
    Column(modifier) {
        Box(Modifier.onSizeChanged { onCaptionHeight(it.height) }) { Caption(label, theme) }
        Text(value, color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Light, maxLines = 1)
    }
}

@Composable
private fun Distribution(stats: DiceStats, theme: DiceTheme, highlight: Int?) {
    val max = stats.faceCounts.maxOrNull()?.coerceAtLeast(1) ?: 1
    val n = stats.faceCounts.size
    val gap = if (n <= 6) 10.dp else 6.dp
    // Above each bar: the share of rolls of that number, as a whole percentage in the app's language.
    val locale = LocalConfiguration.current.locales[0]
    val percent = remember(locale) { java.text.NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 0 } }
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
                .then(if (scrollable) Modifier.fadingEdges(scroll, width = FADE_WIDTH, arrowColor = theme.text).horizontalScroll(scroll) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.Bottom,
        ) {
            for (v in 1..n) key(stats.die, v) {
                Bar(
                    value = v,
                    count = stats.faceCounts[v - 1],
                    label = percent.format(if (stats.total == 0) 0.0 else stats.faceCounts[v - 1].toDouble() / stats.total),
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


@Composable
private fun Bar(
    value: Int,
    count: Int,
    label: String,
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
        // "100 %" may be a bit wider than a narrow column: let it spill into the gaps instead of clipping.
        Text(label, color = theme.textMuted, fontSize = countSize, maxLines = 1, softWrap = false, modifier = Modifier.wrapContentWidth(unbounded = true))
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
