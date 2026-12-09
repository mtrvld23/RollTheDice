package com.rollthedice.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.toSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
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
import com.rollthedice.engine.DieType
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

private val MATRIX_TEXT = 15.sp
internal val MATRIX_ROW = 23.dp
/** Padding around the matrix block (top + bottom). */
internal val MATRIX_PAD = 4.dp
private val MATRIX_TEXT_SMALL = 13.sp
private val MATRIX_CELL = 36.dp
/** Rows of the matrix on the main screen. */
internal const val MATRIX_ROWS = 4

/**
 * One number of the matrix as a chip, in the style of the chips of set throws: the newest one is
 * brighter, an empty place is a faint chip with a dot.
 */
@Composable
private fun MatrixCell(
    value: Int?,
    newest: Boolean,
    theme: DiceTheme,
    rowHeight: Dp = MATRIX_ROW,
    modifier: Modifier = Modifier.width(MATRIX_CELL),
    fontSize: TextUnit = if (rowHeight < MATRIX_ROW - 2.dp) MATRIX_TEXT_SMALL else MATRIX_TEXT,
) {
    Box(
        modifier
            .height(rowHeight)
            .padding(horizontal = 1.5.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(if (rowHeight < 30.dp) 6.dp else 9.dp))
            .background(theme.textMuted.copy(alpha = if (value == null) 0.04f else if (newest) 0.2f else 0.1f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            value?.toString() ?: "·",
            color = when {
                value == null -> theme.textMuted.copy(alpha = 0.35f)
                newest -> theme.text
                else -> theme.textMuted
            },
            fontSize = fontSize,
            lineHeight = fontSize,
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
    // The empty row above the first results stays blank (no dots) until the results reach it.
    if (r < 0) {
        Spacer(Modifier.width(MATRIX_CELL * columns).height(rowHeight))
        return
    }
    Row {
        for (c in 0 until columns) {
            val i = r * columns + c
            MatrixCell(entries.getOrNull(i)?.sumOf { it.value }, newest = n > 0 && i == n - 1, theme, rowHeight)
        }
    }
}

/** The matrix itself: [MATRIX_ROWS] rows of three, the top one faded. */
@Composable
private fun MatrixTicker(entries: List<List<DieRoll>>, theme: DiceTheme, rowHeight: Dp, modifier: Modifier = Modifier) {
    // One empty row goes first, so the results start in the first row under the faded one;
    // only once the clear rows are full does the oldest one move up into the fade.
    RowTicker((entries.size + 2) / 3 + 1, MATRIX_ROWS, rowHeight, modifier.width(MATRIX_CELL * 3).fadeTop(rowHeight)) { r ->
        MatrixRow(entries, r - 1, 3, theme, rowHeight)
    }
}

/**
 * The last results of a single die as a 3-column matrix of [MATRIX_ROWS] rows, newest at the bottom.
 * Tap unfolds the history. [onTickerPlaced] tells where its rows are (in window pixels).
 */
@Composable
fun RollMatrix(
    entries: List<List<DieRoll>>,
    theme: DiceTheme,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rowHeight: Dp = MATRIX_ROW,
    onTickerPlaced: (Rect) -> Unit = {},
) {
    val description = stringResource(R.string.history_title)
    Box(
        modifier
            .clickable(onClick = onClick, onClickLabel = description, role = Role.Button)
            .padding(horizontal = 6.dp, vertical = MATRIX_PAD / 2),
    ) {
        MatrixTicker(entries, theme, rowHeight, Modifier.onGloballyPositioned { onTickerPlaced(Rect(it.positionInRoot(), it.size.toSize())) })
    }
}
/**
 * For sets: the last throws as rows of (die, value) chips, newest at the bottom. Like a table, the rows
 * scroll sideways together if they don't fit. Tap unfolds the history.
 */
@Composable
fun SetRollRows(
    entries: List<List<DieRoll>>,
    theme: DiceTheme,
    onClick: () -> Unit,
    /** The sideways scroll all the rows share, so they move together like the rows of a table. */
    scroll: ScrollState,
    modifier: Modifier = Modifier,
    /** Where the rows are on screen (in window pixels). */
    onRowsPlaced: (Rect) -> Unit = {},
) {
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
            .padding(vertical = 4.dp),
    ) {
        // The rows span the whole width (their numbers and sums keep to the screen margins), so the
        // unfolded history can lay the same rows over them.
        Row(Modifier.fillMaxWidth().padding(horizontal = ROW_EDGE), verticalAlignment = Alignment.CenterVertically) {
            Caption(stringResource(R.string.caption_history), theme)
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty()) {
                Text(throwCount(entries.size), color = theme.textMuted, fontSize = 12.sp, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        if (entries.isEmpty()) {
            Box(
                Modifier.fillMaxWidth().height(SET_ROW * SET_ROWS).onGloballyPositioned { c -> onRowsPlaced(Rect(c.positionInRoot(), c.size.toSize())) }.padding(horizontal = ROW_EDGE),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(stringResource(R.string.history_empty), color = theme.textMuted, fontSize = 13.sp)
            }
        } else {
            RowTicker(
                entries.size, SET_ROWS, SET_ROW,
                Modifier.fillMaxWidth().onGloballyPositioned { c -> onRowsPlaced(Rect(c.positionInRoot(), c.size.toSize())) },
            ) { r ->
                val e = entries.getOrNull(r) ?: return@RowTicker
                ThrowRow(e, theme, active = r == entries.size - 1, backdrop = theme.background, scroll = scroll)
            }
        }
    }
}

/** "12 rolls" in the app language (digits are Latin, like every number on screen). */
@Composable
private fun throwCount(n: Int): String = pluralStringResource(R.plurals.history_count, n, n.toString())

private const val SET_ROWS = 3
private val SET_ROW = 52.dp

/**
 * One throw across the whole width: chips of (die, value), scrolling sideways if they don't fit.
 * Its sum stays at the end, its right edge as far from the screen's edge as the first chip's left
 * edge ([edge]); in the full history its [number] sits in the start margin. Both are always visible
 * and shade the chips that scroll under them (with the [backdrop] color the row is drawn on).
 */
@Composable
private fun ThrowRow(
    rolls: List<DieRoll>,
    theme: DiceTheme,
    active: Boolean,
    backdrop: Color,
    scroll: ScrollState,
    number: Int? = null,
    edge: Dp = ROW_EDGE,
) {
    // Long throws get narrower chips, so more of the row is visible at once.
    val compact = rolls.size > COMPACT_FROM
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The shades reach over the chips only where chips are hidden under them.
    val startTail by animateFloatAsState(if (scroll.value > 0) 1f else 0f, tween(200), label = "rowStartShade")
    val endTail by animateFloatAsState(if (scroll.maxValue in 1 until Int.MAX_VALUE && scroll.value < scroll.maxValue) 1f else 0f, tween(200), label = "rowEndShade")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Chips that leave room stretch evenly up to the sum; those that don't fit scroll.
        val gap = if (compact) 3.dp else 5.dp
        val bases = rolls.map { chipWidth(it.die, compact) }
        val natural = bases.fold(0.dp) { a, b -> a + b } + gap * (rolls.size - 1).coerceAtLeast(0)
        // A pixel of slack, so rounding never makes stretched chips a hair too wide (which would let
        // the row scroll and shade the sum).
        val extra = if (rolls.isEmpty()) 0.dp else ((maxWidth - edge * 2 - SUM_WIDTH - natural - 1.dp) / rolls.size).coerceAtLeast(0.dp)
        Row(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth()
                .horizontalScroll(scroll)
                .padding(start = edge, end = edge + SUM_WIDTH),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // One layout for the whole row: side by side only if every chip has the room.
            val inLine = rolls.indices.all { bases[it] + extra >= HORIZONTAL_CHIP }
            rolls.forEachIndexed { i, r -> RollChip(r, theme, active, compact, width = bases[i] + extra, inLine = inLine) }
        }
        // The start: the margin (with the throw's number), and a shade once the row is scrolled.
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .width(edge + SHADE)
                .fillMaxHeight()
                .drawBehind {
                    val solid = edge.toPx()
                    val brush = Brush.horizontalGradient(
                        listOf(backdrop.copy(alpha = backdrop.alpha * startTail), backdrop.copy(alpha = 0f)),
                        startX = solid, endX = size.width,
                    )
                    val draw: () -> Unit = {
                        drawRect(backdrop, size = Size(solid, size.height))
                        drawRect(brush, topLeft = Offset(solid, 0f), size = Size(size.width - solid, size.height))
                    }
                    if (rtl) scale(-1f, 1f) { draw() } else draw()
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            if (number != null) RowNumber(number, theme, Modifier.width(edge - NUMBER_GAP))
        }
        // The end: the sum of the throw.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(SHADE + SUM_WIDTH + edge)
                .fillMaxHeight()
                .drawBehind {
                    val tail = SHADE.toPx()
                    val brush = Brush.horizontalGradient(
                        listOf(backdrop.copy(alpha = 0f), backdrop.copy(alpha = backdrop.alpha * endTail)),
                        startX = 0f, endX = tail,
                    )
                    val draw: () -> Unit = {
                        drawRect(brush, size = Size(tail, size.height))
                        drawRect(backdrop, topLeft = Offset(tail, 0f), size = Size(size.width - tail, size.height))
                    }
                    if (rtl) scale(-1f, 1f) { draw() } else draw()
                },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Column(Modifier.padding(end = edge), horizontalAlignment = Alignment.End) {
                Text("Σ", color = theme.textMuted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1)
                Text(
                    rolls.sumOf { it.value }.toString(),
                    color = if (active) theme.text else theme.textMuted,
                    fontSize = 20.sp,
                    lineHeight = 23.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** The screen margin: where the first chip of a throw row starts and its sum ends. */
internal val ROW_EDGE = 24.dp
/** Space between the throw number (in the start margin) and the first chip. */
private val NUMBER_GAP = 5.dp
/** Room for the sum at the end of a throw row. */
private val SUM_WIDTH = 40.dp
/** The gradient between the number or sum and the chips scrolling under it. */
private val SHADE = 14.dp
/**
 * The number of a throw (or of the first throw of a row) in the start margin of the full history,
 * end-aligned. Longer numbers get a smaller size, so up to 4 digits fit the margin; even longer ones
 * reach further into the margin rather than being cut.
 */
@Composable
private fun RowNumber(n: Int, theme: DiceTheme, modifier: Modifier) {
    val text = n.toString()
    val size = when (text.length) {
        in 0..2 -> 10.sp
        3 -> 9.sp
        4 -> 8.sp
        else -> 7.sp
    }
    Text(
        text,
        color = theme.textMuted,
        fontSize = size,
        letterSpacing = if (text.length > 3) (-0.3).sp else 0.sp,
        maxLines = 1,
        softWrap = false,
        textAlign = TextAlign.End,
        modifier = modifier.wrapContentWidth(Alignment.End, unbounded = true),
    )
}

/**
 * The die name above its result, so a chip takes little width. Its width depends only on the die
 * (wider for dice with two-digit results), so the chips of one die line up in a column from row to row.
 */
@Composable
fun RollChip(
    roll: DieRoll,
    theme: DiceTheme,
    active: Boolean,
    compact: Boolean = false,
    width: Dp = chipWidth(roll.die, compact),
    inLine: Boolean = width >= HORIZONTAL_CHIP,
) {
    val value = @Composable {
        Text(
            roll.value.toString(),
            color = if (active) theme.text else theme.textMuted,
            fontSize = 20.sp,
            lineHeight = 23.sp,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
        )
    }
    val chip = Modifier
        .width(width)
        .height(CHIP_HEIGHT)
        .clip(RoundedCornerShape(if (compact) 7.dp else 9.dp))
        .background(theme.textMuted.copy(alpha = if (active) 0.18f else 0.1f))
    // A chip stretched wide enough has the die and its number side by side.
    if (inLine) {
        Row(chip, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text(roll.die.label, color = theme.textMuted, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
            Spacer(Modifier.width(7.dp))
            value()
        }
    } else {
        Column(chip, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(roll.die.label, color = theme.textMuted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false)
            value()
        }
    }
}

/** The width of a die's chip in a throw row: wider for dice with two-digit results. */
private fun chipWidth(die: DieType, compact: Boolean): Dp {
    val wide = die.sides >= 10
    return if (compact) (if (wide) 34.dp else 30.dp) else (if (wide) 44.dp else 40.dp)
}

/** A chip in the history: the die's name over its number (2 + 13 + 23 + 2 dp). */
private val CHIP_HEIGHT = 40.dp
/** From this width a chip shows the die and the number in one line. */
private val HORIZONTAL_CHIP = 72.dp

/** Throws with more dice than this get compact chips. */
private const val COMPACT_FROM = 5


/**
 * A thin scrollbar at the end edge of a lazy list whose items are all the same height, shown while
 * the list is longer than its view.
 */
private fun Modifier.lazyScrollbar(state: LazyListState, color: Color, inset: Dp = 0.dp): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val first = info.visibleItemsInfo.firstOrNull() ?: return@drawWithContent
    val item = first.size.toFloat().takeIf { it > 0f } ?: return@drawWithContent
    val view = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val total = item * info.totalItemsCount
    if (total <= view + 1f) return@drawWithContent
    val offset = (state.firstVisibleItemIndex * item + state.firstVisibleItemScrollOffset).coerceIn(0f, total - view)
    val thumb = (view * view / total).coerceAtLeast(24.dp.toPx())
    val y = (view - thumb) * offset / (total - view)
    val w = 3.dp.toPx()
    val gap = inset.toPx()
    val x = if (layoutDirection == LayoutDirection.Rtl) gap else size.width - w - gap
    drawRoundRect(color, Offset(x, y), Size(w, thumb), CornerRadius(w / 2))
}

/** Fades the top [height] of the content out, so the oldest row reads as leaving. */
private fun Modifier.fadeTop(height: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = height.toPx().coerceAtMost(size.height)
        drawRect(
            Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.15f), h to Color.Black, startY = 0f, endY = h),
            blendMode = BlendMode.DstIn,
        )
    }

/** Bin icon; it asks in a dialog before clearing the history of [name]. */
@Composable
private fun ClearHistoryButton(theme: DiceTheme, name: String, onClear: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val description = stringResource(R.string.cd_history_clear)
    Box(
        Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClickLabel = description) { confirm = true }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.Delete, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(20.dp))
    }
    if (confirm) {
        ConfirmDialog(
            theme,
            title = stringResource(R.string.history_clear_title),
            message = stringResource(R.string.history_clear_message, name),
            action = stringResource(R.string.history_clear_action),
            onConfirm = { confirm = false; onClear() },
            onDismiss = { confirm = false },
        )
    }
}

/**
 * The full history, unfolded on the main screen over the area under the title bar. At [progress] 0 it
 * is just the rows of the compact block ([compact], in pixels within this panel); as it grows to 1 the
 * background spreads up over the rank and achievements, sideways if the block is narrower than the
 * screen, and down over the dice; the older rows come into view above, the title comes down from the
 * top ([nameLine], a set's name, moves down under it) and the collapse button appears at the bottom.
 * The rows ([row], [rows] of [rowHeight]) are laid out like the compact ones, at the same places
 * across the screen, the newest last; they hang from the top, so a short history leaves the bottom free. Where they can't match the compact block exactly,
 * [compactContent] (a copy of it) fades out while they fade in. The 3D scene under it is left as it is.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HistoryPanel(
    count: Int,
    clearName: String,
    theme: DiceTheme,
    progress: () -> Float,
    compact: Rect,
    /** The rows of each hundred results, oldest hundred first. */
    blocks: List<Int>,
    rowHeight: Dp,
    nameLine: (@Composable () -> Unit)?,
    compactContent: (@Composable () -> Unit)?,
    onClear: () -> Unit,
    onCollapse: () -> Unit,
    /** Row [r] of hundred [block]. */
    row: @Composable (block: Int, r: Int) -> Unit,
) {
    val rows = blocks.sum()
    // Past a hundred results each hundred gets a strip with its numbers, which stays pinned at the
    // top while its rows scroll under it.
    val headers = blocks.size > 1
    val headerCount = if (headers) blocks.size else 0
    var headerHeight by remember { mutableIntStateOf(0) }
    var listTop by remember { mutableFloatStateOf(0f) }
    var listHeight by remember { mutableFloatStateOf(0f) }
    val backdrop = theme.background
    // Clearing: the rows fold away one after another from the top, then the history closes and
    // empties. Until the panel is gone it shows no "empty" note.
    val clearing = remember { Animatable(0f) }
    var cleared by remember { mutableStateOf(false) }
    var clearFrom by remember { mutableIntStateOf(0) }
    var clearSpan by remember { mutableIntStateOf(1) }
    val scope = rememberCoroutineScope()
    // With a copy of the compact block, the rows only show once it has faded out a little.
    fun rowsAlpha(p: Float) = if (compactContent == null) 1f else ((p - 0.08f) / 0.4f).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxSize()
            // Touches never reach the dice under the panel.
            .pointerInput(Unit) { detectTapGestures { } }
            .drawWithContent {
                val p = progress()
                // The top edge runs ahead a little, so the title area is covered before the name
                // line coming down reaches the old one.
                val q = 1f - (1f - p) * (1f - p)
                val top = compact.top * (1f - q)
                val bottom = compact.bottom + (size.height - compact.bottom) * p
                val left = compact.left.coerceIn(0f, size.width) * (1f - q)
                val right = compact.right.coerceIn(0f, size.width) + (size.width - compact.right.coerceIn(0f, size.width)) * q
                clipRect(left = left, top = top, right = right, bottom = bottom) {
                    drawRect(backdrop)
                    this@drawWithContent.drawContent()
                }
            },
    ) {
        if (compactContent != null) {
            Box(
                Modifier
                    .offset { IntOffset(compact.left.roundToInt(), compact.top.roundToInt()) }
                    .graphicsLayer { alpha = 1f - rowsAlpha(progress()) },
            ) { compactContent() }
        }
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (rows + headerCount - 1).coerceAtLeast(0))
        // Folding back while scrolled to older rows: the list glides back to the newest ones on the way,
        // so they land where the compact block shows them.
        val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
        LaunchedEffect(state) {
            var last = progress()
            var gliding = false
            snapshotFlow { progress() }.collect { p ->
                if (p < last && !gliding && rows > 0) {
                    gliding = true
                    launch {
                        val end = rows + headerCount - 1
                        // Far away: jump to a screen above the end first, so the glide stays short.
                        val shown = state.layoutInfo.visibleItemsInfo.size
                        val near = (end - shown * 2).coerceAtLeast(0)
                        if (state.firstVisibleItemIndex < near) state.scrollToItem(near)
                        val info = state.layoutInfo
                        val tail = info.visibleItemsInfo.lastOrNull()
                        if (tail != null) {
                            val rest = (end - tail.index) * rowPx + (tail.offset + tail.size - info.viewportEndOffset)
                            if (rest > 0.5f) state.animateScrollBy(rest, tween(HISTORY_GLIDE_MS, easing = FastOutSlowInEasing))
                        }
                    }
                }
                if (p > last) gliding = false
                last = p
            }
        }
        // How far item [i] of the list has folded away while clearing: each starts a little after the one above it.
        fun folded(i: Int): Float {
            val c = clearing.value
            if (c == 0f) return 0f
            val k = (i - clearFrom).coerceIn(0, clearSpan)
            return (c * (1f + CLEAR_STAGGER) - CLEAR_STAGGER * k / clearSpan).coerceIn(0f, 1f)
        }
        Column(Modifier.fillMaxSize()) {
            // The title comes down from above; a set's name moves down under it.
            Column(Modifier.graphicsLayer { translationY = -headerHeight * (1f - progress()) }) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { headerHeight = it.height }
                        .graphicsLayer { alpha = progress() }
                        .padding(start = ROW_EDGE, end = 12.dp, top = 2.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.history_title), color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Light, maxLines = 1)
                        Text(throwCount(count), color = theme.textMuted, fontSize = 12.sp, maxLines = 1)
                    }
                    if (count > 0 && !cleared) ClearHistoryButton(theme, clearName) {
                        if (clearing.value == 0f && !clearing.isRunning) scope.launch {
                            clearFrom = state.firstVisibleItemIndex
                            clearSpan = state.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
                            clearing.animateTo(1f, tween(CLEAR_MS, easing = FastOutSlowInEasing))
                            cleared = true
                            onCollapse()
                            onClear()
                        }
                    }
                }
                if (nameLine != null) {
                    nameLine()
                    Spacer(Modifier.height(8.dp))
                }
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { c -> listTop = c.positionInParent().y; listHeight = c.size.height.toFloat() }
                    // The rows hang from the top of the list, so a short history leaves the space free
                    // at the bottom. Folded, the newest rows sit right where the compact block shows them.
                    .graphicsLayer {
                        val rowsBottom = listTop + minOf(listHeight, rows * rowHeight.toPx() + headerCount * HUNDRED_STRIP.toPx())
                        translationY = (compact.bottom - rowsBottom) * (1f - progress())
                        alpha = rowsAlpha(progress())
                    },
            ) {
                if (rows == 0 && !cleared) {
                    Text(
                        stringResource(R.string.history_empty),
                        color = theme.textMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.TopStart).padding(horizontal = ROW_EDGE, vertical = 16.dp),
                    )
                } else if (rows > 0) {
                    LazyColumn(
                        Modifier
                            .fillMaxSize()
                            .lazyScrollbar(state, theme.textMuted.copy(alpha = 0.45f), inset = 8.dp)
                            .fadingEdges(state, vertical = true),
                        state = state,
                        verticalArrangement = Arrangement.Top,
                    ) {
                        var base = 0
                        blocks.forEachIndexed { b, n ->
                            if (headers) {
                                val first = b * HUNDRED + 1
                                val at = base
                                stickyHeader(key = "h$b") { Box(Modifier.foldAway { folded(at) }) { HundredStrip(first, first + HUNDRED - 1, theme) } }
                                base += 1
                            }
                            val start = base
                            items(n, key = { r -> "r$b-$r" }) { r ->
                                Box(
                                    Modifier.foldAway { folded(start + r) }.fillMaxWidth().height(rowHeight),
                                    contentAlignment = Alignment.CenterStart,
                                ) { row(b, r) }
                            }
                            base += n
                        }
                    }
                }
            }
            CollapseButton(theme, Modifier.graphicsLayer { alpha = progress() }, onCollapse)
        }
    }
}

/** Folds content away by [amount] (0 to 1): its height shrinks to nothing as it fades and shrinks. */
private fun Modifier.foldAway(amount: () -> Float): Modifier = this
    .layout { m, c ->
        val p = m.measure(c)
        val h = (p.height * (1f - amount())).roundToInt()
        layout(p.width, h) { p.placeRelative(0, (h - p.height) / 2) }
    }
    .graphicsLayer {
        val a = amount()
        alpha = 1f - a
        scaleX = 1f - 0.12f * a
        scaleY = 1f - 0.5f * a
    }

private const val CLEAR_MS = 560
private const val HISTORY_GLIDE_MS = 320
private const val CLEAR_STAGGER = 0.7f

/** The strip over a hundred results of the full history: their numbers, pinned at the top while they scroll. */
@Composable
private fun HundredStrip(first: Int, last: Int, theme: DiceTheme) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(HUNDRED_STRIP)
            .background(theme.background)
            .padding(horizontal = ROW_EDGE),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$first–$last",
            color = theme.textMuted,
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            maxLines = 1,
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(theme.textMuted.copy(alpha = 0.25f)))
    }
}

private val HUNDRED_STRIP = 28.dp

/** How many of [n] results fall in each hundred: 100 for each but the last. */
private fun hundreds(n: Int): List<Int> = if (n == 0) emptyList() else List((n - 1) / HUNDRED + 1) { b -> minOf(HUNDRED, n - b * HUNDRED) }

/** Results per strip of the full history. */
private const val HUNDRED = 100

/**
 * A set's full history: the same rows as the compact block (one per throw, with its number in the
 * start margin and its sum at the end), sharing its sideways [scroll].
 */
@Composable
fun SetHistoryPanel(
    entries: List<List<DieRoll>>,
    name: String,
    theme: DiceTheme,
    progress: () -> Float,
    compact: Rect,
    scroll: ScrollState,
    nameLine: @Composable () -> Unit,
    onClear: () -> Unit,
    onCollapse: () -> Unit,
) {
    HistoryPanel(
        entries.size, name, theme, progress, compact, hundreds(entries.size), SET_ROW,
        nameLine = nameLine, compactContent = null, onClear = onClear, onCollapse = onCollapse,
    ) { b, r ->
        val i = b * HUNDRED + r
        ThrowRow(entries[i], theme, active = i == entries.lastIndex, backdrop = theme.background, scroll = scroll, number = i + 1)
    }
}

/**
 * A die's full history: the chips of the matrix in as many columns as the screen's width takes. The
 * three columns of the compact matrix stay where they are and the table widens towards the start
 * over the stats and the rank. Rows are aligned so that the newest result stays in its place in the
 * matrix; the number of the first result of each row is in the start margin.
 */
@Composable
fun DieHistoryPanel(
    entries: List<List<DieRoll>>,
    name: String,
    theme: DiceTheme,
    progress: () -> Float,
    compact: Rect,
    onClear: () -> Unit,
    onCollapse: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = ((maxWidth - ROW_EDGE * 2) / MATRIX_CELL).toInt().coerceAtLeast(3)
        val margin = maxWidth - ROW_EDGE - MATRIX_CELL * columns
        val n = entries.size
        // Each hundred starts a row of its own. In the last one, the first result goes where the
        // newest one lands in its column of the matrix (the matrix's three columns are the last three
        // of the table); earlier hundreds start at the first column.
        val sizes = hundreds(n)
        val shifts = sizes.indices.map { b ->
            if (b < sizes.lastIndex) 0 else Math.floorMod(columns - 3 + (n - 1) % 3 - (n - 1 - b * HUNDRED) % columns, columns)
        }
        val blocks = sizes.indices.map { b -> (sizes[b] - 1 + shifts[b]) / columns + 1 }
        HistoryPanel(
            n, name, theme, progress, compact, blocks, MATRIX_ROW,
            nameLine = null,
            compactContent = { MatrixTicker(entries, theme, MATRIX_ROW) },
            onClear = onClear, onCollapse = onCollapse,
        ) { b, r ->
            val end = b * HUNDRED + sizes[b]
            val first = b * HUNDRED + r * columns - shifts[b]
            Box(Modifier.fillMaxWidth()) {
                RowNumber(first.coerceAtLeast(b * HUNDRED) + 1, theme, Modifier.align(Alignment.CenterStart).width(margin - NUMBER_GAP))
                Row(Modifier.align(Alignment.CenterEnd).padding(end = ROW_EDGE)) {
                    for (c in 0 until columns) {
                        val i = first + c
                        val e = if (i >= b * HUNDRED && i < end) entries.getOrNull(i) else null
                        if (e == null) Spacer(Modifier.width(MATRIX_CELL).height(MATRIX_ROW))
                        else MatrixCell(e.sumOf { it.value }, newest = i == n - 1, theme)
                    }
                }
            }
        }
    }
}

/** "Collapse" with an arrow up (the history folds back up into its block), across the bottom of the unfolded history. */
@Composable
internal fun CollapseButton(theme: DiceTheme, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = ROW_EDGE, vertical = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            // Filled like the chips of earlier throws.
            .background(theme.textMuted.copy(alpha = 0.1f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.history_collapse), color = theme.text, fontSize = 15.sp)
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Rounded.ExpandLess, contentDescription = null, tint = theme.text, modifier = Modifier.size(20.dp))
    }
}