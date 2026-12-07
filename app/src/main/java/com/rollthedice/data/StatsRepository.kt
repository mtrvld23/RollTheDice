package com.rollthedice.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rollthedice.engine.DieType
import com.rollthedice.game.Achievements
import com.rollthedice.game.EventDetector
import com.rollthedice.game.GameEvent
import com.rollthedice.game.Rank
import com.rollthedice.game.Ranks
import com.rollthedice.game.Unlock
import kotlinx.coroutines.flow.Flow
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
)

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
        )
    }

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
        context.dataStore.edit { it[DIE] = die.key }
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
        allTotal = DieType.entries.sumOf { this[totalKey(it)] ?: 0 },
    )

    private companion object {
        val LEGACY_HISTORY = stringPreferencesKey("history")
        val THEME = stringPreferencesKey("theme")
        val DIGITS = intPreferencesKey("digit_faces")
        val SOUND = intPreferencesKey("sound")
        val VIBRATION = intPreferencesKey("vibration")
        val DIE = stringPreferencesKey("die")

        fun prefix(d: DieType) = if (d == DieType.D6) "" else "${d.key}_"
        fun totalKey(d: DieType) = intPreferencesKey("${prefix(d)}total")
        fun faceKey(d: DieType, v: Int) = intPreferencesKey("${prefix(d)}face_$v")
        fun histKey(d: DieType) = stringPreferencesKey("${prefix(d)}hist")
        fun eventKey(e: GameEvent) = intPreferencesKey("event_${e.key}")
    }
}
