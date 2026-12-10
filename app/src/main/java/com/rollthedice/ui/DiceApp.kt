package com.rollthedice.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rollthedice.DiceViewModel
import com.rollthedice.Notice
import com.rollthedice.R
import com.rollthedice.data.DiceStats
import com.rollthedice.data.Settings
import com.rollthedice.engine.DiceSet
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import com.rollthedice.game.Achievements
import com.rollthedice.game.Ranks
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun DiceApp(vm: DiceViewModel = viewModel()) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val rolling by vm.rolling.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onAppStopped() }

    val themes = remember(settings) { DiceThemes.visible(settings) }
    val theme = DiceThemes.byId(settings?.themeId ?: DiceThemes.all.first().id, themes)
    val revealScope = rememberCoroutineScope()
    val reveal = remember { ThemeReveal(revealScope) }
    // A theme chosen in Settings spreads as a drop, which shows the new background at once.
    val bg by animateColorAsState(theme.background, if (reveal.instant) snap() else tween(400), label = "bg")

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !theme.isDark
                isAppearanceLightNavigationBars = !theme.isDark
            }
        }
    }

    val scheme = if (theme.isDark) {
        darkColorScheme(primary = theme.accent, background = theme.background, surface = theme.surface, onSurface = theme.text, onBackground = theme.text)
    } else {
        lightColorScheme(primary = theme.accent, background = theme.background, surface = theme.surface, onSurface = theme.text, onBackground = theme.text)
    }

    MaterialTheme(colorScheme = scheme) {
      // Lists stop at their ends without the stretch effect, and pressed buttons don't darken (dialogs
      // inherit this too).
      CompositionLocalProvider(
          LocalHold provides vm::onHold,
          LocalRefuse provides vm::onRefuse,
          LocalOverscrollConfiguration provides null,
          LocalIndication provides NoIndication,
          LocalRippleConfiguration provides null,
          LocalThemeReveal provides reveal,
      ) {
        LocalizedContent {
            Box(Modifier.fillMaxSize().themeRevealHost(withScene = true).keyboardAwayOnTapOutside().background(bg)) {
                val s = stats
                val st = settings
                // Wait for the first history load too, so the dice appear showing their last results.
                if (s != null && st != null && history != null) {
                    // A new die or set is shown once its history has loaded (a few ms), so the screen
                    // switches in one step instead of flashing an empty history first.
                    val shown = remember { arrayOfNulls<Settings>(1) }
                    val ready = history?.key == st.historyKey
                    val screen = if (ready || shown[0] == null) st.also { shown[0] = it } else shown[0]!!
                    val entries = history?.takeIf { it.key == screen.historyKey }?.entries
                    MainContent(s, screen, entries, theme, rolling, vm)
                }
                ConfettiOverlay(vm.celebrations, theme, Modifier.fillMaxSize())
                NoticeHost(vm, theme)
            }
        }
      }
    }
}

/** Pressing a button leaves it as it is: no ripple, no darkening. */
private object NoIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node() {}
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 0
}

/** A light vibration for a held (long-pressed) element; dialogs inherit it from the screen. */
internal val LocalHold = staticCompositionLocalOf<() -> Unit> { {} }
/** The vibration of something that can't be done (a double buzz). */
internal val LocalRefuse = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
private fun MainContent(stats: DiceStats, settings: Settings, history: List<List<DieRoll>>?, theme: DiceTheme, rolling: Boolean, vm: DiceViewModel) {
    // The achievements unfold over the screen like a blind, under the rank line (see AchievementsCurtain).
    var showAchievements by remember { mutableStateOf(false) }
    val achievements = remember { Animatable(0f) }
    LaunchedEffect(showAchievements) {
        // Linear here: each step of the opening eases on its own (see achievementsStep).
        achievements.animateTo(if (showAchievements) 1f else 0f, tween(ACHIEVEMENTS_OPEN_MS, easing = LinearEasing))
    }
    BackHandler(enabled = showAchievements) { showAchievements = false }
    var rankBottom by remember { mutableFloatStateOf(0f) }
    val setLineGone by remember { derivedStateOf { achievements.value >= 1f } }
    val set = settings.activeSet
    val entries = history ?: emptyList()
    val lastThrow = entries.lastOrNull()?.takeIf { t -> t.map { it.die } == settings.dice }
    var showSettings by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    // Where the set's name is being changed in place: on the screen (0) or in the unfolded history (1).
    var renamingIn by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(settings.historyKey) { renamingIn = null }
    var soundSample by remember { mutableIntStateOf(0) }
    var dropSound by remember { mutableIntStateOf(0) }
    val revealNow = LocalThemeReveal.current
    DisposableEffect(revealNow) {
        revealNow?.onDrop = { dropSound++ }
        onDispose { revealNow?.onDrop = null }
    }
    // The history unfolds over the screen from its compact block once that block can't show it all;
    // where the block's rows are and where the area starts (in window pixels) tell the panel where
    // to unfold from.
    var historyOpen by remember { mutableStateOf(false) }
    val unfold = remember { Animatable(0f) }
    var compactRows by remember { mutableStateOf(Rect.Zero) }
    var areaOrigin by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(historyOpen) {
        unfold.animateTo(if (historyOpen) 1f else 0f, tween(HISTORY_UNFOLD_MS, easing = FastOutSlowInEasing))
    }
    // Another die or set: the history folds back.
    LaunchedEffect(settings.historyKey) { historyOpen = false }
    BackHandler(enabled = historyOpen) { historyOpen = false }
    val openHistory = { if (entries.size > (if (set == null) DIE_COMPACT_RESULTS else SET_COMPACT_THROWS)) { historyOpen = true; showAchievements = false } }
    // The dice are chosen on the screen itself: the panel unfolds from the top block like the history,
    // the area of the dice shrinks under it, and the dice on the table follow the choice. Once chosen,
    // the scene keeps showing them ([committed]) until the new die or set has loaded.
    var editing by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf<DiceEditorState?>(null) }
    val edit = remember { Animatable(0f) }
    var editorHeight by remember { mutableIntStateOf(0) }
    var committed by remember { mutableStateOf<List<DieType>?>(null) }
    LaunchedEffect(editing) {
        edit.animateTo(if (editing) 1f else 0f, tween(HISTORY_UNFOLD_MS, easing = FastOutSlowInEasing))
    }
    BackHandler(enabled = editing) { editing = false }
    // Going to another menu or panel drops a name being typed (it isn't saved).
    LaunchedEffect(showSettings, showAbout, showAchievements, showLanguage, editing, historyOpen) { renamingIn = null }
    val openEditor = {
        editor = DiceEditorState(settings.die, set)
        historyOpen = false
        showAchievements = false
        editing = true
    }
    // Colors of the dice of a set (palette indices): those being chosen in the set form, else those
    // saved for the set the dice show; kept with [committed] until the new choice has loaded.
    var committedColors by remember { mutableStateOf<List<Int>?>(null) }
    // Saved colors and sets as they are now. The screen may still show the settings of a moment ago
    // (until a new history has loaded), but colors just saved must never be read from that.
    val live by vm.settings.collectAsStateWithLifecycle()
    val liveColors = live?.setColors ?: settings.setColors
    val liveSets = live?.sets ?: settings.sets
    // Colors of the set in use as saved (null: the theme's color for every die).
    val savedColors = set?.let { liveColors[it.id] }
    fun sameColors(a: List<Int>?, b: List<Int>?) = (a ?: emptyList()).let { x ->
        val y = b ?: emptyList()
        (x.isEmpty() || x.all { it < 0 }) && (y.isEmpty() || y.all { it < 0 }) || x == y
    }
    // The chosen dice stay until the new die or set has loaded with its colors too, so the dice
    // never show the old colors for a moment.
    // Which set was chosen: its id, "" for a single die, null when not known yet (a set just created).
    var committedSet by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(settings.dice, committed, savedColors, set?.id) {
        // The very set chosen must be the one shown (another set may have the same dice), with its colors.
        val sameSet = committedSet == null || (set?.id ?: "") == committedSet
        if (committed == settings.dice && sameSet && sameColors(committedColors, savedColors)) committed = null
        else if (committed != null) { delay(COMMIT_WAIT_MS); committed = null }
    }
    fun editorColors(s: DiceEditorState, saved: Map<String, List<Int>> = liveColors): List<Int>? =
        // Colors of a saved set (just saved or as saved) only while the dice are that set's: dice chosen
        // anew have the theme's colors.
        s.form?.colors?.toList() ?: s.shownSaved?.let { shown -> s.heldColors?.takeIf { it.size == shown.size } ?: saved[shown.id] }
    // Colors just saved in the panel are shown until the saved set has them.
    editor?.let { e ->
        val held = e.heldColors
        LaunchedEffect(e, held, liveColors, liveSets) {
            if (held == null) return@LaunchedEffect
            val shown = e.shownSaved
            // Until then they stay (no time limit: going back to the old colors for a moment is the
            // very thing to avoid); a new panel starts without them.
            if (shown != null && shown in liveSets && sameColors(liveColors[shown.id], held)) e.heldColors = null
        }
    }
    fun commit(dice: List<DieType>, setId: String?) {
        committedSet = setId
        // Read the saved colors as they are at the tap: this runs in a click handler made in an earlier
        // composition, whose captured colors may be those from before the last save.
        val savedNow = vm.settings.value?.setColors ?: liveColors
        committedColors = editor?.let { editorColors(it, savedNow) }?.takeIf { it.size == dice.size }
        committed = dice
        editing = false
    }
    // The rows of a set's throws scroll sideways together, in the block and in the unfolded history.
    val setScroll = remember(settings.historyKey) { ScrollState(0) }
    val language = currentLanguage()

    Column(
        Modifier
            .fillMaxSize()
            // Not the keyboard: it only covers the screen (the dice area keeps its size under it).
            .windowInsetsPadding(ScreenInsets),
    ) {
        TitleBar(
            theme, language, settings,
            // Above the area under it: nothing there (a panel coming down, a block taller than the
            // area on a short screen) may cover it.
            modifier = Modifier.zIndex(1f), onLanguage = { showLanguage = true }, onDice = { if (editing) editing = false else openEditor() }, onSettings = { showSettings = true }, onAbout = { showAbout = true })
        // The 3D scene takes the whole area under the title bar and draws the dice below the block
        // on top of it ([panelHeight]). Its surface never changes size when that block does, so a
        // switch between dice and sets can't flash the viewport; the scene itself fades over.
        var panelHeight by remember { mutableIntStateOf(0) }
        val editState = editor
        // The dice shown are a set (numbers) or a single die (its chosen faces). While none are shown
        // (all reset, being swept off) the faces stay as they were, so the swept dice don't change.
        val shownDice = if (editing && editState != null) editState.dice else committed ?: settings.dice
        var numbersOnly by remember { mutableStateOf(shownDice.size > 1) }
        if (shownDice.isNotEmpty()) numbersOnly = shownDice.size > 1
        // Everything of the area stays in it (panels come down from its top edge, under the title bar).
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onGloballyPositioned { areaOrigin = it.positionInRoot() }) {
            DiceView(
                dice = settings.dice,
                initialFaces = if (set == null) listOf(stats.last ?: stats.die.sides) else lastThrow?.map { it.value },
                theme = theme,
                // Sets always show numbers, so mixed dice read the same way; a single die shows the
                // chosen faces, also while it is only being looked at in the dice panel.
                digitFaces = settings.digitFaces || numbersOnly,
                soundEnabled = settings.sound,
                soundSample = soundSample,
                dropSound = dropSound,
                topInset = panelHeight,
                restFaces = if (set == null) stats.last?.let { listOf(it) } else lastThrow?.map { it.value },
                preview = if (editing && editState != null) editState.dice else committed,
                previewInset = if (editing && editorHeight > 0) editorHeight else panelHeight,
                sweep = editing && editState?.swept == true,
                tints = DiceThemes.tints(
                    when {
                        editing && editState != null -> editorColors(editState)
                        committed != null -> committedColors
                        else -> set?.let { liveColors[it.id] }
                    },
                    theme.group,
                ),
                onRollStarted = vm::onRollStarted,
                onImpact = vm::onImpact,
                onRollFinished = vm::onRollFinished,
                onFreeThrow = vm::onFreeThrow,
                modifier = Modifier.fillMaxSize(),
            )
            // The number under the dice changes over with the block above, not ahead of it.
            AnimatedContent(
                targetState = ModeContent(settings, stats, entries),
                contentKey = { it.settings.historyKey },
                transitionSpec = {
                    fadeIn(tween(MODE_FADE_IN, delayMillis = MODE_FADE_OUT)) togetherWith fadeOut(tween(MODE_FADE_OUT))
                },
                contentAlignment = Alignment.BottomCenter,
                modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = 1f - (edit.value / 0.4f).coerceIn(0f, 1f) },
                label = "result",
            ) { m ->
                if (m.settings.activeSet == null) {
                    ResultLabel(m.stats, rolling, theme)
                } else {
                    // The dice of each throw are listed in the rows above; here only the total of the last one.
                    val last = m.entries.lastOrNull()?.takeIf { t -> t.map { it.die } == m.settings.dice }
                    SetSumLabel(last?.sumOf { it.value }, rolling, theme)
                }
            }
        // Switching between dice and sets: the old block fades out, then the new one fades in.
        AnimatedContent(
            targetState = ModeContent(settings, stats, entries),
            contentKey = { it.settings.historyKey },
            transitionSpec = {
                fadeIn(tween(MODE_FADE_IN, delayMillis = MODE_FADE_OUT)) togetherWith fadeOut(tween(MODE_FADE_OUT)) using
                    SizeTransform(clip = false) { _, _ -> snap() }
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .onSizeChanged { panelHeight = it.height }
                // It fades into the dice panel unfolding from it.
                .graphicsLayer { alpha = 1f - (edit.value / 0.4f).coerceIn(0f, 1f) },
            label = "mode",
        ) { m ->
            Column {
                val mSet = m.settings.activeSet
                // With the achievements opening, the set's line folds up first, lifting the rank line.
                // Folded, it is gone altogether (nothing left to tap); it comes back as they fold.
                if (mSet != null && !setLineGone) {
                    Box(
                        Modifier
                            .then(if (showAchievements) Modifier.blockInput() else Modifier)
                            .layout { measurable, constraints ->
                                val pl = measurable.measure(constraints)
                                val k = 1f - achievementsStep(achievements.value, ACH_FOLD)
                                val h = (pl.height * k).roundToInt()
                                layout(pl.width, h) { pl.placeWithLayer(0, h - pl.height) { alpha = k } }
                            },
                    ) {
                        SetNameEditable(mSet, m.settings, theme, renamingIn == 0, onRename = { renamingIn = 0 }, onDone = { renamingIn = null }, onSave = vm::renameSet)
                    }
                }
                RankHeader(
                    m.stats, theme,
                    open = { achievements.value },
                    opened = showAchievements,
                    onBlockBottom = { rankBottom = it },
                    onAchievements = { historyOpen = false; showAchievements = !showAchievements },
                )
                Spacer(Modifier.height(14.dp))
                if (mSet == null) {
                    StatsPanel(m.stats, theme, rolling, m.entries, onHistory = openHistory, onMatrixPlaced = { compactRows = it })
                } else {
                    // Sets have no distribution: the recent throws take that place.
                    SetRollRows(
                        m.entries, theme,
                        onClick = openHistory,
                        scroll = setScroll,
                        onRowsPlaced = { compactRows = it },
                    )
                }
            }
        }
            if (historyOpen || unfold.value > 0f) {
                val compact = compactRows.translate(-areaOrigin)
                if (set != null) {
                    val setName = setDisplayName(settings.nameOf(set))
                    SetHistoryPanel(
                        entries,
                        name = setName,
                        theme = theme,
                        progress = { unfold.value },
                        compact = compact,
                        scroll = setScroll,
                        nameLine = { SetNameEditable(set, settings, theme, renamingIn == 1, onRename = { renamingIn = 1 }, onDone = { renamingIn = null }, onSave = vm::renameSet) },
                        onClear = vm::clearHistory,
                        onCollapse = { historyOpen = false },
                    )
                } else {
                    DieHistoryPanel(
                        entries,
                        name = settings.die.label,
                        theme = theme,
                        progress = { unfold.value },
                        compact = compact,
                        onClear = vm::clearHistory,
                        onCollapse = { historyOpen = false },
                    )
                }
            }
            if (showAchievements || achievements.value > 0f) {
                AchievementsCurtain(stats, theme, top = rankBottom - areaOrigin.y, progress = { achievementsStep(achievements.value, ACH_CURTAIN) }) { showAchievements = false }
            }
            if (editState != null && (editing || edit.value > 0f)) {
                DiceEditorPanel(
                    editState, theme,
                    progress = { edit.value },
                    activeSet = set,
                    sets = settings.sets,
                    setNames = settings.setNames,
                    digitFaces = settings.digitFaces,
                    onHeight = { editorHeight = it },
                    onDigitFaces = vm::setDigitFaces,
                    onSelectDie = { d -> vm.setDie(d); commit(listOf(d), "") },
                    onSelectSet = { s -> vm.selectSet(s); commit(s.dice, s.id) },
                    onUpdateSet = vm::updateSet,
                    onCreateSet = { s, name, colors -> vm.createSet(s, name, colors); commit(s.dice, null) },
                    setColors = liveColors,
                    recentSets = settings.recentSets,
                    onDeleteSets = vm::deleteSets,
                    onCancel = { editing = false },
                    onRefuse = vm::onRefuse,
                )
            }
        }
    }

    if (showAbout) AboutDialog(theme) { showAbout = false }
    if (showLanguage) {
        LanguagePickerDialog(theme, stringResource(R.string.caption_language), selected = language, onSelect = ::applyLanguage) { showLanguage = false }
    }
    if (showSettings) {
        SettingsDialog(
            theme = theme,
            themes = remember(settings) { DiceThemes.visible(settings) },
            lastThemes = settings.lastThemes,
            onTheme = { t -> vm.setTheme(t.id, t.group.ordinal) },
            onSaveTheme = { id, group, bg, accent, die, name -> vm.saveTheme(id, group.ordinal, bg.toArgb(), accent.toArgb(), die.toArgb(), name) },
            onDeleteTheme = vm::deleteTheme,
            sound = settings.sound,
            onSound = { on -> vm.setSound(on); if (on) soundSample++ },
            vibration = settings.vibration,
            onVibration = vm::setVibration,
            onDeleteData = vm::deleteData,
            onDismiss = { showSettings = false },
        )
    }
}

/** What the block under the title bar shows, kept together so a fading-out block keeps its own data. */
private data class ModeContent(val settings: Settings, val stats: DiceStats, val entries: List<List<DieRoll>>)

/** The system bars and the display cutout; the keyboard is left out. */
private val ScreenInsets: WindowInsets
    @Composable get() = WindowInsets.systemBars.union(WindowInsets.displayCutout)

private const val MODE_FADE_OUT = 120
private const val HISTORY_UNFOLD_MS = 420
private const val ACHIEVEMENTS_OPEN_MS = 700

/** The steps of opening the achievements, as parts of the whole: the set's line folds up, the block slides over, the blind comes down. */
private val ACH_FOLD = 0f..0.35f
private val ACH_SLIDE = 0.2f..0.7f
private val ACH_CURTAIN = 0.45f..1f

/** How far along [step] is at [p] (0..1) of the whole opening, eased. */
private fun achievementsStep(p: Float, step: ClosedFloatingPointRange<Float>): Float =
    FastOutSlowInEasing.transform(((p - step.start) / (step.endInclusive - step.start)).coerceIn(0f, 1f))
/** The compact blocks show this many results of a die and throws of a set; more unfold the history. */
private const val DIE_COMPACT_RESULTS = 9
private const val SET_COMPACT_THROWS = 3
private const val MODE_FADE_IN = 220
/** How long the scene keeps showing just-chosen dice while the new die or set loads, at most. */
private const val COMMIT_WAIT_MS = 3000L

@Composable
private fun TitleBar(theme: DiceTheme, language: AppLanguage, settings: Settings, modifier: Modifier = Modifier, onLanguage: () -> Unit, onDice: () -> Unit, onSettings: () -> Unit, onAbout: () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(start = 14.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppTitleButton(theme, onAbout)
        Spacer(Modifier.weight(1f))
        LanguageButton(theme, language, onLanguage)
        val set = settings.activeSet
        if (set == null) {
            DieButton(theme, settings.die.label, onDice, label = settings.die.label) { DieGlyph(settings.die, theme.text, it) }
        } else {
            // A set's name can be long: the button shows only the set icon, the name is under the title bar.
            DieButton(theme, "${setDisplayName(settings.nameOf(set))} (${set.displayLabel})", onDice, label = null) { SetGlyph(theme.text, it) }
        }
        SettingsButton(theme, onSettings)
    }
}

/** The app icon and name as one compact button that opens the About dialog. */
@Composable
private fun AppTitleButton(theme: DiceTheme, onClick: () -> Unit) {
    val description = stringResource(R.string.cd_about)
    // Now and then a gleam runs across the whole button (its rounded shape), over the icon and the name.
    val gleam = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(GLEAM_PAUSE_MIN_MS, GLEAM_PAUSE_MAX_MS))
            gleam.snapTo(0f)
            gleam.animateTo(1f, tween(GLEAM_MS, easing = FastOutSlowInEasing))
            gleam.snapTo(0f)
        }
    }
    // The icon is laid over the button rather than in it, so its hop isn't cut off by the button's shape.
    Box(contentAlignment = Alignment.CenterStart) {
      Row(
        Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .semantics { contentDescription = description }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Spacer(Modifier.size(24.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.app_name),
            color = theme.text,
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            maxLines = 1,
        )
      }
      BouncingAppIcon(theme, Modifier.padding(start = 10.dp))
      val light = theme.background.luminance() > 0.5f
      Spacer(
          Modifier
              .matchParentSize()
              .clip(RoundedCornerShape(22.dp))
              .drawBehind {
                  val g = gleam.value
                  if (g <= 0f || g >= 1f) return@drawBehind
                  val band = size.height * 1.8f
                  val x = -band + (size.width + band * 2) * g
                  val glow = if (light) Color.White.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.22f)
                  drawRect(
                      Brush.linearGradient(
                          0f to Color.Transparent, 0.5f to glow, 1f to Color.Transparent,
                          start = Offset(x - band / 2, 0f), end = Offset(x + band / 2, size.height),
                      ),
                  )
              },
      )
    }
}

/**
 * The app icon of the title bar. Now and then (every half a minute or so) it hops up, turns over
 * twice in the air and lands with a small bounce.
 */
@Composable
private fun BouncingAppIcon(theme: DiceTheme, modifier: Modifier) {
    val lift = remember { Animatable(0f) }
    val turn = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(LOGO_PAUSE_MIN_MS, LOGO_PAUSE_MAX_MS))
            coroutineScope {
                launch { turn.animateTo(720f, tween(LOGO_FLIGHT_MS, easing = FastOutSlowInEasing)) }
                lift.animateTo(1f, tween(LOGO_FLIGHT_MS / 2, easing = LinearOutSlowInEasing))
                lift.animateTo(0f, tween(LOGO_FLIGHT_MS / 2, easing = FastOutLinearInEasing))
                // A small bounce on landing.
                lift.animateTo(0.15f, tween(110, easing = LinearOutSlowInEasing))
                lift.animateTo(0f, tween(130, easing = FastOutLinearInEasing))
            }
            turn.snapTo(0f)
        }
    }
    AppIcon(
        theme,
        modifier
            .size(24.dp)
            .graphicsLayer {
                translationY = -lift.value * LOGO_HOP.toPx()
                rotationZ = turn.value
            },
    )
}

/** The short animation of a title bar icon when it is tapped. */
private const val ICON_KICK_MS = 420
/** The gear turns slowly, like a knob, not a spin. */
private const val GEAR_TURN_MS = 900
private val ICON_HOP = 6.dp

private const val GLEAM_PAUSE_MIN_MS = 24_000L
private const val GLEAM_PAUSE_MAX_MS = 48_000L
private const val GLEAM_MS = 1100

private const val LOGO_PAUSE_MIN_MS = 25_000L
private const val LOGO_PAUSE_MAX_MS = 45_000L
private const val LOGO_FLIGHT_MS = 760
private val LOGO_HOP = 18.dp

/** Die picker button: outline of the current die and its label. */
@Composable
private fun DieButton(theme: DiceTheme, description: String, onClick: () -> Unit, label: String?, glyph: @Composable (Modifier) -> Unit) {
    val dieDescription = stringResource(R.string.cd_die, description)
    // A tap tosses the die a little: it hops and turns a quarter, like the dice on the table.
    val toss = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Row(
        Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(role = Role.Button) {
                scope.launch {
                    toss.snapTo(0f)
                    toss.animateTo(1f, tween(ICON_KICK_MS, easing = LinearEasing))
                }
                onClick()
            }
            .semantics { contentDescription = dieDescription }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph(
            Modifier.size(22.dp).graphicsLayer {
                val p = toss.value
                translationY = -kotlin.math.sin(p * Math.PI.toFloat()) * ICON_HOP.toPx()
                rotationZ = FastOutSlowInEasing.transform(p) * 90f
            },
        )
        if (label != null) {
            Spacer(Modifier.width(6.dp))
            Text(label, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/**
 * The name line of [set], changed in place: a tap hides the composition and shows a field with the
 * name, with a cross (keep the name) and a check (save it) beside it.
 */
@Composable
private fun SetNameEditable(
    set: DiceSet,
    settings: Settings,
    theme: DiceTheme,
    editing: Boolean,
    onRename: () -> Unit,
    onDone: () -> Unit,
    onSave: (DiceSet, String) -> Unit,
) {
    val name = setDisplayName(settings.nameOf(set))
    val fallback = unnamedSetName(settings.sets, settings.setNames, except = set)
    val placeholder = setDisplayName(fallback.ifBlank { null })
    val start = settings.nameOf(set)?.let { setDisplayName(it) } ?: ""
    AnimatedContent(
        editing,
        transitionSpec = { fadeIn(tween(200, delayMillis = 60)) togetherWith fadeOut(tween(120)) using SizeTransform(clip = false) { _, _ -> tween(220) } },
        label = "setNameEdit",
    ) { on ->
        if (!on) {
            SetNameLine(name, set.displayLabel, theme, onRename)
        } else {
            InlineNameField(start, placeholder, theme, onCancel = onDone) { text ->
                onSave(set, text.trim().ifBlank { fallback })
                onDone()
            }
        }
    }
}

/**
 * A name being typed in place of a line: a light strip with the text (no accent outline), then a
 * cross and a check styled like the Cancel and main buttons of dialogs.
 */
@Composable
private fun InlineNameField(start: String, placeholder: String, theme: DiceTheme, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(start, TextRange(start.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // The keyboard goes away first, then the line folds back.
    val done = rememberKeyboardFirst()
    BackHandler { done(onCancel) }
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LightField(text, { text = it }, placeholder, theme, Modifier.weight(1f).focusRequester(focus), height = 40.dp, fontSize = 15.sp) { done { onSave(text.text) } }
        Spacer(Modifier.width(10.dp))
        val cancel = stringResource(R.string.cancel)
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, theme.textMuted.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) { done(onCancel) }
                .semantics { contentDescription = cancel },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Close, contentDescription = null, tint = theme.text, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(8.dp))
        val save = stringResource(R.string.save)
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(theme.accent)
                .clickable(role = Role.Button) { done { onSave(text.text) } }
                .semantics { contentDescription = save },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null, tint = theme.surface, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The selected set under the title bar: a pencil and the user's name (a tap renames the set), and its
 * composition muted on the line below. Each line scrolls sideways if it is longer, with fades and
 * arrows at the hidden ends.
 */
@Composable
private fun SetNameLine(name: String, composition: String, theme: DiceTheme, onRename: () -> Unit) {
    val description = stringResource(R.string.cd_rename_set, name)
    // Both lines take the tap, so the target is big enough.
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = description, onClick = onRename)
            .padding(vertical = 2.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Edit, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            SideScrollLine(name, theme.text, 15.sp, FontWeight.Medium, Modifier.weight(1f), start = 0.dp)
        }
        SideScrollLine(composition, theme.textMuted, 13.sp, FontWeight.Normal)
    }
}

/** One line across the screen that scrolls sideways when it doesn't fit; its arrows take its colour. */
@Composable
private fun SideScrollLine(
    text: String,
    color: Color,
    size: TextUnit,
    weight: FontWeight,
    modifier: Modifier = Modifier.fillMaxWidth(),
    start: Dp = 24.dp,
) {
    val scroll = rememberScrollState()
    Text(
        text,
        color = color,
        fontSize = size,
        fontWeight = weight,
        maxLines = 1,
        softWrap = false,
        modifier = modifier
            .fadingEdges(scroll, arrowColor = color)
            .horizontalScroll(scroll)
            .padding(start = start, end = 24.dp),
    )
}

@Composable
private fun RankHeader(stats: DiceStats, theme: DiceTheme, open: () -> Float, opened: Boolean, onBlockBottom: (Float) -> Unit, onAchievements: () -> Unit) {
    val next = Ranks.next(stats.allTotal)
    var rowWidth by remember { mutableFloatStateOf(0f) }
    var blockX by remember { mutableFloatStateOf(0f) }
    var blockW by remember { mutableFloatStateOf(0f) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Rank on the start side takes the remaining width; achievements sit on the end side with a capped
    // width, so long rank names wrap instead of running into the achievements block. With the
    // achievements open, the rank fades and the achievements block moves over to its place.
    Row(
        Modifier
            .fillMaxWidth()
            .onSizeChanged { rowWidth = it.width.toFloat() }
            .padding(start = 24.dp, end = 12.dp, top = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            Modifier.weight(1f).graphicsLayer {
                val p = achievementsStep(open(), ACH_SLIDE)
                alpha = 1f - (p * 1.5f).coerceAtMost(1f)
                translationX = (if (rtl) 1f else -1f) * 24.dp.toPx() * p
            },
        ) {
            Caption(stringResource(R.string.caption_rank), theme)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(rankIcon(stats.rank), contentDescription = null, tint = theme.accent, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(rankTitleRes(stats.rank)),
                    color = theme.text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Light,
                    lineHeight = 28.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(8.dp))
            ThinProgress(Ranks.progress(stats.allTotal), theme, Modifier.fillMaxWidth(0.85f))
            Spacer(Modifier.height(4.dp))
            Text(
                if (next == null) stringResource(R.string.rank_highest) else stringResource(R.string.rank_next, stringResource(rankTitleRes(next)), (next.threshold - stats.allTotal).toString()),
                color = theme.textMuted,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .onPlaced { blockX = it.positionInParent().x; blockW = it.size.width.toFloat() }
                .onGloballyPositioned { onBlockBottom(it.positionInRoot().y + it.size.height) }
                .graphicsLayer {
                    // Its text stops exactly where the rank's caption starts: the row's content starts
                    // 24 dp in (its padding) and the block has 12 dp inside, so the block goes 12 dp
                    // before the content's start.
                    val inside = 12.dp.toPx()
                    val start = 24.dp.toPx()
                    val end = 12.dp.toPx()
                    val target = if (rtl) rowWidth - start - end - blockW + inside else -inside
                    translationX = (target - blockX) * achievementsStep(open(), ACH_SLIDE)
                },
        ) {
            AchievementsBlock(stats, theme, { achievementsStep(open(), ACH_SLIDE) }, enabled = !opened, onAchievements)
        }
    }
}

/**
 * The achievements over the screen: a blind that comes down from under the rank line ([top], in
 * pixels of the area under the title bar) over the stats, the history and the dice, with the list and
 * "Collapse" like the history's.
 */
@Composable
private fun AchievementsCurtain(stats: DiceStats, theme: DiceTheme, top: Float, progress: () -> Float, onCollapse: () -> Unit) {
    val topDp = with(LocalDensity.current) { top.coerceAtLeast(0f).toDp() }
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = topDp)
            // Taps don't reach the dice under it.
            .pointerInput(Unit) { detectTapGestures { } }
            .drawWithContent {
                clipRect(bottom = size.height * progress()) { this@drawWithContent.drawContent() }
            }
            .background(theme.background),
    ) {
        Box(Modifier.weight(1f).graphicsLayer { alpha = ((progress() - 0.35f) / 0.65f).coerceIn(0f, 1f) }) {
            AchievementsList(
                stats, theme, Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 12.dp),
            )
        }
        CollapseButton(theme, Modifier.graphicsLayer { alpha = ((progress() - 0.5f) / 0.5f).coerceIn(0f, 1f) }, onCollapse)
    }
}

@Composable
private fun AchievementsBlock(stats: DiceStats, theme: DiceTheme, open: () -> Float, enabled: Boolean, onClick: () -> Unit) {
    val opened = Achievements.unlockedTiers(stats.events)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val locale = LocalConfiguration.current.locales[0]
    // The caption and the numbers keep to the end side while closed; as the achievements open they
    // move over to the start side (with the block going to the rank's place) and the arrow goes.
    Layout(
        modifier = Modifier
            .widthIn(max = 184.dp)
            .clip(RoundedCornerShape(12.dp))
            // Open, it is the header of the achievements: only "Collapse" (or Back) folds them.
            .clickable(enabled = enabled, onClick = onClick, role = Role.Button)
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
        content = {
            Text(
                stringResource(R.string.achievements).uppercase(locale),
                color = theme.textMuted,
                fontSize = 11.sp,
                letterSpacing = 2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                // In RTL, write the fraction without spaces so Unicode BiDi keeps it as one left-to-right number.
                Text(
                    if (rtl) "$opened/${Achievements.totalTiers}" else "$opened / ${Achievements.totalTiers}",
                    color = theme.text,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Light,
                    lineHeight = 28.sp,
                    maxLines = 1,
                )
                // The arrow fades and folds away as the achievements open.
                Box(
                    Modifier.layout { measurable, constraints ->
                        val pl = measurable.measure(constraints)
                        val k = 1f - open()
                        val w = (pl.width * k).roundToInt()
                        layout(w, pl.height) { pl.placeRelativeWithLayer(0, 0) { alpha = k } }
                    },
                ) {
                    Text(if (rtl) "‹" else "›", color = theme.textMuted, fontSize = 20.sp, modifier = Modifier.padding(start = 4.dp))
                }
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0)
        val caption = measurables[0].measure(loose)
        val numbers = measurables[1].measure(loose)
        val gap = 2.dp.roundToPx()
        val w = maxOf(caption.width, numbers.width).coerceIn(constraints.minWidth, constraints.maxWidth)
        layout(w, caption.height + gap + numbers.height) {
            val k = 1f - open()
            caption.placeRelative(((w - caption.width) * k).roundToInt(), 0)
            numbers.placeRelative(((w - numbers.width) * k).roundToInt(), caption.height + gap)
        }
    }
}@Composable
private fun SettingsButton(theme: DiceTheme, onClick: () -> Unit) {
    // A tap turns the gear a little further, like a knob.
    val turn = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                scope.launch { turn.animateTo(turn.targetValue + 90f, tween(GEAR_TURN_MS, easing = FastOutSlowInEasing)) }
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Settings,
            contentDescription = stringResource(R.string.cd_settings),
            tint = theme.text,
            modifier = Modifier.size(24.dp).graphicsLayer { rotationZ = turn.value % 360f },
        )
    }
}

@Composable
private fun ResultLabel(stats: DiceStats, rolling: Boolean, theme: DiceTheme, modifier: Modifier = Modifier) {
    Box(modifier.padding(bottom = 28.dp), contentAlignment = Alignment.Center) {
        val last = stats.last
        AnimatedVisibility(
            visible = !rolling && last != null,
            enter = fadeIn(tween(250)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(tween(120)),
        ) {
            Text(last?.toString() ?: "", color = theme.text, fontSize = 56.sp, fontWeight = FontWeight.Thin)
        }
        AnimatedVisibility(visible = stats.total == 0 && !rolling, enter = fadeIn(), exit = fadeOut()) {
            Text(stringResource(R.string.hint_tap), color = theme.textMuted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun SetSumLabel(sum: Int?, rolling: Boolean, theme: DiceTheme, modifier: Modifier = Modifier) {
    Box(modifier.padding(bottom = 28.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = !rolling && sum != null,
            enter = fadeIn(tween(250)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(tween(120)),
        ) {
            Text(sum?.toString() ?: "", color = theme.text, fontSize = 56.sp, fontWeight = FontWeight.Thin)
        }
        AnimatedVisibility(visible = sum == null && !rolling, enter = fadeIn(), exit = fadeOut()) {
            Text(stringResource(R.string.hint_tap_any), color = theme.textMuted, fontSize = 14.sp)
        }
    }
}

@Composable
private fun NoticeHost(vm: DiceViewModel, theme: DiceTheme) {
    var current by remember { mutableStateOf<Notice?>(null) }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.notices.collect { n ->
            current = n
            visible = true
            delay(2400)
            visible = false
            delay(300)
        }
    }
    Box(Modifier.fillMaxWidth().windowInsetsPadding(ScreenInsets), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            val n = current ?: return@AnimatedVisibility
            val (title, subtitle) = noticeText(n)
            Column(
                Modifier
                    .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(theme.surface)
                    .border(1.dp, theme.accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(title, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = theme.textMuted, fontSize = 13.sp)
            }
        }
    }
}

/** Notice title and subtitle in the app language. */
@Composable
private fun noticeText(n: Notice): Pair<String, String> = when (n) {
    is Notice.NewRank -> stringResource(R.string.notice_new_rank) to pluralStringResource(
        R.plurals.notice_rank_rolls, n.rank.threshold,
        stringResource(rankTitleRes(n.rank)), n.rank.threshold.toString(),
    )
    is Notice.NewTier -> stringResource(R.string.notice_achievement, stringResource(achievementTitleRes(n.unlock.achievement.event))) to
        pluralStringResource(R.plurals.notice_tier, n.unlock.goal, n.unlock.tier.toString(), n.unlock.goal.toString())
}

/** Language button: the common "translate" sign (a character and a letter), readable in any language. */
@Composable
private fun LanguageButton(theme: DiceTheme, language: AppLanguage, onClick: () -> Unit) {
    val description = stringResource(R.string.cd_language, language.nativeName)
    val flip = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) {
                scope.launch {
                    flip.snapTo(0f)
                    flip.animateTo(1f, tween(ICON_KICK_MS, easing = FastOutSlowInEasing))
                }
                onClick()
            }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        // A tap flips the sign over, like a card turned to its other language.
        Icon(
            Icons.Rounded.Translate, contentDescription = null, tint = theme.text,
            modifier = Modifier.size(24.dp).graphicsLayer {
                rotationY = flip.value * 360f
                cameraDistance = 12f * density
            },
        )
    }
}

@Composable
internal fun Caption(text: String, theme: DiceTheme) {
    Text(text, color = theme.textMuted, fontSize = 11.sp, letterSpacing = 2.sp)
}

@Composable
internal fun ThinProgress(progress: Float, theme: DiceTheme, modifier: Modifier = Modifier) {
    Box(modifier.height(3.dp).clip(CircleShape).background(theme.textMuted.copy(alpha = 0.25f))) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(3.dp)
                .clip(CircleShape)
                .background(theme.accent),
        )
    }
}

