package com.rollthedice.ui

import androidx.compose.ui.text.style.TextOverflow
import kotlin.random.Random
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rollthedice.R
import kotlin.math.roundToInt

/** Saves a theme from the editor: [id] is null for a new one. */
typealias ThemeSaver = (id: String?, group: ThemeGroup, background: Color, accent: Color, die: Color, name: String?) -> Unit

/** Display name of a theme: the user's name, its own name, or "Custom N" for one the user made. */
@Composable
fun DiceTheme.displayName(): String = customName ?: defaultName()

/** The name a theme has without the user's one. */
@Composable
internal fun DiceTheme.defaultName(): String =
    if (isCustom) stringResource(R.string.theme_custom, customNumber) else stringResource(nameRes)

internal fun groupName(g: ThemeGroup) = when (g) {
    ThemeGroup.DARK -> R.string.theme_group_dark
    ThemeGroup.MID -> R.string.theme_group_mid
    ThemeGroup.LIGHT -> R.string.theme_group_light
}

/** A typical background of each group, for the icon of a group that is not selected. */
private fun groupTone(g: ThemeGroup) = when (g) {
    ThemeGroup.DARK -> Color(0xFF1C1D21)
    ThemeGroup.MID -> Color(0xFF575D67)
    ThemeGroup.LIGHT -> Color(0xFFF1F0EC)
}

private const val UNFOLD_MS = 260
private const val SHAKE_MS = 420
/** How long the hint says a built-in theme can't be changed. */
private const val LOCKED_HINT_MS = 5000L
/** From the top of a theme (or "+") item to the middle of its circle: padding 6 + half of 52. */
private val SWATCH_CENTER = 32.dp

/** What the theme block keeps while Settings shows another page: the unfolded tone and the one shown. */
internal class ThemePickerState(group: ThemeGroup) {
    var open by mutableStateOf<ThemeGroup?>(null)
    var shown by mutableStateOf(group)
}

/**
 * The theme block of Settings: three tone buttons (dark, mid-tones, light). The tone of the current
 * theme is highlighted and its icon shows the current theme. Tapping a tone selects the theme last
 * used in it; holding it unfolds a row with "+" (make a new theme, [onAdd]) and the tone's themes.
 * Holding a theme opens it in the editor ([onHold]). A new theme spreads over the screen
 * from the button that chose it.
 */
@Composable
internal fun ThemePicker(
    theme: DiceTheme,
    themes: List<DiceTheme>,
    lastThemes: Map<Int, List<String>>,
    state: ThemePickerState,
    onTheme: (DiceTheme) -> Unit,
    onAdd: (ThemeGroup) -> Unit,
    onHold: (DiceTheme) -> Unit,
) {
    // The rows of all three tones are composed from the start and the one shown is faded in, so
    // unfolding only animates and never builds anything at the same moment. While folding, the row
    // keeps showing the last unfolded tone.
    val hold = LocalHold.current
    val refuse = LocalRefuse.current
    val reveal = LocalThemeReveal.current
    val scope = rememberCoroutineScope()
    // Holding a built-in theme: the hint says it can't be changed for a while (with a buzz); held
    // again meanwhile, its circle and the hint shake and the while starts over.
    var lockedHint by remember { mutableStateOf(false) }
    var lockedJob by remember { mutableStateOf<Job?>(null) }
    var shakeId by remember { mutableStateOf<String?>(null) }
    val shake = remember { Animatable(0f) }
    fun holdDefault(t: DiceTheme) {
        refuse()
        if (lockedHint) {
            shakeId = t.id
            scope.launch { shake.snapTo(0f); shake.animateTo(1f, tween(SHAKE_MS, easing = LinearEasing)) }
        }
        lockedHint = true
        lockedJob?.cancel()
        lockedJob = scope.launch { delay(LOCKED_HINT_MS); lockedHint = false }
    }
    LaunchedEffect(state.open) { if (state.open == null) { lockedJob?.cancel(); lockedHint = false } }
    fun shakeX(v: Float, px: Float) = kotlin.math.sin(v * Math.PI.toFloat() * 6f) * (1f - v) * px

    fun pick(t: DiceTheme, from: Offset) {
        if (t.id == theme.id) { reveal?.dropPending(); onTheme(t) } else reveal.revealTheme(from) { onTheme(t) }
    }

    fun unfold(g: ThemeGroup) {
        if (state.open == g) state.open = null else { state.shown = g; state.open = g }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeGroup.entries.forEach { g ->
            GroupButton(
                g, current = theme, open = state.open == g, Modifier.weight(1f),
                onClick = { from ->
                    pick(DiceThemes.lastIn(g, themes, lastThemes), from)
                    // With the list unfolded, it follows the tone.
                    if (state.open != null && state.open != g) { state.shown = g; state.open = g }
                },
                onLongClick = { hold(); unfold(g) },
            )
        }
    }
    // The hint tells what holding does with what is shown: tones while folded, themes while unfolded.
    // Both hints are laid out on top of each other and only crossfade, so the block keeps the height
    // of the longer one and nothing below it jumps when one replaces the other.
    val hintThemes by animateFloatAsState(if (state.open != null) 1f else 0f, tween(UNFOLD_MS), label = "themeHint")
    Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(
            stringResource(R.string.theme_hint_tones),
            color = theme.textMuted, fontSize = 11.sp, lineHeight = 14.sp,
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = 1f - hintThemes },
        )
        val locked by animateFloatAsState(if (lockedHint) 1f else 0f, tween(220), label = "lockedHint")
        Text(
            stringResource(R.string.theme_hint_themes),
            color = theme.textMuted, fontSize = 11.sp, lineHeight = 14.sp,
            modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = hintThemes * (1f - locked) },
        )
        Text(
            stringResource(R.string.theme_hint_default),
            color = theme.textMuted, fontSize = 11.sp, lineHeight = 14.sp,
            // One line, so the hints never take two lines here.
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().graphicsLayer {
                alpha = hintThemes * locked
                translationX = shakeX(shake.value, 6.dp.toPx())
            },
        )
    }
    val progress by animateFloatAsState(if (state.open != null) 1f else 0f, tween(UNFOLD_MS, easing = FastOutSlowInEasing), label = "unfold")
    Box(
        Modifier
            .clipToBounds()
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                layout(p.width, (p.height * progress).roundToInt()) { p.place(0, 0) }
            }
            .graphicsLayer { alpha = progress },
    ) {
        ThemeGroup.entries.forEach { g ->
            val visible = g == state.shown
            val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "themeRowAlpha")
            // The current theme first, then the others from the most recently used to those never
            // used. The order is taken when the settings open (or a theme is added or removed), so the
            // rows don't reshuffle while themes are picked in them, nor while switching groups.
            val list = remember(themes.map { it.id }.toSet()) {
                val recent = lastThemes[g.ordinal].orEmpty()
                themes.filter { it.group == g }.sortedBy { t ->
                    if (t.id == theme.id) -1 else recent.indexOf(t.id).let { if (it < 0) Int.MAX_VALUE else it }
                }
            }.map { t -> themes.firstOrNull { it.id == t.id } ?: t }
            val scroll = rememberScrollState()
            Row(
                Modifier
                    .fillMaxWidth()
                    .zIndex(if (visible) 1f else 0f)
                    .graphicsLayer { this.alpha = alpha }
                    .then(if (visible) Modifier else Modifier.blockInput())
                    .padding(top = 10.dp)
                    // The arrows sit level with the circles, not between a circle and its name.
                    .fadingEdges(scroll, arrowColor = theme.text, arrowCenter = SWATCH_CENTER)
                    .horizontalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AddThemeButton(theme) { onAdd(g) }
                list.forEach { t ->
                    key(t.id) {
                        // Only the user's own themes open on a hold: the built-in ones can't be changed.
                        ThemeSwatch(
                            t, selected = t.id == theme.id, current = theme,
                            shake = { if (shakeId == t.id) shakeX(shake.value, 1f) else 0f },
                            onLongClick = { if (!t.isDefault) { hold(); onHold(t) } else holdDefault(t) },
                        ) { from -> pick(t, from) }
                    }
                }
            }
        }
    }
}

/** Lets no touch through to what it wraps (a row that is faded out). */
internal fun Modifier.blockInput() = clearAndSetSemantics { }.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupButton(
    group: ThemeGroup,
    current: DiceTheme,
    open: Boolean,
    modifier: Modifier,
    onClick: (from: Offset) -> Unit,
    onLongClick: () -> Unit,
) {
    val active = current.group == group
    val center = remember { CenterRef() }
    val name = stringResource(groupName(group))
    val fill by animateColorAsState(if (open) current.textMuted.copy(alpha = 0.14f) else current.textMuted.copy(alpha = 0f), tween(UNFOLD_MS), label = "groupFill")
    val ring by animateColorAsState(if (active) current.accent else current.accent.copy(alpha = 0f), tween(UNFOLD_MS), label = "groupRing")
    val label by animateColorAsState(if (active) current.text else current.textMuted, tween(UNFOLD_MS), label = "groupLabel")
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(fill)
            .trackCenter(center)
            .combinedClickable(role = Role.Button, onClick = { onClick(center.value) }, onLongClick = onLongClick)
            .semantics { selected = active; contentDescription = name }
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).border(2.dp, ring, CircleShape).padding(2.dp), contentAlignment = Alignment.Center) {
            // The selected tone shows the current theme (its background with its die); the others
            // a quiet silhouette in the tone's typical color. They crossfade when the tone changes.
            AnimatedContent(active, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(220)) }, label = "groupIcon") { on ->
                if (on) {
                    ThemeDot(current, Modifier.size(44.dp))
                } else {
                    val tone = groupTone(group)
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(tone.copy(alpha = 0.55f))
                            .border(1.dp, current.textMuted.copy(alpha = 0.3f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        val outline = if (tone.luminance() > 0.5f) Color.Black.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.45f)
                        Box(Modifier.size(18.dp).border(1.5.dp, outline, RoundedCornerShape(5.dp)))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(name, color = label, fontSize = 12.sp, fontWeight = if (active) FontWeight.Medium else FontWeight.Normal, maxLines = 1)
    }
}

/** A round icon of a theme: its background with a small die of its colors. */
@Composable
private fun ThemeDot(t: DiceTheme, modifier: Modifier) {
    val anim = tween<Color>(220)
    val bg by animateColorAsState(t.background, anim, label = "dotBg")
    val body by animateColorAsState(t.dieBody, anim, label = "dotBody")
    val pip by animateColorAsState(t.diePip, anim, label = "dotPip")
    Box(modifier.clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(body), contentAlignment = Alignment.Center) {
            Box(Modifier.size(5.dp).clip(CircleShape).background(pip))
        }
    }
}

@Composable
private fun AddThemeButton(theme: DiceTheme, onClick: () -> Unit) {
    val description = stringResource(R.string.theme_add)
    Column(
        Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).border(1.dp, theme.textMuted.copy(alpha = 0.5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = theme.text, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.theme_new_short), color = theme.textMuted, fontSize = 12.sp, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThemeSwatch(t: DiceTheme, selected: Boolean, current: DiceTheme, shake: () -> Float, onLongClick: () -> Unit, onClick: (from: Offset) -> Unit) {
    val ring by animateColorAsState(if (selected) current.accent else current.textMuted.copy(alpha = 0.3f), tween(220), label = "swatchRing")
    // The chosen theme gets the same light fill as an unfolded group button.
    val fill by animateColorAsState(if (selected) current.textMuted.copy(alpha = 0.14f) else current.textMuted.copy(alpha = 0f), tween(220), label = "swatchFill")
    val center = remember { CenterRef() }
    Column(
        Modifier
            .width(76.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(fill)
            .trackCenter(center)
            .combinedClickable(onClick = { onClick(center.value) }, onLongClick = onLongClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ThemeDot(t, Modifier.graphicsLayer { translationX = shake() * 6.dp.toPx() }.size(52.dp).border(if (selected) 2.dp else 1.dp, ring, CircleShape))
        Spacer(Modifier.height(6.dp))
        val scroll = rememberScrollState()
        Text(
            t.displayName(),
            color = if (selected) current.text else current.textMuted,
            fontSize = 12.sp, maxLines = 1, softWrap = false,
            modifier = Modifier.fadingEdges(scroll, width = 12.dp).horizontalScroll(scroll),
        )
    }
}

/** The top of a Settings page under the main one: a back arrow and the page's title. */
@Composable
internal fun PageHeader(title: String, theme: DiceTheme, onBack: () -> Unit) {
    val back = stringResource(R.string.cd_back)
    val locale = LocalConfiguration.current.locales[0]
    // The arrow lines up with the content under it, its touch area reaching into the card's margin.
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).offset(x = (-9).dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = back },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = theme.text, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(4.dp))
        Caption(title.uppercase(locale), theme)
    }
}

@Composable
private fun ActionRow(icon: ImageVector, text: String, theme: DiceTheme, enabled: Boolean, onClick: () -> Unit) {
    val color = if (enabled) theme.text else theme.textMuted.copy(alpha = 0.5f)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(text, color = color, fontSize = 15.sp)
    }
}

/** The theme's name in a text field; empty means the default name, shown as the placeholder. */
@Composable
private fun NameField(value: TextFieldValue, onValue: (TextFieldValue) -> Unit, placeholder: String, theme: DiceTheme, modifier: Modifier, onDone: () -> Unit) {
    LightField(value, onValue, placeholder, theme, modifier.fillMaxWidth(), maxLength = MAX_THEME_NAME, onDone = onDone)
}

private const val MAX_THEME_NAME = 24

/**
 * The Settings page for making or changing a theme (a held theme opens here at once, with deleting it
 * at the bottom): its name at the top, then a row of backgrounds,
 * a row of accents and a row of die colors, with a small live preview of the result; the check next
 * to it saves the theme and selects it (the new look spreads from the check). When changing a theme
 * whose color is not among the offered ones, that color comes first in its row, so nothing changes
 * unless the user picks another.
 */
@Composable
internal fun ThemeEditorPage(
    theme: DiceTheme,
    group: ThemeGroup,
    editing: DiceTheme?,
    startName: String,
    defaultName: String,
    onBack: () -> Unit,
    /** Deletes the theme being changed; null when it can't be (a new or a default theme). */
    onDelete: (() -> Unit)?,
    onSave: (bg: Color, accent: Color, die: Color, name: String?, from: Offset) -> Unit,
) {
    fun withCurrent(list: List<Color>, c: Color?) = if (c == null || c in list) list else listOf(c) + list
    // A new theme starts from the colors in use: the current theme's own in its group, else the
    // nearest ones of the group.
    val sameGroup = editing == null && theme.group == group
    val backgrounds = remember { withCurrent(DiceThemes.backgrounds(group), editing?.background ?: theme.background.takeIf { sameGroup }) }
    val accents = remember { withCurrent(DiceThemes.accents(group), editing?.accent ?: theme.accent.takeIf { sameGroup }) }
    val dice = remember { withCurrent(DiceThemes.dice(group), editing?.dieBody ?: theme.dieBody.takeIf { sameGroup }) }
    val start = editing ?: theme
    var bg by remember { mutableIntStateOf(nearestColor(backgrounds, start.background)) }
    var accent by remember { mutableIntStateOf(nearestColor(accents, start.accent)) }
    var die by remember { mutableIntStateOf(nearestColor(dice, start.dieBody)) }
    var name by remember { mutableStateOf(TextFieldValue(startName, TextRange(startName.length))) }
    val check = remember { CenterRef() }
    // An untouched built-in theme keeps its own tuned colors in the preview.
    val untouched = editing != null && !editing.isCustom &&
        backgrounds[bg] == editing.background && accents[accent] == editing.accent && dice[die] == editing.dieBody
    val preview = if (untouched) editing!! else DiceThemes.derive("preview", group, backgrounds[bg], accents[accent], dice[die])
    fun save() = onSave(backgrounds[bg], accents[accent], dice[die], name.text.trim().takeIf { it.isNotEmpty() && it != defaultName }, check.value)
    val scroll = rememberScrollState()
    Column(Modifier.fadingEdges(scroll, vertical = true).verticalScroll(scroll)) {
        val keyboardFirst = rememberKeyboardFirst()
        PageHeader(stringResource(R.string.theme_edit_title), theme) { keyboardFirst(onBack) }
        NameField(name, { name = it }, defaultName, theme, Modifier) { keyboardFirst { save() } }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(
                when (group) {
                    ThemeGroup.DARK -> R.string.theme_kind_dark
                    ThemeGroup.MID -> R.string.theme_kind_mid
                    ThemeGroup.LIGHT -> R.string.theme_kind_light
                },
            ),
            color = theme.textMuted, fontSize = 12.sp,
        )
        Spacer(Modifier.height(16.dp))
        ColorRow(stringResource(R.string.theme_caption_background), backgrounds, bg, theme) { bg = it }
        ColorRow(stringResource(R.string.theme_caption_accent), accents, accent, theme) { accent = it }
        ColorRow(stringResource(R.string.theme_caption_die), dice, die, theme) { die = it }
        Spacer(Modifier.height(8.dp))
        ThemePreview(preview, Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        // Below the sample, as in dialogs: deleting the theme (a theme of the user's being changed)
        // and saving it.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onDelete != null) {
                Box(Modifier.weight(1f)) { OutlineButton(stringResource(R.string.theme_delete), theme, onDelete) }
            }
            Box(Modifier.weight(1f).trackCenter(check)) {
                PrimaryButton(stringResource(R.string.theme_apply), enabled = true, theme = theme) { keyboardFirst { save() } }
            }
        }

    }
}
/** A caption and a horizontal row of color circles; the chosen one has a ring. */
@Composable
private fun ColorRow(caption: String, colors: List<Color>, selected: Int, theme: DiceTheme, onSelect: (Int) -> Unit) {
    Caption(caption, theme)
    Spacer(Modifier.height(8.dp))
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().fadingEdges(scroll, arrowColor = theme.text).horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        colors.forEachIndexed { i, c ->
            val isSelected = i == selected
            val ring by animateColorAsState(if (isSelected) theme.accent else theme.accent.copy(alpha = 0f), tween(180), label = "colorRing")
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .border(2.dp, ring, CircleShape)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(1.dp, theme.textMuted.copy(alpha = 0.3f), CircleShape)
                    .clickable(role = Role.RadioButton) { onSelect(i) }
                    .semantics { this.selected = isSelected },
            )
        }
    }
    Spacer(Modifier.height(14.dp))
}

/**
 * A small sample of a theme with what the main screen shows: two lines of text with the die beside
 * them (as big as the app icon in the title bar), the bar chart with the accent bar, and two rows of
 * the history (dots in place of numbers). Tapping the
 * sample makes the die hop and turn over like the app icon; more taps keep it spinning in the air.
 * Colors change smoothly as they are picked.
 */
@Composable
internal fun ThemePreview(t: DiceTheme, modifier: Modifier) {
    val anim = tween<Color>(220)
    val bg by animateColorAsState(t.background, anim, label = "pBg")
    val text by animateColorAsState(t.text, anim, label = "pText")
    val muted by animateColorAsState(t.textMuted, anim, label = "pMuted")
    val accent by animateColorAsState(t.accent, anim, label = "pAccent")
    val body by animateColorAsState(t.dieBody, anim, label = "pBody")
    val pip by animateColorAsState(t.diePip, anim, label = "pPip")
    // Three dice resting on the line of the history's bottom; a tap throws them (in 2D).
    val dice = remember { List(3) { i -> FlatDie(face = PREVIEW_FACES[i]) } }
    var frame by remember { mutableLongStateOf(0L) }
    var rolling by remember { mutableStateOf(false) }
    LaunchedEffect(rolling) {
        if (!rolling) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (dice.any { !it.resting }) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(1f / 30f)
            last = now
            dice.forEach { it.step(dt) }
            frame++
        }
        rolling = false
    }
    // How high a die can fly (dp): up to the top of the sample.
    var ceiling by remember { mutableFloatStateOf(60f) }
    fun toss() {
        dice.forEach { it.toss(ceiling) }
        rolling = true
        frame++
    }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, muted.copy(alpha = 0.3f), shape)
            .clickable(onClick = ::toss)
            .padding(14.dp)
            .height(IntrinsicSize.Min),
    ) {
        Column {
            // Two lines of text: a muted caption and a value under it.
            Box(Modifier.size(width = 38.dp, height = 5.dp).clip(CircleShape).background(muted))
            Spacer(Modifier.height(5.dp))
            Box(Modifier.size(width = 86.dp, height = 9.dp).clip(CircleShape).background(text))
            Spacer(Modifier.height(12.dp))
            // The chart, low and compact: six bars as wide as the history chips under it.
            Canvas(Modifier.width(PREVIEW_CHIP * 6 + PREVIEW_GAP * 5).height(26.dp)) {
                val heights = floatArrayOf(0.4f, 0.75f, 0.5f, 1f, 0.3f, 0.62f)
                val gap = PREVIEW_GAP.toPx()
                val barW = (size.width - gap * (heights.size - 1)) / heights.size
                heights.forEachIndexed { i, f ->
                    val bh = size.height * f
                    drawRoundRect(
                        if (i == 3) accent else muted.copy(alpha = 0.35f),
                        Offset(i * (barW + gap), size.height - bh), Size(barW, bh), CornerRadius(1.5.dp.toPx()),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            // Two rows of the history, dots in place of numbers; the newest throw is brighter.
            repeat(2) { r ->
                if (r > 0) Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(PREVIEW_GAP)) {
                    repeat(6) { i ->
                        val newest = r == 1 && i == 5
                        Box(
                            Modifier
                                .size(width = PREVIEW_CHIP, height = 16.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(muted.copy(alpha = if (newest) 0.2f else 0.1f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(4.dp).clip(CircleShape).background(if (newest) text else muted))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        // The dice, lying on the line of the history's bottom, with the height of the sample above
        // them to fly in; no shadow.
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            frame // redraw on every step of a throw
            val s = PREVIEW_DIE.toPx()
            ceiling = ((size.height - s) / density).coerceAtLeast(0f)
            val lane = size.width / dice.size
            val unit = 1.dp.toPx()
            dice.forEachIndexed { i, d ->
                val cx = lane * (i + 0.5f) + d.x * unit
                val cy = size.height - s / 2 - d.y * unit
                rotate(d.angle, Offset(cx, cy)) {
                    val tl = Offset(cx - s / 2, cy - s / 2)
                    val corner = CornerRadius(s * 0.23f)
                    drawRoundRect(body, tl, Size(s, s), corner)
                    drawRoundRect(muted.copy(alpha = 0.35f), tl, Size(s, s), corner, style = Stroke(s * 0.04f))
                    pipsOf(d.face).forEach { (x, y) -> drawCircle(pip, s * 0.09f, Offset(tl.x + s * x, tl.y + s * y)) }
                }
            }
        }
    }
}

/** Where the pips of [face] are on a die, as fractions of its side. */
/** The index of the color of [list] nearest to [c] (the same one if it is there). */
private fun nearestColor(list: List<Color>, c: Color): Int {
    val i = list.indexOf(c)
    if (i >= 0) return i
    fun d(a: Color) = (a.red - c.red).let { it * it * 0.3f } + (a.green - c.green).let { it * it * 0.59f } + (a.blue - c.blue).let { it * it * 0.11f }
    return list.indices.minByOrNull { d(list[it]) } ?: 0
}

private fun pipsOf(face: Int): List<Pair<Float, Float>> {
    val a = 0.27f; val m = 0.5f; val b = 0.73f
    return when (face) {
        1 -> listOf(m to m)
        2 -> listOf(a to a, b to b)
        3 -> listOf(a to a, m to m, b to b)
        4 -> listOf(a to a, b to a, a to b, b to b)
        5 -> listOf(a to a, b to a, m to m, a to b, b to b)
        else -> listOf(a to a, b to a, a to m, b to m, a to b, b to b)
    }
}

/**
 * A die of the theme sample, thrown in 2D: it flies up, turns, bounces on the floor and settles flat
 * (a quarter turn), showing a new face at each bounce. Positions in dp: [x] from the middle of its
 * lane, [y] above the floor; [angle] in degrees.
 */
private class FlatDie(var face: Int) {
    var x = 0f; var y = 0f; var vx = 0f; var vy = 0f
    var angle = 0f; var spin = 0f
    var resting = true
    private var flips = 0

    private var top = 60f

    /** Throws the die up, at most [ceiling] dp above the floor (more taps add to the flight, within it). */
    fun toss(ceiling: Float) {
        top = ceiling
        val rise = ceiling * (0.55f + Random.nextFloat() * 0.4f)
        val room = (ceiling - y).coerceAtLeast(0f)
        vy = minOf(maxOf(vy, 0f) + kotlin.math.sqrt(2f * GRAVITY * rise), kotlin.math.sqrt(2f * GRAVITY * room))
        vx = (Random.nextFloat() - 0.5f) * 60f
        spin += (if (Random.nextBoolean()) 1f else -1f) * (Random.nextFloat() * 500f + 500f)
        resting = false
    }

    fun step(dt: Float) {
        x += vx * dt
        if (x > LANE_SLACK || x < -LANE_SLACK) { x = x.coerceIn(-LANE_SLACK, LANE_SLACK); vx = -vx * 0.5f }
        angle += spin * dt
        // In the air the die shows another face each quarter turn.
        val q = kotlin.math.floor(angle / 90f).toInt()
        if (q != flips) { flips = q; if (y > 1f) face = Random.nextInt(1, 7) }
        if (y > 0f || vy > 0f) {
            vy -= GRAVITY * dt
            y += vy * dt
            // The sample's top edge: the die doesn't leave it.
            if (y > top) { y = top; if (vy > 0f) vy = 0f }
            if (y <= 0f) {
                y = 0f
                if (-vy > 40f) {
                    vy = -vy * 0.35f; spin *= 0.55f; vx *= 0.6f
                    face = Random.nextInt(1, 7)
                } else vy = 0f
            }
            return
        }
        // On the floor: it slides to a stop and tips over to lie flat.
        vx *= (1f - (dt * 8f).coerceAtMost(1f))
        spin = 0f
        val flat = kotlin.math.round(angle / 90f) * 90f
        angle += (flat - angle) * (dt * 14f).coerceAtMost(1f)
        if (kotlin.math.abs(flat - angle) < 0.5f && kotlin.math.abs(vx) < 1f) {
            angle = 0f; flips = 0; vx = 0f; resting = true
        }
    }

    private companion object {
        const val GRAVITY = 1500f
        const val LANE_SLACK = 6f
    }
}

private val PREVIEW_FACES = listOf(5, 3, 6)
private val PREVIEW_DIE = 18.dp
private val PREVIEW_CHIP = 22.dp
private val PREVIEW_GAP = 4.dp
private fun DrawScope.bar(at: Offset, size: Size, color: Color) =
    drawRoundRect(color, at, size, CornerRadius(size.height / 2))
