package com.rollthedice.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rollthedice.R
import com.rollthedice.engine.DieRoll
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Vertical "ticker" of rows clipped to [visibleRows]: rows fill from the top; once full, every new
 * row slides the block up, the top row disappearing behind the upper edge.
 * @param rowCount total number of rows; [row] draws row i (0 = oldest).
 */
@Composable
private fun RowTicker(
    rowCount: Int,
    visibleRows: Int,
    rowHeight: Dp,
    modifier: Modifier,
    row: @Composable (Int) -> Unit,
) {
    val density = LocalDensity.current
    val rowPx = with(density) { rowHeight.toPx() }
    val first = max(0, rowCount - visibleRows)
    // One extra row above the visible ones, so it can slide out instead of vanishing.
    val start = max(0, first - 1)
    val top = remember { Animatable(first.toFloat()) }
    LaunchedEffect(first) {
        if (abs(first - top.value) <= 1.01f) top.animateTo(first.toFloat(), tween(320))
        else top.snapTo(first.toFloat())
    }
    Box(modifier.height(rowHeight * visibleRows).clipToBounds()) {
        Column(
            Modifier
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .offset { IntOffset(0, (-(top.value - start) * rowPx).roundToInt()) },
        ) {
            for (r in start until max(rowCount, visibleRows)) {
                Box(Modifier.height(rowHeight), contentAlignment = Alignment.CenterStart) { row(r) }
            }
        }
    }
}

private val MATRIX_TEXT = 13.sp
internal val MATRIX_ROW = 23.dp
/** Padding around the matrix block (top + bottom). */
internal val MATRIX_PAD = 4.dp
private val MATRIX_TEXT_SMALL = 11.sp
private val MATRIX_CELL = 34.dp

/** One number of the matrix; the newest one is highlighted, an empty place shows a dot. */
@Composable
private fun MatrixCell(value: Int?, newest: Boolean, theme: DiceTheme, rowHeight: Dp = MATRIX_ROW) {
    Box(
        Modifier
            .width(MATRIX_CELL)
            .height(rowHeight)
            .padding(1.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (newest) theme.textMuted.copy(alpha = 0.2f) else theme.surface.copy(alpha = 0f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            value?.toString() ?: "·",
            color = when {
                value == null -> theme.textMuted.copy(alpha = 0.35f)
                newest -> theme.text
                else -> theme.textMuted
            },
            fontSize = if (rowHeight < MATRIX_ROW - 2.dp) MATRIX_TEXT_SMALL else MATRIX_TEXT,
            lineHeight = if (rowHeight < MATRIX_ROW - 2.dp) MATRIX_TEXT_SMALL else MATRIX_TEXT,
            fontWeight = if (newest) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Row [r] of a matrix with [columns] cells; results are laid out from the start, oldest first. */
@Composable
private fun MatrixRow(entries: List<List<DieRoll>>, r: Int, columns: Int, theme: DiceTheme, rowHeight: Dp = MATRIX_ROW) {
    val n = entries.size
    Row {
        for (c in 0 until columns) {
            val i = r * columns + c
            MatrixCell(entries.getOrNull(i)?.sumOf { it.value }, newest = i == n - 1, theme, rowHeight)
        }
    }
}

/**
 * The last 9 results of a single die as a 3×3 matrix, newest at the bottom right. Tap opens the history.
 * [rowHeight] lets the screen fit the matrix to the height of the block next to it.
 */
@Composable
fun RollMatrix(entries: List<List<DieRoll>>, theme: DiceTheme, onClick: () -> Unit, modifier: Modifier = Modifier, rowHeight: Dp = MATRIX_ROW) {
    val description = stringResource(R.string.history_title)
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick, onClickLabel = description, role = Role.Button)
            .padding(horizontal = 6.dp, vertical = MATRIX_PAD / 2),
    ) {
        RowTicker((entries.size + 2) / 3, 3, rowHeight, Modifier.width(MATRIX_CELL * 3)) { r ->
            MatrixRow(entries, r, 3, theme, rowHeight)
        }
    }
}

/**
 * For sets: the last throws as rows of (die, value) chips, newest at the bottom; each row scrolls
 * horizontally if it doesn't fit. Tap opens the history.
 */
@Composable
fun SetRollRows(entries: List<List<DieRoll>>, theme: DiceTheme, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.history_title)
    Column(
        modifier
            .fillMaxWidth()
            // Tappable without a highlight: the block is part of the screen, not a button.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = description,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 24.dp, vertical = 4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Caption(stringResource(R.string.caption_history), theme)
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                Text(throwCount(entries.size), color = theme.textMuted, fontSize = 12.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        if (entries.isEmpty()) {
            Box(Modifier.height(SET_ROW * SET_ROWS), contentAlignment = Alignment.CenterStart) {
                Text(stringResource(R.string.history_empty), color = theme.textMuted, fontSize = 13.sp)
            }
        } else {
            RowTicker(entries.size, SET_ROWS, SET_ROW, Modifier.fillMaxWidth()) { r ->
                val e = entries.getOrNull(r) ?: return@RowTicker
                ThrowRow(e, theme, active = r == entries.size - 1)
            }
        }
    }
}

/** "12 rolls" in the app language (digits are Latin, like every number on screen). */
@Composable
private fun throwCount(n: Int): String = pluralStringResource(R.plurals.history_count, n, n.toString())

private const val SET_ROWS = 4
private val SET_ROW = 44.dp

/** One throw: chips of (die, value); scrolls sideways if they don't fit. */
@Composable
private fun ThrowRow(rolls: List<DieRoll>, theme: DiceTheme, active: Boolean) {
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().fadingEdges(scroll, width = 18.dp).horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (r in rolls) RollChip(r, theme, active)
    }
}

/** The die name above its result, so a chip takes little width. */
@Composable
fun RollChip(roll: DieRoll, theme: DiceTheme, active: Boolean) {
    Column(
        Modifier
            .widthIn(min = 34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(theme.textMuted.copy(alpha = if (active) 0.18f else 0.1f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(roll.die.label, color = theme.textMuted, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1, softWrap = false)
        Text(
            roll.value.toString(),
            color = if (active) theme.text else theme.textMuted,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private const val HISTORY_COLUMNS = 6

/**
 * Full history of the current die or set. A single die shows the same matrix as on the main screen,
 * only wider and taller; a set shows its throw rows. Newest at the bottom, scrolled there on open.
 */
@Composable
fun HistoryDialog(entries: List<List<DieRoll>>, label: String, isSet: Boolean, theme: DiceTheme, onDismiss: () -> Unit) {
    DialogCard(theme, onDismiss) {
        Text(stringResource(R.string.history_title), color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Light)
        Spacer(Modifier.height(6.dp))
        Text("$label · ${throwCount(entries.size)}", color = theme.textMuted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        if (entries.isEmpty()) {
            Text(stringResource(R.string.history_empty), color = theme.textMuted, fontSize = 14.sp)
            return@DialogCard
        }
        if (isSet) {
            val state = rememberLazyListState(initialFirstVisibleItemIndex = entries.lastIndex)
            LazyColumn(Modifier.heightIn(max = 460.dp).fadingEdges(state, vertical = true), state = state) {
                items(entries.size) { i ->
                    Box(Modifier.height(SET_ROW), contentAlignment = Alignment.CenterStart) {
                        ThrowRow(entries[i], theme, active = i == entries.lastIndex)
                    }
                }
            }
        } else {
            val rows = (entries.size + HISTORY_COLUMNS - 1) / HISTORY_COLUMNS
            val state = rememberLazyListState(initialFirstVisibleItemIndex = rows - 1)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                LazyColumn(Modifier.heightIn(max = 460.dp).fadingEdges(state, vertical = true), state = state) {
                    items((0 until rows).toList()) { r -> MatrixRow(entries, r, HISTORY_COLUMNS, theme) }
                }
            }
        }
    }
}
