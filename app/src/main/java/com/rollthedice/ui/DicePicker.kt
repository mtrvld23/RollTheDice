package com.rollthedice.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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

/** Die picker: D4…D20 in a 3×2 grid. */
@Composable
fun DicePickerDialog(theme: DiceTheme, selected: DieType, onSelect: (DieType) -> Unit, onDismiss: () -> Unit) {
    DialogCard(theme, onDismiss) {
        Caption(stringResource(R.string.caption_die), theme)
        Spacer(Modifier.height(16.dp))
        DieType.entries.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { d -> DieTile(d, d == selected, theme, Modifier.weight(1f)) { onSelect(d) } }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun DieTile(die: DieType, selected: Boolean, theme: DiceTheme, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier
            .clip(shape)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) theme.accent else theme.textMuted.copy(alpha = 0.25f),
                shape,
            )
            .clickable(onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DieGlyph(die, if (selected) theme.text else theme.textMuted, Modifier.size(36.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            die.label,
            color = if (selected) theme.text else theme.textMuted,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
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
