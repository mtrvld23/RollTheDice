package com.rollthedice.data

import android.content.Context
import androidx.datastore.core.DataStore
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
import com.rollthedice.game.Unlock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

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
) {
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
        )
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
        }
    }

    /** Deletes a saved set; if it was selected, the single die is selected again. */
    suspend fun deleteSet(set: DiceSet) {
        context.dataStore.edit { p ->
            p[SETS] = p.sets().filter { it != set }.joinToString(";") { it.id }
            if (DiceSet.parse(p[ACTIVE_SET]) == set) p.remove(ACTIVE_SET)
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

    suspend fun setTheme(id: String) {
        context.dataStore.edit { it[THEME] = id }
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

    /** Resets stats of all dice, ranks and achievements; settings are kept. */
    suspend fun reset() {
        context.dataStore.edit { p ->
            p.remove(LEGACY_HISTORY)
            for (d in DieType.entries) {
                p.remove(totalKey(d))
                p.remove(histKey(d))
                for (v in 1..d.sides) p.remove(faceKey(d, v))
            }
            for (e in GameEvent.entries) p.remove(eventKey(e))
            p.remove(SET_ROLLS)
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
        private val ACTIVE_SET = stringPreferencesKey("active_set")
        /** Dice rolled as part of sets (they count towards the rank). */
        private val SET_ROLLS = intPreferencesKey("set_rolls")
        private val LEGACY_HISTORY = stringPreferencesKey("history")
        private val THEME = stringPreferencesKey("theme")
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
