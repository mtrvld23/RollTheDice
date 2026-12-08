package com.rollthedice.ui

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rollthedice.DiceViewModel
import com.rollthedice.Notice
import com.rollthedice.R
import com.rollthedice.data.DiceStats
import com.rollthedice.data.Settings
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import com.rollthedice.game.Achievements
import com.rollthedice.game.Ranks
import kotlinx.coroutines.delay

@Composable
fun DiceApp(vm: DiceViewModel = viewModel()) {
    val stats by vm.stats.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val rolling by vm.rolling.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()

    val theme = DiceThemes.byId(settings?.themeId ?: DiceThemes.all.first().id)
    val bg by animateColorAsState(theme.background, tween(400), label = "bg")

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
        LocalizedContent {
            Box(Modifier.fillMaxSize().background(bg)) {
                val s = stats
                val st = settings
                // Wait for the first history load too, so the dice appear showing their last results.
                if (s != null && st != null && history != null) {
                    // While another die's history loads, show an empty one rather than the old one.
                    val entries = history?.takeIf { it.key == st.historyKey }?.entries
                    MainContent(s, st, entries, theme, rolling, vm)
                }
                ConfettiOverlay(vm.celebrations, theme, Modifier.fillMaxSize())
                NoticeHost(vm, theme)
            }
        }
    }
}

@Composable
private fun MainContent(stats: DiceStats, settings: Settings, history: List<List<DieRoll>>?, theme: DiceTheme, rolling: Boolean, vm: DiceViewModel) {
    var showAchievements by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    val set = settings.activeSet
    val entries = history ?: emptyList()
    val lastThrow = entries.lastOrNull()?.takeIf { t -> t.map { it.die } == settings.dice }
    var showSettings by remember { mutableStateOf(false) }
    var showDice by remember { mutableStateOf(false) }
    var showLanguage by remember { mutableStateOf(false) }
    val language = currentLanguage()

    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        TitleBar(theme, language, settings, onLanguage = { showLanguage = true }, onDice = { showDice = true }, onSettings = { showSettings = true })
        if (set != null) SetNameLine(set.displayLabel, theme)
        RankHeader(stats, theme, onAchievements = { showAchievements = true })
        Spacer(Modifier.height(14.dp))
        if (set == null) {
            StatsPanel(stats, theme, rolling, entries, onHistory = { showHistory = true })
        } else {
            // Sets have no distribution: the recent throws take that place.
            SetRollRows(entries, theme, onClick = { showHistory = true })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            DiceView(
                dice = settings.dice,
                initialFaces = if (set == null) listOf(stats.last ?: stats.die.sides) else lastThrow?.map { it.value },
                theme = theme,
                digitFaces = settings.digitFaces,
                soundEnabled = settings.sound,
                hapticsEnabled = settings.vibration,
                onRollStarted = vm::onRollStarted,
                onRollFinished = vm::onRollFinished,
                modifier = Modifier.fillMaxSize(),
            )
            if (set == null) {
                ResultLabel(stats, rolling, theme, Modifier.align(Alignment.BottomCenter))
            } else {
                // The dice of each throw are listed in the rows above; here only the total of the last one.
                SetSumLabel(lastThrow?.sumOf { it.value }, rolling, theme, Modifier.align(Alignment.BottomCenter))
            }
        }
    }

    if (showAchievements) AchievementsDialog(stats, theme) { showAchievements = false }
    if (showHistory) {
        HistoryDialog(entries, set?.displayLabel ?: settings.die.label, isSet = set != null, theme) { showHistory = false }
    }
    if (showDice) {
        DicePickerDialog(
            theme,
            die = settings.die,
            activeSet = set,
            sets = settings.sets,
            onSelectDie = vm::setDie,
            onSelectSet = vm::selectSet,
            onDeleteSet = vm::deleteSet,
        ) { showDice = false }
    }
    if (showLanguage) {
        LanguagePickerDialog(theme, stringResource(R.string.caption_language), selected = language, onSelect = ::applyLanguage) { showLanguage = false }
    }
    if (showSettings) {
        SettingsDialog(
            theme = theme,
            digitFaces = settings.digitFaces,
            showFaceStyle = settings.die.hasPips,
            onTheme = vm::setTheme,
            onDigitFaces = vm::setDigitFaces,
            sound = settings.sound,
            onSound = vm::setSound,
            vibration = settings.vibration,
            onVibration = vm::setVibration,
            onReset = vm::resetStats,
            onDismiss = { showSettings = false },
        )
    }
}

@Composable
private fun TitleBar(theme: DiceTheme, language: AppLanguage, settings: Settings, onLanguage: () -> Unit, onDice: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.app_name),
            color = theme.text,
            fontSize = 20.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.5.sp,
            modifier = Modifier.weight(1f),
        )
        LanguageButton(theme, language, onLanguage)
        val set = settings.activeSet
        if (set == null) {
            DieButton(theme, settings.die.label, onDice, label = settings.die.label) { DieGlyph(settings.die, theme.text, it) }
        } else {
            // A set's name can be long: the button shows only the set icon, the name is under the title bar.
            DieButton(theme, set.displayLabel, onDice, label = null) { SetGlyph(theme.text, it) }
        }
        SettingsButton(theme, onSettings)
    }
}

/** Die picker button: outline of the current die and its label. */
@Composable
private fun DieButton(theme: DiceTheme, description: String, onClick: () -> Unit, label: String?, glyph: @Composable (Modifier) -> Unit) {
    val dieDescription = stringResource(R.string.cd_die, description)
    Row(
        Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .semantics { contentDescription = dieDescription }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        glyph(Modifier.size(22.dp))
        if (label != null) {
            Spacer(Modifier.width(6.dp))
            Text(label, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

/** The name of the selected set on one line across the screen; scrolls sideways if it is longer. */
@Composable
private fun SetNameLine(name: String, theme: DiceTheme) {
    val scroll = rememberScrollState()
    Text(
        name,
        color = theme.text,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .fillMaxWidth()
            .fadingEdges(scroll)
            .horizontalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 2.dp),
    )
}

@Composable
private fun RankHeader(stats: DiceStats, theme: DiceTheme, onAchievements: () -> Unit) {
    val next = Ranks.next(stats.allTotal)
    // Rank on the start side takes the remaining width; achievements sit on the end side with a capped
    // width, so long rank names wrap instead of running into the achievements block.
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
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
        AchievementsBlock(stats, theme, onAchievements)
    }
}

@Composable
private fun AchievementsBlock(stats: DiceStats, theme: DiceTheme, onClick: () -> Unit) {
    val opened = Achievements.unlockedTiers(stats.events)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val locale = LocalConfiguration.current.locales[0]
    Column(
        Modifier
            .widthIn(max = 184.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .padding(start = 12.dp, end = 12.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            stringResource(R.string.achievements).uppercase(locale),
            color = theme.textMuted,
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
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
            Spacer(Modifier.width(4.dp))
            Text(if (rtl) "‹" else "›", color = theme.textMuted, fontSize = 20.sp)
        }
    }
}
@Composable
private fun SettingsButton(theme: DiceTheme, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick, role = Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Settings,
            contentDescription = stringResource(R.string.cd_settings),
            tint = theme.text,
            modifier = Modifier.size(24.dp),
        )
    }
}

@Composable
private fun ResultLabel(stats: DiceStats, rolling: Boolean, theme: DiceTheme, modifier: Modifier) {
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
private fun SetSumLabel(sum: Int?, rolling: Boolean, theme: DiceTheme, modifier: Modifier) {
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
    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing), contentAlignment = Alignment.TopCenter) {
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

/** Language button: the short code of the current language (RU, EN, …). */
@Composable
private fun LanguageButton(theme: DiceTheme, language: AppLanguage, onClick: () -> Unit) {
    val description = stringResource(R.string.cd_language, language.nativeName)
    Box(
        Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick, role = Role.Button)
            .semantics { contentDescription = description }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(language.code, color = theme.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.5.sp)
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

