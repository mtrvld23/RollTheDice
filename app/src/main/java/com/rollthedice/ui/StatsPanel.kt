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
    // Up to 12 faces fit in one row; bigger dice (D20) get rows of 10 so digits stay readable.
    val perRow = if (n <= 12) n else 10
    val twoRows = n > perRow
    val gap = when { perRow <= 6 -> 10.dp; perRow <= 10 -> 6.dp; else -> 4.dp }
    val countSize = if (perRow <= 10) 11.sp else 10.sp
    val labelSize = if (perRow <= 8) 13.sp else 12.sp
    val barArea = if (twoRows) BAR_AREA_COMPACT else BAR_AREA
    Column {
        (1..n).chunked(perRow).forEachIndexed { rowIndex, faces ->
            if (rowIndex > 0) Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.Bottom,
            ) {
                for (v in faces) key(stats.die, v) {
                    Bar(
                        value = v,
                        count = stats.faceCounts[v - 1],
                        max = max,
                        active = v == highlight,
                        barArea = barArea,
                        countSize = countSize,
                        labelSize = labelSize,
                        theme = theme,
                        modifier = Modifier.weight(1f),
                    )
                }
                // Keep column widths equal when the last row is shorter.
                repeat(perRow - faces.size) { Spacer(Modifier.weight(1f)) }
            }
        }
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

private const val BAR_AREA_COMPACT = 26f
private const val BAR_AREA = 40f

/** The app language's locale, but always with Latin digits, like every other number on screen. */
@Composable
internal fun numberLocale(): Locale {
    val base = LocalConfiguration.current.locales[0]
    return remember(base) { Locale.Builder().setLocale(base).setUnicodeLocaleKeyword("nu", "latn").build() }
}
