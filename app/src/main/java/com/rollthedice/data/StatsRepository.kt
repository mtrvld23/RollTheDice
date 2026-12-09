package com.rollthedice.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rollthedice.engine.DiceSet
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import com.rollthedice.game.Achievements
import com.rollthedice.game.EventDetector
import com.rollthedice.game.GameEvent
import com.rollthedice.game.Rank
import com.rollthedice.game.Ranks
import com.rollthedice.game.SetEventDetector
import com.rollthedice.game.Unlock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URLDecoder
import java.net.URLEncoder

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "dice_stats")

/** Stats of the selected die + shared counters (ranks and achievements span all dice). */
data class DiceStats(
    val die: DieType = DieType.D6,
    /** Rolls of this die. */
    val total: Int = 0,
    /** How many times each number came up, index = value − 1. */
    val faceCounts: List<Int> = List(die.sides) { 0 },
    val events: Map<GameEvent, Int> = emptyMap(),
    /** Recent results of this die (for streaks), newest last. */
    val history: List<Int> = emptyList(),
    /** Rolls with all dice; the rank depends on this. */
    val allTotal: Int = total,
) {
    val last: Int? get() = history.lastOrNull()
    val average: Float get() = if (total == 0) 0f else faceCounts.withIndex().sumOf { (i, c) -> (i + 1) * c }.toFloat() / total
    val rank: Rank get() = Ranks.forRolls(allTotal)
}

data class Settings(
    val themeId: String = "graphite",
    val digitFaces: Boolean = false,
    val sound: Boolean = true,
    val vibration: Boolean = true,
    val die: DieType = DieType.D6,
    /** The selected set of several dice, or null when a single [die] is thrown. */
    val activeSet: DiceSet? = null,
    /** Saved sets, in creation order. */
    val sets: List<DiceSet> = emptyList(),
    /** Names the user gave to sets, by [DiceSet.id]; a set without one shows the default name. */
    val setNames: Map<String, String> = emptyMap(),
    /**
     * Colors the user gave the dice of sets, by [DiceSet.id]: per die in throw order, an index into the
     * die palette of the current theme group (−1: the theme's die color).
     */
    val setColors: Map<String, List<Int>> = emptyMap(),
    /** Ids of the sets in the order they were last chosen, most recent first. */
    val recentSets: List<String> = emptyList(),
    /** Themes the user made, in creation order. */
    val customThemes: List<CustomTheme> = emptyList(),
    /** The user's names and colors for built-in themes, by theme id. */
    val themeOverrides: Map<String, ThemeOverride> = emptyMap(),
    /** Built-in themes the user deleted. */
    val hiddenThemes: Set<String> = emptySet(),
    /** The theme last chosen in each group (0 = dark, 1 = mid-tone, 2 = light). */
    /** The themes picked in each group, most recent first. */
    val lastThemes: Map<Int, List<String>> = emptyMap(),
) {
    /** The user's name of [set], or null for the default one. */
    fun nameOf(set: DiceSet): String? = setNames[set.id]
    /** The dice thrown now. */
    val dice: List<DieType> get() = activeSet?.dice ?: listOf(die)

    /** History key of the current selection. */
    val historyKey: String get() = activeSet?.let { StatsRepository.setHistoryKey(it) } ?: StatsRepository.dieHistoryKey(die)
}

/** What was newly unlocked after a roll. */
data class RollOutcome(val newRank: Rank?, val unlocks: List<Unlock>)

/**
 * DataStore storage. Each die has its own stats keys (prefixed with "d20_" etc.);
 * D6 keeps the original unprefixed keys, so existing D6 stats survive without migration.
 * Event counters (`event_*`) are shared by all dice: achievements progress from any die.
 */
class StatsRepository(private val context: Context) {

    val stats: Flow<DiceStats> = context.dataStore.data.map { it.toStats(DieType.byKey(it[DIE])) }

    val settings: Flow<Settings> = context.dataStore.data.map {
        Settings(
            themeId = it[THEME] ?: Settings().themeId,
            digitFaces = (it[DIGITS] ?: 0) == 1,
            sound = (it[SOUND] ?: 1) == 1,
            vibration = (it[VIBRATION] ?: 1) == 1,
            die = DieType.byKey(it[DIE]),
            activeSet = DiceSet.parse(it[ACTIVE_SET]),
            sets = it.sets(),
            setNames = it.setNames(),
            setColors = decodeColors(it[SET_COLORS]),
            recentSets = it.recentSets(),
            customThemes = CustomTheme.decodeList(it[CUSTOM_THEMES]),
            themeOverrides = ThemeOverride.decodeMap(it[THEME_OVERRIDES]),
            hiddenThemes = (it[HIDDEN_THEMES] ?: "").split(';').filter { s -> s.isNotBlank() }.toSet(),
            lastThemes = decodeLastThemes(it[LAST_THEMES]),
        )
    }

    private fun Preferences.setNames(): Map<String, String> = decodeNames(this[SET_NAMES])

    /** Names [set] (a blank name restores the default one). */
    /**
     * Changes a saved set: its dice become [dice] (it keeps its place in the list, and is still the one
     * in use if it was), with [name] and [colors]. Returns the set as saved now (its id changes with
     * its dice).
     */
    suspend fun changeSet(old: DiceSet, dice: DiceSet, name: String, colors: List<Int>): DiceSet {
        var made = old
        context.dataStore.edit { p ->
            val list = p.sets()
            val set = changedSet(list, old, dice)
            made = set
            p[SETS] = (if (old in list) list.map { if (it == old) set else it } else list + set).joinToString(";") { it.id }
            if (DiceSet.parse(p[ACTIVE_SET]) == old) p[ACTIVE_SET] = set.id
            p[SET_RECENT] = p.recentSets().map { if (it == old.id) set.id else it }.joinToString(";")
            val names = p.setNames().toMutableMap()
            names.remove(old.id)
            val clean = normalizeName(name.trim())
            if (!isDefaultName(clean)) names[set.id] = clean
            p[SET_NAMES] = encodeNames(names)
            p[SET_COLORS] = encodeColors(decodeColors(p[SET_COLORS]) - old.id)
            p.putColors(set, colors)
        }
        return made
    }

    /** What [old] will be once its dice become [dice] (see [changeSet]), without changing anything. */
    suspend fun setAfterChange(old: DiceSet, dice: DiceSet): DiceSet = changedSet(context.dataStore.data.first().sets(), old, dice)

    private fun changedSet(list: List<DiceSet>, old: DiceSet, dice: DiceSet): DiceSet {
        if (dice.sameDice(old)) return old
        val others = list.filter { it != old }
        return generateSequence(0) { it + 1 }.map { dice.withCopy(it) }.first { it !in others }
    }

    suspend fun renameSet(set: DiceSet, name: String) {
        context.dataStore.edit { p ->
            val names = p.setNames().toMutableMap()
            val clean = normalizeName(name.trim())
            if (isDefaultName(clean)) names.remove(set.id) else names[set.id] = clean
            p[SET_NAMES] = encodeNames(names)
        }
    }

    /** Gives the dice of [set] the palette [colors] (−1: the theme's color); all −1 clears them. */
    suspend fun setSetColors(set: DiceSet, colors: List<Int>) {
        context.dataStore.edit { p -> p.putColors(set, colors) }
    }

    private fun MutablePreferences.putColors(set: DiceSet, colors: List<Int>) {
        val map = decodeColors(this[SET_COLORS]).toMutableMap()
        if (colors.size != set.size || colors.all { it < 0 }) map.remove(set.id) else map[set.id] = colors
        this[SET_COLORS] = encodeColors(map)
    }

    /** Saves the new [set] with its [name] and dice [colors] and selects it, all at once. */
    suspend fun createSet(dice: DiceSet, name: String, colors: List<Int>) {
        context.dataStore.edit { p ->
            val list = p.sets()
            // Always a new set, even if one with these dice exists: it gets the first free copy number.
            val set = generateSequence(0) { it + 1 }.map { dice.withCopy(it) }.first { it !in list }
            p[SETS] = (list + set).joinToString(";") { it.id }
            p[ACTIVE_SET] = set.id
            p.markUsed(set)
            val names = p.setNames().toMutableMap()
            val clean = normalizeName(name.trim())
            if (isDefaultName(clean)) names.remove(set.id) else names[set.id] = clean
            p[SET_NAMES] = encodeNames(names)
            p.putColors(set, colors)
        }
    }

    private fun Preferences.recentSets(): List<String> = (this[SET_RECENT] ?: "").split(';').filter { it.isNotBlank() }

    /** [set] was chosen: it goes to the front of the recent sets. */
    private fun MutablePreferences.markUsed(set: DiceSet) {
        this[SET_RECENT] = (listOf(set.id) + recentSets().filter { it != set.id }).joinToString(";")
    }

    private fun Preferences.sets(): List<DiceSet> =
        (this[SETS] ?: "").split(';').mapNotNull { DiceSet.parse(it) }.distinct()

    /**
     * Records a throw of a set. Each die counts as one roll towards the rank, and the highest
     * and lowest numbers count for the achievements; streak achievements need a single die.
     */
    suspend fun recordSetRoll(rolls: List<DieRoll>): RollOutcome {
        var outcome = RollOutcome(null, emptyList())
        context.dataStore.edit { p ->
            val before = p.toStats(DieType.byKey(p[DIE]))
            val events = before.events.toMutableMap()
            for (r in rolls) {
                if (r.value == r.die.sides) events[GameEvent.MAX_FACE] = (events[GameEvent.MAX_FACE] ?: 0) + 1
                if (r.value == 1) events[GameEvent.MIN_FACE] = (events[GameEvent.MIN_FACE] ?: 0) + 1
            }
            for (e in SetEventDetector.detect(rolls.map { it.value }, rolls.map { it.die.sides }, DiceSet.MAX_DICE)) {
                events[e] = (events[e] ?: 0) + 1
            }
            for ((e, v) in events) if (v != before.events[e]) p[eventKey(e)] = v
            p[SET_ROLLS] = (p[SET_ROLLS] ?: 0) + rolls.size
            val oldRank = Ranks.forRolls(before.allTotal)
            val newRank = Ranks.forRolls(before.allTotal + rolls.size)
            outcome = RollOutcome(newRank.takeIf { it != oldRank }, Achievements.newUnlocks(before.events, events))
        }
        return outcome
    }

    /** Saves [set] (if it is new) and selects it. */
    suspend fun selectSet(set: DiceSet) {
        context.dataStore.edit { p ->
            val list = p.sets()
            if (set !in list) p[SETS] = (list + set).joinToString(";") { it.id }
            p[ACTIVE_SET] = set.id
            p.markUsed(set)
        }
    }

    /** Deletes saved sets with their names; if the selected one is among them, the single die is selected again. */
    suspend fun deleteSets(sets: Collection<DiceSet>) {
        context.dataStore.edit { p ->
            p[SETS] = p.sets().filter { it !in sets }.joinToString(";") { it.id }
            p[SET_NAMES] = encodeNames(p.setNames() - sets.map { it.id }.toSet())
            p[SET_COLORS] = encodeColors(decodeColors(p[SET_COLORS]) - sets.map { it.id }.toSet())
            p[SET_RECENT] = p.recentSets().filter { id -> sets.none { it.id == id } }.joinToString(";")
            if (DiceSet.parse(p[ACTIVE_SET]) in sets) p.remove(ACTIVE_SET)
        }
    }

    /** The last results of [die] kept for achievements (used to start its history file). */
    suspend fun recentRolls(die: DieType): List<Int> = context.dataStore.data.first().history(die)

    suspend fun recordRoll(die: DieType, value: Int): RollOutcome {
        var outcome = RollOutcome(null, emptyList())
        context.dataStore.edit { p ->
            val before = p.toStats(die)
            val happened = EventDetector.detect(before.history, value, die.sides)
            val events = before.events.toMutableMap()
            for (e in happened) events[e] = (events[e] ?: 0) + 1

            p[totalKey(die)] = before.total + 1
            p[faceKey(die, value)] = before.faceCounts[value - 1] + 1
            for (e in happened) p[eventKey(e)] = events.getValue(e)
            p[histKey(die)] = (before.history + value).takeLast(EventDetector.HISTORY_SIZE).joinToString(",")

            val oldRank = Ranks.forRolls(before.allTotal)
            val newRank = Ranks.forRolls(before.allTotal + 1)
            outcome = RollOutcome(
                newRank = newRank.takeIf { it != oldRank },
                unlocks = Achievements.newUnlocks(before.events, events),
            )
        }
        return outcome
    }

    suspend fun recordRespin(): List<Unlock> {
        var unlocks = emptyList<Unlock>()
        context.dataStore.edit { p ->
            val before = p[eventKey(GameEvent.RESPIN)] ?: 0
            p[eventKey(GameEvent.RESPIN)] = before + 1
            unlocks = Achievements.newUnlocks(
                mapOf(GameEvent.RESPIN to before),
                mapOf(GameEvent.RESPIN to before + 1),
            )
        }
        return unlocks
    }

    /** Selects a theme and remembers it as the last one of its [group]. */
    suspend fun setTheme(id: String, group: Int) {
        context.dataStore.edit { p ->
            p[THEME] = id
            p[LAST_THEMES] = encodeLastThemes(pushLastTheme(decodeLastThemes(p[LAST_THEMES]), group, id))
        }
    }

    /** Saves a theme the user made (a new one, or new colors and name of an existing one) and selects it. */
    suspend fun saveCustomTheme(theme: CustomTheme) {
        context.dataStore.edit { p ->
            val list = CustomTheme.decodeList(p[CUSTOM_THEMES])
            val updated = if (list.any { it.id == theme.id }) list.map { if (it.id == theme.id) theme else it } else list + theme
            p[CUSTOM_THEMES] = CustomTheme.encodeList(updated)
            p[THEME] = theme.id
            p[LAST_THEMES] = encodeLastThemes(pushLastTheme(decodeLastThemes(p[LAST_THEMES]), theme.group, theme.id))
        }
    }

    /** Saves the user's name and/or colors for a built-in theme; [select] also makes it current. */
    suspend fun saveThemeOverride(override: ThemeOverride, group: Int, select: Boolean) {
        context.dataStore.edit { p ->
            val map = ThemeOverride.decodeMap(p[THEME_OVERRIDES]).toMutableMap()
            if (override.name == null && !override.hasColors) map.remove(override.id) else map[override.id] = override
            p[THEME_OVERRIDES] = ThemeOverride.encodeMap(map)
            if (select) {
                p[THEME] = override.id
                p[LAST_THEMES] = encodeLastThemes(pushLastTheme(decodeLastThemes(p[LAST_THEMES]), group, override.id))
            }
        }
    }

    /** Renames a theme the user made (a blank name restores the default one). */
    suspend fun renameCustomTheme(id: String, name: String?) {
        context.dataStore.edit { p ->
            p[CUSTOM_THEMES] = CustomTheme.encodeList(
                CustomTheme.decodeList(p[CUSTOM_THEMES]).map { if (it.id == id) it.copy(name = name?.trim()?.takeIf { n -> n.isNotEmpty() }) else it },
            )
        }
    }

    /**
     * Deletes a theme: one the user made is removed, a built-in one is hidden (with its changes).
     * If it was selected, [next] is selected instead (the theme picked before it in its group).
     */
    suspend fun deleteTheme(id: String, next: String) {
        context.dataStore.edit { p ->
            if (id.startsWith(CustomTheme.ID_PREFIX)) {
                p[CUSTOM_THEMES] = CustomTheme.encodeList(CustomTheme.decodeList(p[CUSTOM_THEMES]).filter { it.id != id })
            } else {
                p[HIDDEN_THEMES] = ((p[HIDDEN_THEMES] ?: "").split(';').filter { it.isNotBlank() }.toSet() + id).joinToString(";")
                p[THEME_OVERRIDES] = ThemeOverride.encodeMap(ThemeOverride.decodeMap(p[THEME_OVERRIDES]) - id)
            }
            if (p[THEME] == id) p[THEME] = next
            p[LAST_THEMES] = encodeLastThemes(decodeLastThemes(p[LAST_THEMES]).mapValues { (_, ids) -> ids - id })
        }
    }
    suspend fun setDigitFaces(enabled: Boolean) {
        context.dataStore.edit { it[DIGITS] = if (enabled) 1 else 0 }
    }

    suspend fun setSound(enabled: Boolean) {
        context.dataStore.edit { it[SOUND] = if (enabled) 1 else 0 }
    }

    suspend fun setVibration(enabled: Boolean) {
        context.dataStore.edit { it[VIBRATION] = if (enabled) 1 else 0 }
    }

    suspend fun setDie(die: DieType) {
        context.dataStore.edit { it[DIE] = die.key; it.remove(ACTIVE_SET) }
    }

    /**
     * Deletes the chosen kinds of data; settings are always kept.
     * @param stats roll counts and results of every die and set (the rank follows from them)
     * @param achievements every achievement's progress
     * @param sets the saved sets with their names; the single die is selected again
     * @param themes the user's themes and changes to the built-in ones; the default theme is selected again
     */
    suspend fun clearData(stats: Boolean, achievements: Boolean, sets: Boolean, themes: Boolean = false) {
        if (!stats && !achievements && !sets && !themes) return
        context.dataStore.edit { p ->
            if (stats) {
                p.remove(LEGACY_HISTORY)
                for (d in DieType.entries) {
                    p.remove(totalKey(d))
                    p.remove(histKey(d))
                    for (v in 1..d.sides) p.remove(faceKey(d, v))
                }
                p.remove(SET_ROLLS)
            }
            if (achievements) for (e in GameEvent.entries) p.remove(eventKey(e))
            if (sets) {
                p.remove(SETS)
                p.remove(SET_NAMES)
                p.remove(SET_COLORS)
                p.remove(SET_RECENT)
                p.remove(ACTIVE_SET)
            }
            if (themes) {
                p.remove(THEME)
                p.remove(CUSTOM_THEMES)
                p.remove(THEME_OVERRIDES)
                p.remove(HIDDEN_THEMES)
                p.remove(LAST_THEMES)
            }
        }
    }

    private fun Preferences.history(die: DieType): List<Int> {
        val s = this[histKey(die)]
        val list = when {
            s != null -> s.split(',').mapNotNull { it.toIntOrNull() }
            // Legacy D6 format: a string of digits like "3615".
            die == DieType.D6 -> (this[LEGACY_HISTORY] ?: "").mapNotNull { it.digitToIntOrNull() }
            else -> emptyList()
        }
        return list.filter { it in 1..die.sides }
    }

    private fun Preferences.toStats(die: DieType) = DiceStats(
        die = die,
        total = this[totalKey(die)] ?: 0,
        faceCounts = (1..die.sides).map { this[faceKey(die, it)] ?: 0 },
        events = GameEvent.entries.associateWith { this[eventKey(it)] ?: 0 },
        history = history(die),
        allTotal = DieType.entries.sumOf { this[totalKey(it)] ?: 0 } + (this[SET_ROLLS] ?: 0),
    )

    companion object {
        fun dieHistoryKey(die: DieType) = die.key
        fun setHistoryKey(set: DiceSet) = "set_${set.id}"

        private val SETS = stringPreferencesKey("sets")
        private val SET_NAMES = stringPreferencesKey("set_names")
        private val SET_COLORS = stringPreferencesKey("set_colors")
        private val SET_RECENT = stringPreferencesKey("set_recent")

        /** "id=i,i,…" entries separated by ';' (palette indices, −1 for the theme's color). */
        internal fun encodeColors(map: Map<String, List<Int>>): String =
            map.entries.joinToString(";") { (id, c) -> "$id=${c.joinToString(",")}" }

        internal fun decodeColors(s: String?): Map<String, List<Int>> =
            (s ?: "").split(';').mapNotNull { e ->
                val i = e.indexOf('=')
                if (i <= 0) return@mapNotNull null
                val list = e.substring(i + 1).split(',').map { it.toIntOrNull() ?: return@mapNotNull null }
                val set = DiceSet.parse(e.substring(0, i)) ?: return@mapNotNull null
                if (list.size != set.size) null else e.substring(0, i) to list
            }.toMap()

        /** "id=name" lines with URL-encoded names, so any text survives. */
        internal fun encodeNames(names: Map<String, String>): String =
            names.entries.joinToString("\n") { (id, name) -> "$id=${URLEncoder.encode(name, "UTF-8")}" }

        /**
         * Reads the stored names. A name equal to the default one in any app language counts as
         * no name, so the set shows the default name of the current language.
         */
        internal fun decodeNames(s: String?): Map<String, String> =
            (s ?: "").lineSequence().mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i) to runCatching { URLDecoder.decode(line.substring(i + 1), "UTF-8") }.getOrNull()
            }.filter { it.second != null && !isDefaultName(it.second!!) }.associate { it.first to normalizeName(it.second!!) }

        /**
         * Stored instead of a default name with a number ("New set 2"), so it is shown in the current
         * language: see [numberedDefault] and [defaultNumber].
         */
        private const val NUMBERED_DEFAULT = "\u0001#"

        /** The stored form of the default name with the number [n]. */
        fun numberedDefault(n: Int): String = "$NUMBERED_DEFAULT$n"

        /** The number of a stored numbered default name, or null for any other name. */
        fun defaultNumber(name: String): Int? =
            if (name.startsWith(NUMBERED_DEFAULT)) name.substring(NUMBERED_DEFAULT.length).toIntOrNull() else null

        /** A default name of any app language followed by a number becomes the numbered default name. */
        internal fun normalizeName(name: String): String {
            val m = NUMBERED_NAME.matchEntire(name.trim()) ?: return name
            val n = m.groupValues[2].toIntOrNull() ?: return name
            return if (m.groupValues[1] in DEFAULT_SET_NAMES && n > 0) numberedDefault(n) else name
        }

        private val NUMBERED_NAME = Regex("^(.+?)\\s+(\\d{1,6})$")

        /** A blank name, or the default set name of any app language (set_default_name in every strings.xml). */
        internal fun isDefaultName(name: String): Boolean = name.isBlank() || name.trim() in DEFAULT_SET_NAMES

        private val DEFAULT_SET_NAMES = setOf(
            "New set", "Новая сборка", "Neues Set", "Nouvel ensemble", "Nuevo conjunto", "Nuovo set",
            "مجموعة جديدة", "नया सेट", "新组合", "새 세트", "新しいセット",
        )
        private val ACTIVE_SET = stringPreferencesKey("active_set")
        /** Dice rolled as part of sets (they count towards the rank). */
        private val SET_ROLLS = intPreferencesKey("set_rolls")
        private val LEGACY_HISTORY = stringPreferencesKey("history")
        private val THEME = stringPreferencesKey("theme")
        private val CUSTOM_THEMES = stringPreferencesKey("custom_themes")
        private val THEME_OVERRIDES = stringPreferencesKey("theme_overrides")
        private val HIDDEN_THEMES = stringPreferencesKey("hidden_themes")
        private val LAST_THEMES = stringPreferencesKey("last_themes")

        /** "group=id,id,…" entries separated by ';', most recent id first. */
        internal fun decodeLastThemes(s: String?): Map<Int, List<String>> =
            (s ?: "").split(';').mapNotNull { e ->
                val i = e.indexOf('=')
                if (i <= 0) null else e.substring(0, i).toIntOrNull()?.let { g -> g to e.substring(i + 1).split(',').filter { it.isNotBlank() } }
            }.filter { it.second.isNotEmpty() }.toMap()

        internal fun encodeLastThemes(map: Map<Int, List<String>>): String =
            map.entries.filter { it.value.isNotEmpty() }.joinToString(";") { "${it.key}=${it.value.joinToString(",")}" }

        private const val MAX_LAST_THEMES = 16

        internal fun pushLastTheme(map: Map<Int, List<String>>, group: Int, id: String): Map<Int, List<String>> =
            map + (group to (listOf(id) + (map[group] ?: emptyList()).filter { it != id }).take(MAX_LAST_THEMES))
        private val DIGITS = intPreferencesKey("digit_faces")
        private val SOUND = intPreferencesKey("sound")
        private val VIBRATION = intPreferencesKey("vibration")
        private val DIE = stringPreferencesKey("die")

        private fun prefix(d: DieType) = if (d == DieType.D6) "" else "${d.key}_"
        private fun totalKey(d: DieType) = intPreferencesKey("${prefix(d)}total")
        private fun faceKey(d: DieType, v: Int) = intPreferencesKey("${prefix(d)}face_$v")
        private fun histKey(d: DieType) = stringPreferencesKey("${prefix(d)}hist")
        private fun eventKey(e: GameEvent) = intPreferencesKey("event_${e.key}")
    }
}
