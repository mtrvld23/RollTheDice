package com.rollthedice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.rollthedice.data.DiceStats
import com.rollthedice.game.Achievement
import com.rollthedice.game.Achievements
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.rollthedice.R

@Composable
internal fun DialogCard(theme: DiceTheme, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        LocalizedContent {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(theme.surface)
                    .padding(24.dp),
            ) { content() }
        }
    }
}

/** Modal list of achievements with progress to the next tier. */
@Composable
fun AchievementsDialog(stats: DiceStats, theme: DiceTheme, onDismiss: () -> Unit) {
    DialogCard(theme, onDismiss) {
        Text(stringResource(R.string.achievements), color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Light)
        Text(
            stringResource(R.string.achievements_unlocked, Achievements.unlockedTiers(stats.events).toString(), Achievements.totalTiers.toString()),
            color = theme.textMuted,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(16.dp))
        val listState = rememberLazyListState()
        LazyColumn(
            Modifier.heightIn(max = 460.dp).fadingEdges(listState, vertical = true),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(Achievements.all) { a -> AchievementRow(a, stats.events[a.event] ?: 0, theme) }
        }
    }
}

@Composable
private fun AchievementRow(a: Achievement, count: Int, theme: DiceTheme) {
    val unlocked = a.unlocked(count)
    val goal = a.nextGoal(count)
    Column(Modifier.alpha(if (unlocked == 0) 0.6f else 1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(achievementTitleRes(a.event)), color = theme.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(a.tiers.size) { i ->
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (i < unlocked) theme.accent else theme.textMuted.copy(alpha = 0.25f)),
                    )
                }
            }
        }
        Text(stringResource(achievementDescRes(a.event)), color = theme.textMuted, fontSize = 13.sp)
        Spacer(Modifier.height(8.dp))
        if (goal != null) {
            val prev = if (unlocked == 0) 0 else a.tiers[unlocked - 1]
            ThinProgress((count - prev).toFloat() / (goal - prev), theme, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text(pluralStringResource(R.plurals.progress_times, goal, count.toString(), goal.toString()), color = theme.textMuted, fontSize = 12.sp)
        } else {
            ThinProgress(1f, theme, Modifier.fillMaxWidth())
            Spacer(Modifier.height(4.dp))
            Text(pluralStringResource(R.plurals.all_levels_done, count, count.toString()), color = theme.textMuted, fontSize = 12.sp)
        }
    }
}

/** Theme, face style, sound, vibration and stats reset. */
@Composable
fun SettingsDialog(
    theme: DiceTheme,
    digitFaces: Boolean,
    /** Show the pips/numbers choice only for dice that can have pips (D6). */
    showFaceStyle: Boolean,
    onTheme: (String) -> Unit,
    onDigitFaces: (Boolean) -> Unit,
    sound: Boolean,
    onSound: (Boolean) -> Unit,
    vibration: Boolean,
    onVibration: (Boolean) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmReset by remember { mutableStateOf(false) }
    DialogCard(theme, onDismiss) {
      val scroll = rememberScrollState()
      Column(Modifier.fadingEdges(scroll, vertical = true).verticalScroll(scroll)) {
        Caption(stringResource(R.string.caption_theme), theme)
        Spacer(Modifier.height(12.dp))
        DiceThemes.byGroup.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { t -> ThemeSwatch(t, selected = t.id == theme.id, current = theme) { onTheme(t.id) } }
            }
            Spacer(Modifier.height(12.dp))
        }
        Spacer(Modifier.height(8.dp))
        // Only the D6 can have pips; the setting is hidden for other dice.
        if (showFaceStyle) {
            Caption(stringResource(R.string.caption_faces), theme)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(theme.textMuted.copy(alpha = 0.12f))
                    .padding(4.dp),
            ) {
                Segment(stringResource(R.string.faces_pips), !digitFaces, theme, Modifier.weight(1f)) { onDigitFaces(false) }
                Segment(stringResource(R.string.faces_digits), digitFaces, theme, Modifier.weight(1f)) { onDigitFaces(true) }
            }
            Spacer(Modifier.height(20.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OnOffSetting(stringResource(R.string.caption_sound), sound, theme, Modifier.weight(1f), onSound)
            OnOffSetting(stringResource(R.string.caption_vibration), vibration, theme, Modifier.weight(1f), onVibration)
        }
        Spacer(Modifier.height(24.dp))
        val resetColor = if (confirmReset) theme.accent else theme.textMuted
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    if (confirmReset) {
                        onReset(); confirmReset = false; onDismiss()
                    } else {
                        confirmReset = true
                    }
                }
                .padding(vertical = 6.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = resetColor, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(if (confirmReset) R.string.reset_confirm else R.string.reset_stats),
                color = resetColor,
                fontSize = 14.sp,
            )
        }
      }
    }
}

/** A caption and an On / Off switch. */
@Composable
private fun OnOffSetting(caption: String, value: Boolean, theme: DiceTheme, modifier: Modifier, onChange: (Boolean) -> Unit) {
    Column(modifier) {
        Caption(caption, theme)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(theme.textMuted.copy(alpha = 0.12f))
                .padding(4.dp),
        ) {
            Segment(stringResource(R.string.on), value, theme, Modifier.weight(1f)) { onChange(true) }
            Segment(stringResource(R.string.off), !value, theme, Modifier.weight(1f)) { onChange(false) }
        }
    }
}

@Composable
private fun ThemeSwatch(t: DiceTheme, selected: Boolean, current: DiceTheme, onClick: () -> Unit) {
    Column(
        Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(t.background)
                .border(if (selected) 2.dp else 1.dp, if (selected) current.accent else current.textMuted.copy(alpha = 0.3f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(t.dieBody),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(t.diePip))
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(t.nameRes), color = if (selected) current.text else current.textMuted, fontSize = 12.sp)
    }
}

@Composable
private fun Segment(label: String, selected: Boolean, theme: DiceTheme, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) theme.surface else theme.surface.copy(alpha = 0f))
            .border(if (selected) 1.dp else 0.dp, if (selected) theme.textMuted.copy(alpha = 0.3f) else theme.surface.copy(alpha = 0f), RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) theme.text else theme.textMuted, fontSize = 14.sp, maxLines = 1)
    }
}
