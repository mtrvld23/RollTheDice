package com.rollthedice.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.rollthedice.engine.DiceSet
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rollthedice.R
import com.rollthedice.engine.DieType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Die picker: tiles D4…D20 work like checkboxes with a count each (up to [DiceSet.MAX_DICE] dice in all).
 * One die selects it as before; several dice make a set, which is saved and listed below.
 */
@Composable
fun DicePickerDialog(
    theme: DiceTheme,
    die: DieType,
    activeSet: DiceSet?,
    sets: List<DiceSet>,
    onSelectDie: (DieType) -> Unit,
    onSelectSet: (DiceSet) -> Unit,
    onDeleteSet: (DiceSet) -> Unit,
    onDismiss: () -> Unit,
) {
    val counts = remember {
        mutableStateMapOf<DieType, Int>().apply {
            if (activeSet != null) DieType.entries.forEach { if (activeSet.count(it) > 0) put(it, activeSet.count(it)) } else put(die, 1)
        }
    }
    val total = counts.values.sum()
    val full = total >= DiceSet.MAX_DICE
    fun set(type: DieType, value: Int) {
        val v = value.coerceIn(0, counts.getOrElse(type) { 0 } + DiceSet.MAX_DICE - total)
        if (v == 0) counts.remove(type) else counts[type] = v
    }
    val chosenSet = DiceSet.of(counts)
    val single = counts.entries.singleOrNull()?.takeIf { it.value == 1 }?.key

    DialogCard(theme, onDismiss) {
      val listScroll = rememberScrollState()
      Column(Modifier.fadingEdges(listScroll, vertical = true).verticalScroll(listScroll)) {
        Caption(stringResource(R.string.caption_die), theme)
        Spacer(Modifier.height(16.dp))
        DieType.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { d ->
                    val n = counts[d] ?: 0
                    DieTile(
                        d, n, canAdd = !full, theme, Modifier.weight(1f),
                        onToggle = { set(d, if (n == 0) 1 else 0) },
                        onCount = { set(d, it) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        Text(
            stringResource(R.string.dice_count, total, DiceSet.MAX_DICE),
            color = if (full) theme.text else theme.textMuted,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(12.dp))
        val isSaved = chosenSet != null && chosenSet in sets
        PrimaryButton(
            text = stringResource(if (chosenSet != null && !isSaved) R.string.set_create else R.string.dice_select),
            enabled = single != null || chosenSet != null,
            theme = theme,
        ) {
            when {
                single != null -> onSelectDie(single)
                chosenSet != null -> onSelectSet(chosenSet)
            }
            onDismiss()
        }
        if (sets.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            Caption(stringResource(R.string.caption_sets), theme)
            Spacer(Modifier.height(10.dp))
            sets.forEach { s ->
                SetRow(s, s == activeSet, theme, onSelect = { onSelectSet(s); onDismiss() }, onDelete = { onDeleteSet(s) })
                Spacer(Modifier.height(8.dp))
            }
        }
      }
    }
}

@Composable
private fun DieTile(
    die: DieType,
    count: Int,
    canAdd: Boolean,
    theme: DiceTheme,
    modifier: Modifier,
    onToggle: () -> Unit,
    onCount: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val selected = count > 0
    Column(
        modifier
            .clip(shape)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) theme.accent else theme.textMuted.copy(alpha = 0.25f),
                shape,
            )
            .toggleable(value = selected, enabled = selected || canAdd, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(top = 12.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DieGlyph(die, if (selected) theme.text else theme.textMuted.copy(alpha = if (canAdd) 1f else 0.5f), Modifier.size(32.dp))
        Spacer(Modifier.height(6.dp))
        Text(
            die.label,
            color = if (selected) theme.text else theme.textMuted,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
        // Count stepper; for an unselected die the row keeps its height so the grid doesn't jump.
        Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                StepButton("−", stringResource(R.string.cd_fewer, die.label), true, theme) { onCount(count - 1) }
                Text(count.toString(), color = theme.text, fontSize = 14.sp, modifier = Modifier.widthIn(min = 18.dp), textAlign = TextAlign.Center)
                StepButton("+", stringResource(R.string.cd_more, die.label), canAdd, theme) { onCount(count + 1) }
            }
        }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, theme: DiceTheme, onClick: () -> Unit) {
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = if (enabled) theme.text else theme.textMuted.copy(alpha = 0.4f), fontSize = 18.sp)
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, theme: DiceTheme, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) theme.accent else theme.textMuted.copy(alpha = 0.2f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) theme.surface else theme.textMuted,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/** A saved set: tap selects it; the cross deletes it after a second tap. */
@Composable
private fun SetRow(set: DiceSet, active: Boolean, theme: DiceTheme, onSelect: () -> Unit, onDelete: () -> Unit) {
    var confirm by remember(set) { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(if (active) 2.dp else 1.dp, if (active) theme.accent else theme.textMuted.copy(alpha = 0.25f), shape)
            .clickable(role = Role.Button, onClick = onSelect)
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SetGlyph(if (active) theme.text else theme.textMuted, Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            // One line; a long name scrolls sideways.
            val nameScroll = rememberScrollState()
            Text(
                set.displayLabel,
                color = if (active) theme.text else theme.textMuted,
                fontSize = 15.sp,
                fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.fadingEdges(nameScroll, width = 18.dp).horizontalScroll(nameScroll),
            )
        }
        val deleteText = stringResource(R.string.set_delete)
        val deleteDescription = stringResource(R.string.cd_delete_set, set.displayLabel)
        Box(
            Modifier
                .heightIn(min = 40.dp)
                .widthIn(min = 40.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(role = Role.Button, onClickLabel = deleteDescription) { if (confirm) onDelete() else confirm = true }
                .semantics { contentDescription = deleteDescription }
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (confirm) {
                Text(deleteText, color = theme.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            } else {
                Icon(Icons.Rounded.Close, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Outline silhouette of a die (like an icon). */
@Composable
fun DieGlyph(die: DieType, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = size.minDimension * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension * 0.44f
        when (die) {
            DieType.D4 -> {
                val pts = polygon(c.copy(y = c.y + r * 0.12f), r * 1.02f, 3, -PI / 2)
                drawPath(closed(pts), color, style = stroke)
                val center = Offset(c.x, c.y + r * 0.12f)
                pts.forEach { drawLine(color, center, it, stroke.width * 0.7f, StrokeCap.Round) }
            }
            DieType.D6 -> {
                val s = r * 1.5f
                drawRoundRect(
                    color, Offset(c.x - s / 2, c.y - s / 2), Size(s, s),
                    CornerRadius(s * 0.24f), style = stroke,
                )
                drawCircle(color, s * 0.08f, c)
            }
            DieType.D8 -> {
                val pts = listOf(Offset(c.x, c.y - r), Offset(c.x + r * 0.8f, c.y), Offset(c.x, c.y + r), Offset(c.x - r * 0.8f, c.y))
                drawPath(closed(pts), color, style = stroke)
                drawLine(color, pts[3], pts[1], stroke.width * 0.7f, StrokeCap.Round)
            }
            DieType.D10 -> {
                val top = Offset(c.x, c.y - r)
                val bottom = Offset(c.x, c.y + r)
                val l = Offset(c.x - r * 0.85f, c.y + r * 0.05f)
                val rr = Offset(c.x + r * 0.85f, c.y + r * 0.05f)
                drawPath(closed(listOf(top, rr, bottom, l)), color, style = stroke)
                val mid = Offset(c.x, c.y + r * 0.3f)
                drawLine(color, l, mid, stroke.width * 0.7f, StrokeCap.Round)
                drawLine(color, rr, mid, stroke.width * 0.7f, StrokeCap.Round)
                drawLine(color, top, mid, stroke.width * 0.7f, StrokeCap.Round)
            }
            DieType.D12 -> {
                drawPath(closed(polygon(c, r * 1.02f, 5, -PI / 2)), color, style = stroke)
                drawPath(closed(polygon(c, r * 0.48f, 5, -PI / 2)), color, style = Stroke(stroke.width * 0.7f, join = StrokeJoin.Round))
            }
            DieType.D20 -> {
                val outer = polygon(c, r * 1.02f, 6, -PI / 2)
                drawPath(closed(outer), color, style = stroke)
                val inner = polygon(c, r * 0.55f, 3, -PI / 2)
                drawPath(closed(inner), color, style = Stroke(stroke.width * 0.7f, join = StrokeJoin.Round))
            }
        }
    }
}

/** Universal icon of a set: two dice, one behind the other. */
@Composable
fun SetGlyph(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = size.minDimension * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val s = size.minDimension * 0.58f
        val corner = CornerRadius(s * 0.24f)
        val front = Offset(size.width * 0.06f, size.height - s - size.height * 0.06f)
        val back = Offset(size.width - s - size.width * 0.06f, size.height * 0.06f)
        val frontPath = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(front.x - stroke.width, front.y - stroke.width, front.x + s + stroke.width, front.y + s + stroke.width, corner))
        }
        // The back die is hidden where the front one covers it.
        clipPath(frontPath, androidx.compose.ui.graphics.ClipOp.Difference) {
            drawRoundRect(color, back, Size(s, s), corner, style = stroke)
            drawCircle(color, s * 0.08f, Offset(back.x + s * 0.72f, back.y + s * 0.28f))
        }
        drawRoundRect(color, front, Size(s, s), corner, style = stroke)
        drawCircle(color, s * 0.08f, Offset(front.x + s * 0.3f, front.y + s * 0.3f))
        drawCircle(color, s * 0.08f, Offset(front.x + s * 0.7f, front.y + s * 0.7f))
    }
}

/** The set name kept left-to-right inside right-to-left text ("2×D6 + D20" must not be reordered). */
val DiceSet.displayLabel: String get() = "⁦$label⁩"

private fun polygon(c: Offset, r: Float, n: Int, start: Double): List<Offset> =
    (0 until n).map { i ->
        val a = start + 2 * PI * i / n
        Offset(c.x + r * cos(a).toFloat(), c.y + r * sin(a).toFloat())
    }

private fun DrawScope.closed(pts: List<Offset>) = Path().apply {
    moveTo(pts[0].x, pts[0].y)
    for (p in pts.drop(1)) lineTo(p.x, p.y)
    close()
}
