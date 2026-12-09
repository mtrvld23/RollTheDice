package com.rollthedice.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.Crossfade
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.rounded.ExpandMore
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MobileOff
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import com.rollthedice.data.DiceStats
import com.rollthedice.game.Achievement
import com.rollthedice.game.Achievements
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.rollthedice.R

@Composable
internal fun DialogCard(theme: DiceTheme, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // The dialog window fills the screen and the card is laid out inside it, so a card that grows or
    // shrinks (an unfolding list) animates within one frame instead of resizing the window behind it.
    // The window spans the whole display (edge to edge), so the card keeps clear of the system bars
    // and the keyboard by the screen's own insets.
    val bars = WindowInsets.systemBars.union(WindowInsets.ime).asPaddingValues()
    // The card grows as it appears and shrinks back the same way as it goes (Back, a tap outside, or
    // content asking for it through LocalDialogClose).
    val appear = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val close: () -> Unit = {
        if (!closing) {
            closing = true
            scope.launch {
                // The appearance played backwards: same time, the easing mirrored in time.
                appear.animateTo(0f, tween(DIALOG_FOLD_MS, easing = { x -> 1f - FastOutSlowInEasing.transform(1f - x) }))
                onDismiss()
            }
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Let the window really span the display (the system would otherwise fit it between the bars
        // while Compose lays it out for the whole display, pushing the card off the bottom).
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            // No scrim of its own behind the gesture bar: the screen's background shows through.
            if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                @Suppress("DEPRECATION")
                window.navigationBarColor = android.graphics.Color.TRANSPARENT
            }
            // The keyboard comes and goes by the insets (animated with it), not by the system moving or
            // cutting the window in one jump.
            @Suppress("DEPRECATION")
            window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.attributes = window.attributes.apply {
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            }
        }
        LocalizedContent {
            val outside = remember { MutableInteractionSource() }
            // The card grows as it appears: it scales up evenly from a smaller size while fading in.
            // It starts once the dialog window is on screen (it gets the focus then; at the latest after a
            // short wait): the system may take a moment to show a new window, and the card must not have
            // finished unfolding by then.
            val windowInfo = LocalWindowInfo.current
            LaunchedEffect(Unit) {
                withTimeoutOrNull(DIALOG_FOCUS_WAIT_MS) { snapshotFlow { windowInfo.isWindowFocused }.first { it } }
                if (!closing) appear.animateTo(1f, tween(DIALOG_UNFOLD_MS, easing = FastOutSlowInEasing))
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .themeRevealHost()
                    .keyboardAwayOnTapOutside()
                    .clickable(outside, indication = null, onClick = close)
                    .padding(bars),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier
                        .padding(horizontal = 44.dp, vertical = 24.dp)
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .graphicsLayer {
                            val p = appear.value
                            alpha = (p * 1.6f).coerceAtMost(1f)
                            val s = DIALOG_START_SCALE + (1f - DIALOG_START_SCALE) * p
                            scaleX = s
                            scaleY = s
                        }
                        .clip(RoundedCornerShape(24.dp))
                        .background(theme.surface)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(24.dp),
                ) { CompositionLocalProvider(LocalDialogClose provides close) { content() } }
            }
        }
    }
}

/** Closes the dialog around it with the card shrinking back (as it grew in). */
internal val LocalDialogClose = staticCompositionLocalOf<() -> Unit> { {} }

private const val DIALOG_UNFOLD_MS = 260
internal const val DIALOG_FOLD_MS = DIALOG_UNFOLD_MS
private const val DIALOG_START_SCALE = 0.8f
private const val DIALOG_FOCUS_WAIT_MS = 1500L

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
        AchievementsList(stats, theme, Modifier.heightIn(max = 460.dp))
    }
}

/** The achievements with progress to their next tier; those of sets in a section of their own. */
@Composable
internal fun AchievementsList(stats: DiceStats, theme: DiceTheme, modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(0.dp)) {
    run {
        val listState = rememberLazyListState()
        LazyColumn(
            modifier.fadingEdges(listState, vertical = true),
            state = listState,
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val (forSets, forDie) = Achievements.all.partition { it.event.forSets }
            items(forDie) { a -> AchievementRow(a, stats.events[a.event] ?: 0, theme) }
            // Throws of sets have their own section.
            item {
                Column {
                    Spacer(Modifier.height(4.dp))
                    Caption(stringResource(R.string.caption_sets), theme)
                }
            }
            items(forSets) { a -> AchievementRow(a, stats.events[a.event] ?: 0, theme) }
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

/** The pages of Settings: the main one and the theme editor. */
private sealed interface SettingsPage {
    val depth: Int
    data object Main : SettingsPage { override val depth = 0 }
    /** A new theme in [group] ([id] null), or a held theme [id]: its name, colors and deleting it. */
    data class Editor(val group: ThemeGroup, val id: String?) : SettingsPage { override val depth = 1 }
}

/**
 * Theme, sound, vibration, and a block for deleting data (the D6 face style is chosen in the die
 * picker). What is done with a theme (renaming, colors, a new one) opens as a page of the same
 * window, sliding in over the main one, instead of another dialog on top.
 */
@Composable
fun SettingsDialog(
    theme: DiceTheme,
    themes: List<DiceTheme>,
    lastThemes: Map<Int, List<String>>,
    onTheme: (DiceTheme) -> Unit,
    onSaveTheme: ThemeSaver,
    onDeleteTheme: (id: String, next: String) -> Unit,
    sound: Boolean,
    onSound: (Boolean) -> Unit,
    vibration: Boolean,
    onVibration: (Boolean) -> Unit,
    onDeleteData: (stats: Boolean, achievements: Boolean, sets: Boolean, themes: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var delStats by remember { mutableStateOf(false) }
    var delAchievements by remember { mutableStateOf(false) }
    var delSets by remember { mutableStateOf(false) }
    var delThemes by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var dataOpen by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<SettingsPage>(SettingsPage.Main) }
    var deleting by remember { mutableStateOf<DiceTheme?>(null) }
    val picker = remember { ThemePickerState(theme.group) }
    val mainScroll = rememberScrollState()
    val reveal = LocalThemeReveal.current

    fun back() {
        page = SettingsPage.Main
    }
    DialogCard(theme, onDismiss) {
      // Inside the dialog, so the system Back goes to the previous page like the arrow (outside, the
      // dialog window takes it first and closes).
      BackHandler(enabled = page != SettingsPage.Main) { back() }
      AnimatedContent(
        page,
        transitionSpec = {
            val dir = if (targetState.depth > initialState.depth) 1 else -1
            (slideInHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { it / 3 * dir } + fadeIn(tween(PAGE_MS))) togetherWith
                (slideOutHorizontally(tween(PAGE_MS, easing = FastOutSlowInEasing)) { -it / 3 * dir } + fadeOut(tween(PAGE_MS / 2))) using
                SizeTransform(clip = true) { _, _ -> tween(PAGE_MS, easing = FastOutSlowInEasing) }
        },
        label = "settingsPage",
      ) { p ->
        when (p) {
          is SettingsPage.Editor -> {
            val editing = p.id?.let { id -> themes.firstOrNull { it.id == id } }
            val newName = stringResource(R.string.theme_custom, themes.count { it.isCustom } + 1)
            ThemeEditorPage(
                theme, p.group, editing,
                startName = editing?.displayName() ?: "",
                defaultName = editing?.defaultName() ?: newName,
                onBack = ::back,
                onDelete = editing?.takeIf { !it.isDefault }?.let { t -> { deleting = t } },
            ) { bg, accent, die, name, from ->
                reveal.revealTheme(from) {
                    onSaveTheme(editing?.id, p.group, bg, accent, die, name)
                    page = SettingsPage.Main
                }
            }
          }
          SettingsPage.Main -> Column(Modifier.fadingEdges(mainScroll, vertical = true).verticalScroll(mainScroll)) {
            Caption(stringResource(R.string.caption_theme), theme)
            Spacer(Modifier.height(12.dp))
            ThemePicker(
                theme, themes, lastThemes, picker, onTheme,
                onAdd = { g -> page = SettingsPage.Editor(g, null) },
                // Holding a theme opens all of it at once: name, colors, saving and deleting.
                onHold = { t -> page = SettingsPage.Editor(t.group, t.id) },
            )
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OnOffSetting(stringResource(R.string.caption_sound), sound, Icons.AutoMirrored.Rounded.VolumeUp, Icons.AutoMirrored.Rounded.VolumeOff, SwitchCue.PULSE, theme, Modifier.weight(1f), onSound)
                OnOffSetting(stringResource(R.string.caption_vibration), vibration, Icons.Rounded.Vibration, Icons.Rounded.MobileOff, SwitchCue.SHAKE, theme, Modifier.weight(1f), onVibration)
            }
            Spacer(Modifier.height(24.dp))
            // Deleting data is set apart in its own block, folded until its header is tapped: tick what to
            // delete, then confirm.
            val turn by animateFloatAsState(if (dataOpen) 180f else 0f, tween(DATA_FOLD_MS), label = "dataChevron")
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, theme.textMuted.copy(alpha = 0.2f), RoundedCornerShape(16.dp)),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = dataOpen, role = Role.Button, onValueChange = { dataOpen = it })
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) { Caption(stringResource(R.string.caption_data), theme) }
                    Icon(
                        Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = theme.textMuted,
                        modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn },
                    )
                }
                AnimatedVisibility(
                    dataOpen,
                    enter = expandVertically(tween(DATA_FOLD_MS)) + fadeIn(tween(DATA_FOLD_MS)),
                    exit = shrinkVertically(tween(DATA_FOLD_MS)) + fadeOut(tween(DATA_FOLD_MS - 60)),
                ) {
                    Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                        CheckRow(stringResource(R.string.data_stats), stringResource(R.string.data_stats_hint), delStats, theme) { delStats = it }
                        CheckRow(stringResource(R.string.data_achievements), stringResource(R.string.data_achievements_hint), delAchievements, theme) { delAchievements = it }
                        CheckRow(stringResource(R.string.data_sets), stringResource(R.string.data_sets_hint), delSets, theme) { delSets = it }
                        CheckRow(stringResource(R.string.data_themes), stringResource(R.string.data_themes_hint), delThemes, theme) { delThemes = it }
                        Spacer(Modifier.height(10.dp))
                        DangerButton(stringResource(R.string.data_delete), enabled = delStats || delAchievements || delSets || delThemes, theme) { confirm = true }
                    }
                }
            }
          }
        }
      }
    }
    deleting?.let { t ->
        ConfirmDialog(
            theme,
            title = stringResource(R.string.theme_delete_title),
            message = stringResource(R.string.theme_delete_message, t.displayName()),
            action = stringResource(R.string.data_delete_action),
            onConfirm = {
                // A selected theme gives way to the one picked before it in its tone.
                onDeleteTheme(t.id, DiceThemes.lastIn(t.group, themes, lastThemes, except = t.id).id)
                deleting = null
                page = SettingsPage.Main
            },
            onDismiss = { deleting = null },
        )
    }
    if (confirm) {
        val items = buildList {
            if (delStats) add(stringResource(R.string.data_item_stats))
            if (delAchievements) add(stringResource(R.string.data_item_achievements))
            if (delSets) add(stringResource(R.string.data_item_sets))
            if (delThemes) add(stringResource(R.string.data_item_themes))
        }
        ConfirmDialog(
            theme,
            title = stringResource(R.string.data_confirm_title),
            message = stringResource(R.string.data_confirm_message, items.joinToString(stringResource(R.string.list_separator))),
            action = stringResource(R.string.data_delete_action),
            onConfirm = {
                confirm = false
                onDeleteData(delStats, delAchievements, delSets, delThemes)
                onDismiss()
            },
            onDismiss = { confirm = false },
        )
    }
}

private const val PAGE_MS = 300
/** A checkbox with a title and a muted line explaining it; the whole row toggles it. */
@Composable
private fun CheckRow(title: String, hint: String, checked: Boolean, theme: DiceTheme, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) theme.accent else theme.surface.copy(alpha = 0f))
                .border(1.5.dp, if (checked) theme.accent else theme.textMuted.copy(alpha = 0.6f), RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(Icons.Rounded.Check, contentDescription = null, tint = theme.surface, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = theme.text, fontSize = 15.sp)
            Text(hint, color = theme.textMuted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

/** The delete button of the data block: outlined, with a bin; muted while nothing is ticked. */
@Composable
private fun DangerButton(text: String, enabled: Boolean, theme: DiceTheme, onClick: () -> Unit) {
    val color = if (enabled) theme.text else theme.textMuted.copy(alpha = 0.5f)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, if (enabled) theme.textMuted.copy(alpha = 0.5f) else theme.textMuted.copy(alpha = 0.2f), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Delete, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = color, fontSize = 15.sp)
    }
}
/** Asks before a destructive [action]: a title, what will happen, then Cancel and the action. */
@Composable
internal fun ConfirmDialog(
    theme: DiceTheme,
    title: String,
    message: String,
    action: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogCard(theme, onDismiss) {
        Text(title, color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Light)
        Spacer(Modifier.height(12.dp))
        Text(message, color = theme.textMuted, fontSize = 14.sp, lineHeight = 20.sp)
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { OutlineButton(stringResource(R.string.cancel), theme, onDismiss) }
            Box(Modifier.weight(1f)) { PrimaryButton(action, enabled = true, theme = theme, onClick = onConfirm) }
        }
    }
}

/**
 * A caption and an on / off switch. On: an accent-tinted pill, the "on" icon and the knob at the
 * end; off: a quiet outline, the crossed-out icon and the knob at the start. Everything slides and
 * fades between the two.
 */
@Composable
private fun OnOffSetting(
    caption: String,
    value: Boolean,
    iconOn: ImageVector,
    iconOff: ImageVector,
    cue: SwitchCue,
    theme: DiceTheme,
    modifier: Modifier,
    onChange: (Boolean) -> Unit,
) {
    // Switched on or off: the icon gives a short cue (a pulse for sound, a shake for vibration).
    val cueAnim = remember { Animatable(0f) }
    var seen by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value != seen) {
            cueAnim.snapTo(0f)
            cueAnim.animateTo(1f, tween(CUE_MS, easing = LinearEasing))
        }
        seen = value
    }
    val spec = tween<Color>(SWITCH_MS)
    val fill by animateColorAsState(if (value) theme.accent.copy(alpha = 0.16f) else theme.textMuted.copy(alpha = 0.06f), spec, label = "switchFill")
    val edge by animateColorAsState(if (value) theme.accent.copy(alpha = 0.55f) else theme.textMuted.copy(alpha = 0.25f), spec, label = "switchEdge")
    val track by animateColorAsState(if (value) theme.accent else theme.textMuted.copy(alpha = 0.3f), spec, label = "switchTrack")
    val knob by animateColorAsState(if (value) theme.surface else theme.textMuted, spec, label = "switchKnob")
    Column(modifier) {
        Caption(caption, theme)
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(fill)
                .border(1.dp, edge, RoundedCornerShape(14.dp))
                .toggleable(value = value, role = Role.Switch, onValueChange = onChange)
                .semantics { contentDescription = caption }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Crossfade(value, animationSpec = tween(SWITCH_MS), label = "switchIcon") { on ->
                Icon(
                    if (on) iconOn else iconOff,
                    contentDescription = null,
                    tint = if (on) theme.text else theme.textMuted,
                    modifier = Modifier.size(22.dp).graphicsLayer {
                        val c = cueAnim.value
                        if (c > 0f && c < 1f) {
                            val wave = sin(c * PI.toFloat() * CUE_WAVES)
                            val fade = 1f - c
                            when (cue) {
                                SwitchCue.PULSE -> { val s = 1f + 0.28f * sin(c * PI.toFloat()) * (0.7f + 0.3f * wave); scaleX = s; scaleY = s }
                                SwitchCue.SHAKE -> { rotationZ = 14f * wave * fade; translationX = 2.dp.toPx() * wave * fade }
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.weight(1f))
            // The knob flows across: its front edge goes first and the back one follows.
            val density = LocalDensity.current
            val (kl, kr) = liquidSpan(
                with(density) { (if (value) 19.dp else 3.dp).toPx() },
                with(density) { (if (value) 37.dp else 21.dp).toPx() },
            )
            Box(
                Modifier.width(40.dp).height(24.dp).clip(CircleShape).background(track).drawBehind {
                    val h = 18.dp.toPx()
                    drawRoundRect(knob, Offset(kl, 3.dp.toPx()), Size(kr - kl, h), CornerRadius(h / 2))
                },
            )
        }
    }
}

private const val SWITCH_MS = 220
private const val CUE_MS = 420
private const val CUE_WAVES = 6f
private const val DATA_FOLD_MS = 240

/** How a switch's icon answers being turned on. */
internal enum class SwitchCue { PULSE, SHAKE }
@Composable
internal fun Segment(label: String, selected: Boolean, theme: DiceTheme, modifier: Modifier, onClick: () -> Unit) {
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
