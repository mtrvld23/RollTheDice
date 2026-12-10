package com.rollthedice.ui

import androidx.compose.material.icons.rounded.FormatColorReset
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.rollthedice.R
import com.rollthedice.data.StatsRepository
import com.rollthedice.engine.DiceSet
import com.rollthedice.engine.DieType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * What is being chosen while the dice are set up on the main screen: how many dice of each type (up to
 * [DiceSet.MAX_DICE] in all; one die selects it, several make a set) and which saved sets are ticked
 * for deletion.
 */
@Stable
internal class DiceEditorState(die: DieType, activeSet: DiceSet?) {
    val counts = mutableStateMapOf<DieType, Int>().apply {
        if (activeSet != null) DieType.entries.forEach { if (activeSet.count(it) > 0) put(it, activeSet.count(it)) } else put(die, 1)
    }
    var selecting by mutableStateOf(false)
    val checked = mutableStateListOf<DiceSet>()
    /** Colors just saved for the picked set, shown until the saved set has them. */
    var heldColors by mutableStateOf<List<Int>?>(null)
    /** The saved set last chosen in the list (or in use as the panel opened). */
    var picked by mutableStateOf(activeSet)
    /**
     * The dice were changed away from those of the picked set: it is no longer the one shown, even if
     * the dice come back to its dice (its colors don't come back either), until a set is picked again.
     */
    var strayed by mutableStateOf(false)
        private set
    /** The saved set the dice show: the one picked, as long as its dice weren't changed. */
    val shownSaved: DiceSet? get() = picked?.takeIf { !strayed && it.sameDice(chosenSet) }
    /** The dice were just cleared with the reset button: they are swept off the table. */
    var swept by mutableStateOf(false)
        private set

    fun reset() {
        counts.clear()
        swept = true
        if (picked != null && form?.isNew != false) strayed = true
        // Colors just saved belong to that set; dice chosen anew start with the theme's colors.
        if (strayed) heldColors = null
    }

    val total: Int get() = counts.values.sum()
    val full: Boolean get() = total >= DiceSet.MAX_DICE
    val chosenSet: DiceSet? get() = DiceSet.of(counts)
    val single: DieType? get() = counts.entries.singleOrNull()?.takeIf { it.value == 1 }?.key

    /** The chosen dice in throw order, as the scene shows them. */
    val dice: List<DieType> get() = DieType.entries.flatMap { t -> List(counts[t] ?: 0) { t } }

    fun set(type: DieType, value: Int) {
        val v = value.coerceIn(0, (counts[type] ?: 0) + DiceSet.MAX_DICE - total)
        if (v == 0) counts.remove(type) else counts[type] = v
        swept = false
        // Changes in the form of a saved set are that set's own changes, not a step away from it.
        val editingSaved = form?.isNew == false
        if (!editingSaved && picked?.sameDice(chosenSet) == false) strayed = true
        if (strayed) heldColors = null
    }

    /** [set] (just saved from its form) is the one the dice show again. */
    fun adopt(set: DiceSet) {
        picked = set
        strayed = false
    }

    fun show(set: DiceSet) {
        picked = set
        strayed = false
        swept = false
        counts.clear()
        DieType.entries.forEach { if (set.count(it) > 0) counts[it] = set.count(it) }
    }

    fun toggleChecked(s: DiceSet) {
        if (s in checked) checked.remove(s) else checked.add(s)
        selecting = checked.isNotEmpty()
    }

    /** The set being named (a new one) or changed (a saved one), shown in place of the list; null: the list. */
    var form by mutableStateOf<SetForm?>(null)
}

/**
 * A set's name and the colors of its dice, as they are being chosen: per die in throw order an index
 * into the die palette of the theme group ([DiceThemes.diePalette]), or −1 for the theme's die color.
 */
@Stable
internal class SetForm(set: DiceSet, val isNew: Boolean, name: String, colors: List<Int>?) {
    /** The set as it was when the form opened (the saved one being changed). */
    val original: DiceSet = set
    /** The dice of the set: they follow the dice chosen above the form. */
    var set by mutableStateOf(set)
        private set
    var name by mutableStateOf(TextFieldValue(name, TextRange(name.length)))
    val colors = mutableStateListOf<Int>().apply { addAll(colors?.takeIf { it.size == set.size } ?: List(set.size) { -1 }) }
    /** The die whose color the palette sets. */
    var die by mutableIntStateOf(0)
    val hasCustom: Boolean get() = colors.any { it >= 0 }

    /**
     * The dice became [new]: the dice kept keep their colors (per type, the first ones), added dice
     * get the theme's color.
     */
    fun resize(new: DiceSet) {
        val old = set.dice
        val byType = old.indices.groupBy({ old[it] }, { colors[it] })
        val seen = HashMap<DieType, Int>()
        val next = new.dice.map { d -> val k = seen.getOrDefault(d, 0); seen[d] = k + 1; byType[d]?.getOrNull(k) ?: -1 }
        set = new
        colors.clear(); colors.addAll(next)
        die = die.coerceIn(0, (new.size - 1).coerceAtLeast(0))
    }
}

/**
 * The dice being set up, unfolded on the main screen like the history: the die types with their
 * counts take the place of the rank and achievements, the saved sets the place of the compact block
 * (a little more, the dice area shrinks for them), and the buttons come last. The dice on the table
 * follow the choice as it is made. It comes down like a blind from the top of the area as [progress]
 * goes from 0 to 1 (and goes back up as it returns to 0).
 * [onHeight] reports that full height.
 */
@Composable
internal fun DiceEditorPanel(
    state: DiceEditorState,
    theme: DiceTheme,
    progress: () -> Float,
    activeSet: DiceSet?,
    sets: List<DiceSet>,
    setNames: Map<String, String>,
    digitFaces: Boolean,
    onHeight: (Int) -> Unit,
    onDigitFaces: (Boolean) -> Unit,
    onSelectDie: (DieType) -> Unit,
    onSelectSet: (DiceSet) -> Unit,
    /** A saved set (as it was) gets new dice, name and colors. */
    onUpdateSet: (DiceSet, DiceSet, String, List<Int>) -> Unit,
    onCreateSet: (DiceSet, String, List<Int>) -> Unit,
    onDeleteSets: (List<DiceSet>) -> Unit,
    onCancel: () -> Unit,
    setColors: Map<String, List<Int>>,
    /** Set ids by when they were last chosen, most recent first. */
    recentSets: List<String>,
    /** A die couldn't be added (there are already [DiceSet.MAX_DICE]): the count shakes, this vibrates. */
    onRefuse: () -> Unit,
) {
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun refuse() {
        onRefuse()
        scope.launch {
            shake.snapTo(0f)
            shake.animateTo(1f, tween(SHAKE_MS, easing = LinearEasing))
            shake.snapTo(0f)
        }
    }
    val form = state.form
    // Back closes the set form first.
    val keyboardFirstBack = rememberKeyboardFirst()
    BackHandler(enabled = form != null) { keyboardFirstBack { state.form = null } }
    var confirmDelete by remember { mutableStateOf(false) }
    // Sets being deleted turn to sand first; they are deleted once all of them have gone.
    var dissolving by remember { mutableStateOf(emptySet<DiceSet>()) }
    val dissolved = remember { mutableSetOf<DiceSet>() }
    val hold = LocalHold.current
    val backdrop = theme.background

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val listMax = (maxHeight * 0.3f).coerceIn(120.dp, 240.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged { onHeight(it.height) }
                // Touches never reach the dice under the panel.
                .pointerInput(Unit) { detectTapGestures { } }
                // A blind: it comes down from the top of the area (from under the title bar) and goes
                // back up the same way.
                .graphicsLayer { translationY = -size.height * (1f - progress()) }
                .background(backdrop)
                .padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 12.dp),
        ) {
            val total = state.total
            val full = state.full
            val single = state.single
            Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                Caption(stringResource(R.string.caption_die), theme)
                Spacer(Modifier.weight(1f))
                // Only a single D6 can have pips (sets always show numbers): then the faces switch
                // takes the place of the count.
                Crossfade(single == DieType.D6, animationSpec = tween(200), label = "facesOrCount") { d6 ->
                    if (d6) {
                        // The accent mark flows from one half to the other (see liquidSpan).
                        val spans = remember { mutableStateListOf(0f to 0f, 0f to 0f) }
                        val target = spans[if (digitFaces) 1 else 0]
                        val (ml, mr) = liquidSpan(target.first, target.second)
                        val markColor = theme.accent
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(theme.textMuted.copy(alpha = 0.12f))
                                .border(1.dp, theme.textMuted.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                                .padding(3.dp)
                                .drawBehind {
                                    if (mr > ml) drawRoundRect(markColor, Offset(ml, 0f), Size(mr - ml, size.height), CornerRadius(8.dp.toPx()))
                                },
                        ) {
                            MiniSegment(stringResource(R.string.faces_pips), !digitFaces, theme, Modifier.onPlaced { spans[0] = it.positionInParent().x.let { x -> x to x + it.size.width } }) { onDigitFaces(false) }
                            MiniSegment(stringResource(R.string.faces_digits), digitFaces, theme, Modifier.onPlaced { spans[1] = it.positionInParent().x.let { x -> x to x + it.size.width } }) { onDigitFaces(true) }
                        }
                    } else {
                        Text(
                            stringResource(R.string.dice_count, total, DiceSet.MAX_DICE),
                            color = if (full) theme.text else theme.textMuted,
                            fontSize = 12.sp,
                            modifier = Modifier.graphicsLayer {
                                val v = shake.value
                                translationX = sin(v * PI.toFloat() * 6f) * (1f - v) * 7.dp.toPx()
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            DieType.entries.chunked(3).forEachIndexed { i, row ->
                if (i > 0) Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { d ->
                        val n = state.counts[d] ?: 0
                        DieTile(
                            d, n, canAdd = !full, locked = false, theme, Modifier.weight(1f),
                            onToggle = { if (n == 0 && full) refuse() else state.set(d, if (n == 0) 1 else 0) },
                            onCount = { if (it > n && full) refuse() else state.set(d, it) },
                        )
                    }
                }
            }
            // A set saved with new dice comes back under a new id: it stays the one picked.
            var before by remember { mutableStateOf(sets) }
            LaunchedEffect(sets) {
                val p = state.picked
                if (p != null && p !in sets) {
                    val prev = before.toSet()
                    sets.firstOrNull { it !in prev && it.sameDice(state.chosenSet) }?.let { state.adopt(it) }
                }
                before = sets
            }
            // A set's form follows the dice chosen above it.
            val chosen = state.chosenSet
            LaunchedEffect(chosen) {
                val f = state.form
                if (f != null && chosen != null && !chosen.sameDice(f.set)) f.resize(chosen)
            }
            // Saved sets with the dice chosen now (none picked from the list): a note and a light fill.
            val sameDice = if (chosen != null && state.shownSaved == null) sets.count { it.sameDice(chosen) } else 0
            // Among them, the set in use on the screen: it is marked as the current one.
            val currentAmong = sameDice > 0 && activeSet != null && activeSet in sets && activeSet.sameDice(chosen)
            // A set being named or changed takes the place of the list.
            AnimatedContent(
                form,
                transitionSpec = {
                    fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(120)) using
                        SizeTransform(clip = true) { _, _ -> tween(300) }
                },
                contentKey = { f -> f?.let { if (it.isNew) "new" else it.original.id } },
                label = "setsOrForm",
            ) { shownForm ->
            Column {
            if (shownForm != null) {
                Spacer(Modifier.height(14.dp))
                SetFormBlock(shownForm, theme, defaultName = setDisplayName(unnamedSetName(sets, setNames, except = shownForm.original.takeUnless { shownForm.isNew }).ifBlank { null }))
            } else if (sets.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                // The header tells how to select sets; while selecting, it ticks or clears them all.
                // The header changes in place as selecting starts or ends: the caption turns into "Select
                // all" (or "Clear selection"), the count into a checkbox, the hint slides away to the left
                // under them, and Delete grows in at the end like a dialog (over the hint's place, so
                // nothing is pushed). Nothing moves up or down.
                val sel by animateFloatAsState(if (state.selecting) 1f else 0f, tween(260, easing = FastOutSlowInEasing), label = "setsHeader")
                val all = state.checked.size == sets.size
                Box(Modifier.fillMaxWidth().height(HEADER_HEIGHT), contentAlignment = Alignment.CenterStart) {
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier
                                .zIndex(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .then(
                                    if (state.selecting) Modifier.toggleable(value = all, role = Role.Checkbox) {
                                        state.checked.clear()
                                        if (all) state.selecting = false else state.checked.addAll(sets)
                                    } else Modifier,
                                )
                                .padding(end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AnimatedContent(
                                when { !state.selecting -> 0; all -> 2; else -> 1 },
                                transitionSpec = {
                                    val up = targetState > initialState
                                    (fadeIn(tween(200, delayMillis = 40)) + slideInVertically(tween(240)) { if (up) it / 2 else -it / 2 }) togetherWith
                                        (fadeOut(tween(140)) + slideOutVertically(tween(200)) { if (up) -it / 2 else it / 2 }) using
                                        SizeTransform(clip = false) { _, _ -> tween(240, easing = FastOutSlowInEasing) }
                                },
                                contentAlignment = Alignment.CenterStart,
                                label = "setsTitle",
                            ) { mode ->
                                when (mode) {
                                    0 -> Caption(stringResource(R.string.caption_sets), theme)
                                    else -> Text(
                                        stringResource(if (mode == 2) R.string.sets_select_none else R.string.sets_select_all),
                                        color = theme.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            // The count turns over into the checkbox.
                            Box(contentAlignment = Alignment.Center) {
                                if (sel < 1f) {
                                    Box(Modifier.graphicsLayer { alpha = 1f - sel; val s = 1f - 0.5f * sel; scaleX = s; scaleY = s; rotationY = 90f * sel }) {
                                        SetCount(sets.size, theme)
                                    }
                                }
                                if (sel > 0f) {
                                    Box(Modifier.graphicsLayer { alpha = sel; val s = 0.5f + 0.5f * sel; scaleX = s; scaleY = s; rotationY = -90f * (1f - sel) }) {
                                        CheckMark(all, theme)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        // The hint slides left under the caption and the checkbox (and back out from under them).
                        Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                            if (sel < 1f) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { translationX = -size.width * sel; alpha = 1f - sel * 0.6f }
                                        .then(if (state.selecting) Modifier.blockInput() else Modifier),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    AnimatedContent(
                                    if (sameDice > 0) sameDice to currentAmong else null,
                                    transitionSpec = {
                                    if (targetState != null && initialState == null) {
                                    (slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(200))) togetherWith fadeOut(tween(120))
                                    } else if (targetState == null) {
                                    fadeIn(tween(200, delayMillis = 60)) togetherWith
                                    (slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(160)))
                                    } else {
                                    fadeIn(tween(180)) togetherWith fadeOut(tween(120))
                                    } using SizeTransform(clip = false) { _, _ -> snap() }
                                    },
                                    contentAlignment = Alignment.CenterStart,
                                    modifier = Modifier.fillMaxSize(),
                                    label = "setsHint",
                                    ) { note ->
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                                    if (note != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                    stringResource(R.string.sets_same_dice, note.first),
                                    color = theme.text,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                    .weight(1f, fill = false)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(theme.textMuted.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                    if (note.second) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                    stringResource(R.string.sets_current),
                                    color = theme.accent,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(theme.accent.copy(alpha = 0.16f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                    }
                                    }
                                    } else {
                                    Text(
                                    stringResource(R.string.sets_hold_hint),
                                    color = theme.textMuted.copy(alpha = 0.8f),
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    maxLines = 2,
                                    )
                                    }
                                    }
                                    }
                                }
                            }
                        }
                    }
                    if (sel > 0f) {
                        Box(
                            Modifier
                                .align(Alignment.CenterEnd)
                                .graphicsLayer {
                                    alpha = (sel * 1.6f).coerceAtMost(1f)
                                    val s = 0.8f + 0.2f * sel
                                    scaleX = s
                                    scaleY = s
                                }
                                .then(if (state.selecting) Modifier else Modifier.blockInput()),
                        ) {
                            DeleteSelectedButton(theme) { confirmDelete = true }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                val listScroll = rememberScrollState()
                Column(
                    Modifier
                        .heightIn(max = listMax)
                        .scrollbar(listScroll, theme.textMuted.copy(alpha = 0.45f))
                        .fadingEdges(listScroll, vertical = true)
                        .verticalScroll(listScroll)
                        .padding(end = if (listScroll.maxValue in 1 until Int.MAX_VALUE) 10.dp else 0.dp),
                ) {
                    // The set in use first, then the others from the most recently chosen; those never
                    // chosen after them, newest first. The order is taken as the panel opens, so it doesn't
                    // reshuffle while sets are looked at.
                    val ordered = remember(sets) {
                        val recent = recentSets
                        sets.asReversed().sortedBy { s ->
                            when {
                                s == activeSet -> -1
                                else -> recent.indexOf(s.id).let { if (it < 0) Int.MAX_VALUE else it }
                            }
                        }
                    }
                    ordered.forEach { s ->
                        key(s.id) {
                            val editName = setNames[s.id]?.let { setDisplayName(it) } ?: ""
                            SandDissolve(
                                dissolving = s in dissolving,
                                onGone = {
                                    dissolved += s
                                    if (dissolved.containsAll(dissolving)) {
                                        onDeleteSets(dissolving.toList())
                                        dissolved.clear()
                                        dissolving = emptySet()
                                    }
                                },
                            ) {
                            Column {
                            SetRow(
                                // The set the dice on the table show now is marked.
                                s, setNames[s.id], s == state.shownSaved, theme,
                                sameDice = sameDice > 0 && s.sameDice(chosen),
                                current = currentAmong && s == activeSet,
                                selecting = state.selecting,
                                checked = s in state.checked,
                                onSelect = { if (state.selecting) state.toggleChecked(s) else state.show(s) },
                                onHold = { hold(); state.toggleChecked(s) },
                                onRename = {
                                    state.show(s)
                                    state.form = SetForm(s, isNew = false, editName, setColors[s.id])
                                },
                            )
                            Spacer(Modifier.height(8.dp))
                            }
                            }
                        }
                    }
                }
            }
            }
            }
            Spacer(Modifier.height(if (sets.isEmpty() && form == null) 16.dp else 6.dp))
            val chosenSet = state.chosenSet
            val saved = state.shownSaved?.takeIf { it in sets }
            val isSaved = saved != null
            val keyboardFirst = rememberKeyboardFirst()
            val fallbackNew = unnamedSetName(sets, setNames, except = null)
            val fallbackOld = form?.let { unnamedSetName(sets, setNames, except = it.original) } ?: ""
            BoxWithConstraints(Modifier.fillMaxWidth()) {
            // The primary button may take all but the reset button and a Cancel wide enough for its word.
            val primaryMax = (maxWidth - 46.dp - 20.dp - MIN_CANCEL).coerceAtLeast(MIN_PRIMARY)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ResetButton(enabled = total > 0 && form == null, theme = theme) { state.reset() }
                // In the set form: back to the list, and create or save the set.
                // The primary button is as wide as its label (animated as the label changes, within bounds);
                // Cancel takes the rest of the row.
                Box(Modifier.weight(1f)) { OutlineButton(stringResource(R.string.cancel), theme) { if (form != null) keyboardFirst { state.form = null } else onCancel() } }
                val primaryText = stringResource(
                    when {
                        form != null -> if (form.isNew) R.string.set_create_action else R.string.save
                        chosenSet != null && !isSaved -> R.string.set_create
                        else -> R.string.dice_roll
                    },
                )
                // One animated width for the button: Cancel takes exactly the rest of the row, so its
                // edge and the button's start edge move together; the end edge stays put.
                val primaryWidth by animateDpAsState(
                    primaryButtonWidth(primaryText).coerceIn(MIN_PRIMARY, primaryMax),
                    tween(PRIMARY_RESIZE_MS, easing = FastOutSlowInEasing),
                    label = "primaryWidth",
                )
                Box(Modifier.width(primaryWidth)) {
                    PrimaryButton(
                        fitText = true,
                        text = primaryText,
                        enabled = if (form != null) chosenSet != null else single != null || chosenSet != null,
                        theme = theme,
                    ) {
                        when {
                            // The keyboard goes away first, then the panel folds.
                            form != null && form.isNew -> keyboardFirst { onCreateSet(chosenSet ?: form.set, form.name.text.trim().ifBlank { fallbackNew }, form.colors.toList()) }
                            form != null -> keyboardFirst {
                                state.adopt(form.original)
                                state.heldColors = form.colors.toList()
                                onUpdateSet(form.original, chosenSet ?: form.set, form.name.text.trim().ifBlank { fallbackOld }, form.colors.toList())
                                state.form = null
                            }
                            single != null -> onSelectDie(single)
                            chosenSet != null && !isSaved -> state.form = SetForm(chosenSet, isNew = true, "", null)
                            saved != null -> onSelectSet(saved)
                        }
                    }
                }
            }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            theme,
            title = stringResource(R.string.sets_delete_title),
            message = stringResource(R.string.sets_delete_message),
            action = stringResource(R.string.data_delete_action),
            onConfirm = {
                dissolving = state.checked.toSet()
                state.checked.clear()
                state.selecting = false
                confirmDelete = false
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

/** One half of the small pips / numbers switch. */
private const val SHAKE_MS = 420

@Composable
private fun MiniSegment(label: String, selected: Boolean, theme: DiceTheme, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // The chosen one is marked in the accent by the switch behind it, like the main button.
    val text by animateColorAsState(if (selected) theme.surface else theme.textMuted, tween(200), label = "segmentText")
    Box(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .height(24.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        // An explicit line height, so the label sits in the middle of its block (not on a tall body line).
        Text(
            label,
            color = text,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** A thin scrollbar at the end edge, shown while the content is longer than the view. */
private fun Modifier.scrollbar(state: androidx.compose.foundation.ScrollState, color: Color): Modifier = drawWithContent {
    drawContent()
    val max = state.maxValue
    if (max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
    val view = size.height
    val thumb = (view * view / (view + max)).coerceAtLeast(24.dp.toPx())
    val y = (view - thumb) * state.value / max
    val w = 3.dp.toPx()
    val x = if (layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl) 0f else size.width - w
    drawRoundRect(color, Offset(x, y), Size(w, thumb), CornerRadius(w / 2))
}

/**
 * The name to store for a set the user leaves unnamed: none (it shows the default "New set") while no
 * other set is called that, otherwise the default name with the first free number from 1 ("New set 1").
 */
@Composable
internal fun unnamedSetName(sets: List<DiceSet>, names: Map<String, String>, except: DiceSet?): String {
    val others = sets.filter { it != except }.map { names[it.id] }
    if (others.none { it == null }) return ""
    val taken = others.mapNotNull { it?.let(StatsRepository::defaultNumber) }.toSet()
    var n = 1
    while (n in taken) n++
    return StatsRepository.numberedDefault(n)
}

/** The name of [set] the user gave it, or the default "New set" (with its number, if it has one), in the app language. */
@Composable
fun setDisplayName(name: String?): String {
    val base = stringResource(R.string.set_default_name)
    if (name == null) return base
    return StatsRepository.defaultNumber(name)?.let { "$base $it" } ?: name
}
/**
 * A die type with its count: the minus and plus buttons at the sides, each set apart by a line, and in
 * the middle the die's outline and name over the count, shown on an accent block like the main button
 * once the die is chosen. Tapping the middle adds the die or takes it off.
 */
@Composable
private fun DieTile(
    die: DieType,
    count: Int,
    canAdd: Boolean,
    locked: Boolean,
    theme: DiceTheme,
    modifier: Modifier,
    onToggle: () -> Unit,
    onCount: (Int) -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val selected = count > 0
    val line = if (selected) theme.accent.copy(alpha = 0.55f) else theme.textMuted.copy(alpha = 0.25f)
    // On a narrow screen the tile gets narrower steps and leaves out the die's icon, so its name
    // always fits in full.
    BoxWithConstraints(modifier) {
    val narrow = maxWidth < NARROW_TILE
    val step = if (narrow) 24.dp else 30.dp
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .graphicsLayer { alpha = if (locked) 0.45f else 1f }
            .clip(shape)
            // No accent ring: the count and the lines tell a chosen die; its outline is only a little lighter.
            .border(1.dp, theme.textMuted.copy(alpha = if (selected) 0.45f else 0.25f), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton("−", stringResource(R.string.cd_fewer, die.label), selected && !locked, theme, step) { onCount(count - 1) }
        Box(Modifier.width(1.dp).height(40.dp).background(line))
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .toggleable(value = selected, enabled = !locked, role = Role.Checkbox, onValueChange = { onToggle() }),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!narrow) {
                    DieGlyph(die, if (selected) theme.text else theme.textMuted.copy(alpha = if (canAdd) 1f else 0.5f), Modifier.size(15.dp))
                    Spacer(Modifier.width(3.dp))
                }
                Text(
                    die.label,
                    color = if (selected) theme.text else theme.textMuted,
                    fontSize = 13.sp,
                    lineHeight = 15.sp,
                    maxLines = 1,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                )
            }
            Spacer(Modifier.height(5.dp))
            val pill by animateColorAsState(if (selected) theme.accent else theme.textMuted.copy(alpha = 0.14f), tween(180), label = "countPill")
            Text(
                count.toString(),
                color = if (selected) theme.surface else theme.textMuted,
                fontSize = 13.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(pill)
                    .widthIn(min = 30.dp)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        Box(Modifier.width(1.dp).height(40.dp).background(line))
        StepButton("+", stringResource(R.string.cd_more, die.label), !locked, theme, step, dim = !canAdd) { onCount(count + 1) }
    }
    }
}

/** Below this width a die's tile goes compact (see [DieTile]). */
private val NARROW_TILE = 104.dp

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, theme: DiceTheme, width: Dp, dim: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .width(width)
            .fillMaxHeight()
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = if (enabled && !dim) theme.text else theme.textMuted.copy(alpha = 0.35f), fontSize = 20.sp)
    }
}

/**
 * The form of a set in place of the list: its name, then its dice in a row (like the history) to pick
 * one, the colors for it (those of the theme's group: the theme's own die color first) and a button
 * that gives all dice the theme's color again. A die with a color of its own is marked.
 */
@Composable
private fun SetFormBlock(form: SetForm, theme: DiceTheme, defaultName: String) {
    val palette = DiceThemes.diePalette(theme.group)
    Column(Modifier.fillMaxWidth()) {
        Caption(stringResource(if (form.isNew) R.string.set_name_title else R.string.set_edit_title).uppercase(), theme)
        Spacer(Modifier.height(8.dp))
        val keyboardFirst = rememberKeyboardFirst()
        LightField(form.name, { form.name = it }, defaultName, theme, Modifier.fillMaxWidth(), maxLength = MAX_NAME) { keyboardFirst { } }
        Spacer(Modifier.height(12.dp))
        Caption(stringResource(R.string.caption_dice_colors), theme)
        Spacer(Modifier.height(3.dp))
        val diceScroll = rememberScrollState()
        Row(
            Modifier.fillMaxWidth().fadingEdges(diceScroll, arrowColor = theme.text).horizontalScroll(diceScroll).animateContentSize(tween(220))
                // Room for the color dots, which stand a little past the chips' corners.
                .padding(top = 5.dp, end = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Each die keeps its key (type and number among its type), so dice added above come in
            // with a little pop and the others slide along.
            val seen = HashMap<DieType, Int>()
            form.set.dice.forEachIndexed { i, d ->
                val k = seen.getOrDefault(d, 0).also { seen[d] = it + 1 }
                key(d, k) {
                    val idx = form.colors.getOrElse(i) { -1 }
                    val appear = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { appear.animateTo(1f, tween(220, easing = FastOutSlowInEasing)) }
                    Box(Modifier.graphicsLayer { alpha = appear.value; scaleX = 0.7f + 0.3f * appear.value; scaleY = scaleX }) {
                        DieChip(
                            d, color = palette.getOrNull(idx) ?: theme.dieBody, selected = i == form.die,
                            custom = idx >= 0, theme = theme,
                        ) { form.die = i }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val colorScroll = rememberScrollState()
        val current = form.colors.getOrElse(form.die) { -1 }
        // The theme's own color stays pinned at the start; the other colors scroll on past it.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ColorDot(theme.dieBody, current < 0, theme, stringResource(R.string.cd_theme_color), themeOwn = true) { form.colors[form.die] = -1 }
            Row(
                Modifier.weight(1f).fadingEdges(colorScroll, arrowColor = theme.text).horizontalScroll(colorScroll),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DiceThemes.diePaletteOrder.forEachIndexed { n, i ->
                    ColorDot(palette[i], current == i, theme, stringResource(R.string.cd_color, n + 1)) { form.colors[form.die] = i }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(enabled = form.hasCustom, role = Role.Button) { for (i in form.colors.indices) form.colors[i] = -1 }
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val c = if (form.hasCustom) theme.text else theme.textMuted.copy(alpha = 0.45f)
            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = c, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.set_colors_reset), color = c, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * One die of a set in its color, shaped like a die's chip in the history (its name over its outline in
 * place of the number), with its name and outline in the color of its pips; a dot in the corner marks a
 * color of its own.
 */
@Composable
private fun DieChip(die: DieType, color: Color, selected: Boolean, custom: Boolean, theme: DiceTheme, onClick: () -> Unit) {
    val ring by animateColorAsState(if (selected) theme.accent else theme.accent.copy(alpha = 0f), tween(180), label = "chipRing")
    val dot by animateColorAsState(color, tween(220), label = "chipDot")
    val wide = die.sides >= 10
    Box {
        Column(
            Modifier
                .border(1.5.dp, ring, RoundedCornerShape(12.dp))
                .padding(3.dp)
                .width(if (wide) 44.dp else 40.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(theme.textMuted.copy(alpha = if (selected) 0.18f else 0.1f))
                .clickable(role = Role.RadioButton, onClick = onClick)
                .semantics { this.selected = selected }
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(die.label, color = theme.textMuted, fontSize = 11.sp, lineHeight = 13.sp, maxLines = 1, softWrap = false)
            Box(Modifier.height(23.dp), contentAlignment = Alignment.Center) {
                DieGlyph(die, if (selected) theme.text else theme.textMuted, Modifier.size(19.dp))
            }
        }
        // The die's own color, in the corner: there only when it has one.
        androidx.compose.animation.AnimatedVisibility(
            custom,
            // A little past the chip's corner, clear of the die's name.
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp),
            enter = fadeIn(tween(160)) + scaleIn(tween(200)),
            exit = fadeOut(tween(140)) + scaleOut(tween(160)),
        ) {
            Box(
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(theme.background)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .colorSwatch(dot, theme),
            )
        }
    }
}
/**
 * A color to pick for a die. [themeOwn]: the theme's own die color, which a die goes back to; it
 * carries the "no color of its own" sign.
 */
@Composable
private fun ColorDot(color: Color, selected: Boolean, theme: DiceTheme, description: String, themeOwn: Boolean = false, onClick: () -> Unit) {
    val ring by animateColorAsState(if (selected) theme.accent else theme.accent.copy(alpha = 0f), tween(180), label = "dotRing")
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .border(2.dp, ring, CircleShape)
            .padding(4.dp)
            .clip(CircleShape)
            .colorSwatch(color, theme)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected; contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        if (themeOwn) Icon(Icons.Rounded.FormatColorReset, contentDescription = null, tint = pipColorOn(color), modifier = Modifier.size(16.dp))
    }
}

/**
 * A color circle's fill and outline. A color close to the background (black on a dark theme, dark grey
 * on a mid-tone one, white on a light one) gets a clear outline, so it reads as a color and not as a gap,
 * and close colors (black and dark grey, white and light grey) stay apart.
 */
internal fun Modifier.colorSwatch(color: Color, theme: DiceTheme): Modifier {
    val l1 = color.luminance() + 0.05f
    val l2 = theme.background.luminance() + 0.05f
    val contrast = maxOf(l1, l2) / minOf(l1, l2)
    val outline = if (contrast < SWATCH_MIN_CONTRAST) theme.text.copy(alpha = 0.6f) else theme.textMuted.copy(alpha = 0.3f)
    val width = if (contrast < SWATCH_MIN_CONTRAST) 1.5.dp else 1.dp
    return background(color).border(width, outline, CircleShape)
}

/** Below this contrast with the background a color circle gets a clear outline. */
private const val SWATCH_MIN_CONTRAST = 1.8f

/** The pips or numbers on a die of [body] color, as themes make them: dark on a light die, light on a dark one. */
internal fun pipColorOn(body: Color): Color =
    if (body.luminance() > 0.4f) androidx.compose.ui.graphics.lerp(body, Color.Black, 0.8f)
    else androidx.compose.ui.graphics.lerp(body, Color.White, 0.88f)
/** Clears the chosen dice, so a new selection starts from nothing. */
@Composable
private fun ResetButton(enabled: Boolean, theme: DiceTheme, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val description = stringResource(R.string.cd_dice_reset)
    Box(
        Modifier
            .size(46.dp)
            .clip(shape)
            .border(1.dp, theme.textMuted.copy(alpha = if (enabled) 0.4f else 0.2f), shape)
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Refresh,
            contentDescription = null,
            tint = if (enabled) theme.text else theme.textMuted.copy(alpha = 0.4f),
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
internal fun PrimaryButton(text: String, enabled: Boolean, theme: DiceTheme, fitText: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (enabled) theme.accent else theme.textMuted.copy(alpha = 0.2f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = if (fitText) PRIMARY_PADDING else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) theme.surface else theme.textMuted,
            style = LocalTextStyle.current.merge(PrimaryLabel),
            textAlign = TextAlign.Center,
            maxLines = if (fitText) 1 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A secondary action (Cancel) next to a [PrimaryButton]: outlined, same height. */
@Composable
internal fun OutlineButton(text: String, theme: DiceTheme, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, theme.textMuted.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = theme.text, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}

/**
 * A saved set: the user's name, and its composition muted under it. Tap selects it, the pencil renames it.
 * Holding it starts selecting sets for deletion: the icons turn into checkboxes and taps tick sets.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SetRow(
    set: DiceSet,
    name: String?,
    active: Boolean,
    theme: DiceTheme,
    /** The set has the dice chosen now (and none is picked): a light fill marks it. */
    sameDice: Boolean = false,
    /** The set in use, whose dice were changed and came back to its dice: a dashed line runs round it. */
    current: Boolean = false,
    selecting: Boolean,
    checked: Boolean,
    onSelect: () -> Unit,
    onHold: () -> Unit,
    onRename: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val title = setDisplayName(name)
    val highlighted = if (selecting) checked else active
    val fill by animateColorAsState(theme.textMuted.copy(alpha = if (sameDice && !selecting) 0.12f else 0f), tween(200), label = "setFill")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .then(
                if (current && !selecting) Modifier.marchingBorder(theme.accent, 14.dp)
                else Modifier.border(if (highlighted) 2.dp else 1.dp, if (highlighted) theme.accent else theme.textMuted.copy(alpha = 0.25f), shape),
            )
            .combinedClickable(role = Role.Button, onClick = onSelect, onLongClick = onHold)
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            // The set's icon turns over into a checkbox (and back), like the count in the header.
            AnimatedContent(
                selecting,
                transitionSpec = {
                    (fadeIn(tween(180, delayMillis = 60)) + scaleIn(tween(240, easing = FastOutSlowInEasing), initialScale = 0.4f)) togetherWith
                        (fadeOut(tween(140)) + scaleOut(tween(180), targetScale = 0.4f))
                },
                contentAlignment = Alignment.Center,
                label = "setIcon",
            ) { on ->
                if (on) CheckMark(checked, theme)
                else SetGlyph(if (active) theme.text else theme.textMuted, Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            ScrollingLine(title, if (highlighted) theme.text else theme.textMuted, 15.sp, if (active) FontWeight.Medium else FontWeight.Normal)
            ScrollingLine(set.displayLabel, theme.textMuted.copy(alpha = 0.75f), 12.sp, FontWeight.Normal)
        }
        AnimatedVisibility(!selecting, enter = fadeIn(tween(180)) + expandHorizontally(tween(180)), exit = fadeOut(tween(150)) + shrinkHorizontally(tween(180))) {
            val renameDescription = stringResource(R.string.cd_rename_set, title)
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button, onClickLabel = renameDescription, onClick = onRename)
                    .semantics { contentDescription = renameDescription },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** How many sets there are, as a small pill next to the caption. */
@Composable
private fun SetCount(n: Int, theme: DiceTheme) {
    Text(
        n.toString(),
        color = theme.textMuted,
        fontSize = 11.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(theme.textMuted.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 1.dp),
    )
}

/** One line of text; a long one scrolls sideways, with fades and arrows at the hidden ends. */
@Composable
private fun ScrollingLine(text: String, color: Color, size: TextUnit, weight: FontWeight) {
    val scroll = rememberScrollState()
    Text(
        text,
        color = color,
        fontSize = size,
        lineHeight = size * 1.3f,
        fontWeight = weight,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.fadingEdges(scroll, width = 18.dp, arrowColor = color).horizontalScroll(scroll),
    )
}

/** A checkbox square: an outline, or filled with the accent and a tick. */
@Composable
private fun CheckMark(checked: Boolean, theme: DiceTheme) {
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(20.dp)
            .clip(shape)
            .then(if (checked) Modifier.background(theme.accent) else Modifier.border(1.5.dp, theme.textMuted, shape)),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Rounded.Check, contentDescription = null, tint = theme.surface, modifier = Modifier.size(16.dp))
    }
}

/** A dashed line round the element (corner radius [corner]) that keeps running round it. */
private fun Modifier.marchingBorder(color: Color, corner: Dp): Modifier = composed {
    val run = rememberInfiniteTransition(label = "march")
    val phase by run.animateFloat(0f, 1f, infiniteRepeatable(tween(MARCH_MS, easing = LinearEasing)), label = "marchPhase")
    drawWithContent {
        drawContent()
        val w = 2.dp.toPx()
        val dash = 7.dp.toPx()
        val gap = 5.dp.toPx()
        drawRoundRect(
            color,
            topLeft = Offset(w / 2, w / 2),
            size = Size(size.width - w, size.height - w),
            cornerRadius = CornerRadius(corner.toPx() - w / 2),
            style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, gap), -phase * (dash + gap))),
        )
    }
}

private const val MARCH_MS = 700
private val HEADER_HEIGHT = 40.dp


/** "Delete" in the sets header while sets are ticked; it asks to confirm. */
@Composable
private fun DeleteSelectedButton(theme: DiceTheme, onClick: () -> Unit) {
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .clip(RoundedCornerShape(10.dp))
            // A block of its own, so where it can be tapped is clear.
            .background(theme.textMuted.copy(alpha = 0.12f))
            .border(1.dp, theme.textMuted.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Delete, contentDescription = null, tint = theme.text, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.data_delete_action), color = theme.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** Edits the user's name of a set (or names a new one); an empty field keeps the default name. */
@Composable
internal fun RenameSetDialog(
    theme: DiceTheme,
    name: String?,
    set: DiceSet,
    title: String = stringResource(R.string.set_rename_title),
    action: String = stringResource(R.string.save),
    /** The name an empty field gives the set (shown as the field's placeholder). */
    defaultName: String = stringResource(R.string.set_default_name),
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val shownName = name?.let { setDisplayName(it) } ?: ""
    var text by remember { mutableStateOf(TextFieldValue(shownName, TextRange(shownName.length))) }
    val focus = remember { FocusRequester() }
    DialogCard(theme, onDismiss) {
        Text(title, color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Light)
        Spacer(Modifier.height(4.dp))
        Text(set.displayLabel, color = theme.textMuted, fontSize = 13.sp)
        Spacer(Modifier.height(16.dp))
        LightField(text, { text = it }, defaultName, theme, Modifier.fillMaxWidth().focusRequester(focus), maxLength = MAX_NAME) { onSave(text.text) }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { OutlineButton(stringResource(R.string.cancel), theme, onDismiss) }
            Box(Modifier.weight(1f)) {
                PrimaryButton(action, enabled = true, theme = theme) { onSave(text.text) }
            }
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

private const val MAX_NAME = 40
private val MIN_PRIMARY = 120.dp
private val PRIMARY_PADDING = 22.dp
private const val PRIMARY_RESIZE_MS = 220
private val PrimaryLabel = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)

/** How wide a [PrimaryButton] with `fitText` wants to be for [text]: its label and padding. */
@Composable
private fun primaryButtonWidth(text: String): Dp {
    val measurer = rememberTextMeasurer()
    val style = LocalTextStyle.current.merge(PrimaryLabel)
    val density = LocalDensity.current
    val label = remember(text, measurer, density, style) { measurer.measure(text, style, maxLines = 1).size.width }
    return with(density) { label.toDp() } + PRIMARY_PADDING * 2 + 1.dp
}
private val MIN_CANCEL = 92.dp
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
val DiceSet.displayLabel: String get() = "$LRI$label$PDI"

/** Left-to-right isolate and its end, as escapes so the source shows no invisible characters. */
private const val LRI = "⁦"
private const val PDI = "⁩"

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
