package com.rollthedice

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rollthedice.audio.Haptics
import com.rollthedice.data.CustomTheme
import com.rollthedice.data.DiceStats
import com.rollthedice.data.HistoryStore
import com.rollthedice.data.Settings
import com.rollthedice.data.StatsRepository
import com.rollthedice.data.ThemeOverride
import com.rollthedice.engine.DiceSet
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import com.rollthedice.game.Rank
import com.rollthedice.game.Unlock
import java.io.File
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A short notice at the top. The UI supplies the text in the app language. */
sealed interface Notice {
    data class NewRank(val rank: Rank) : Notice
    data class NewTier(val unlock: Unlock) : Notice
}

/** Throws of the current die or set, oldest first; each throw is a list of results (one for a single die). */
data class RollHistory(val key: String, val entries: List<List<DieRoll>>)

class DiceViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = StatsRepository(app)
    private val historyStore = HistoryStore(File(app.filesDir, "history"))

    private val _history = MutableStateFlow<RollHistory?>(null)
    val history: StateFlow<RollHistory?> = _history.asStateFlow()

    val stats: StateFlow<DiceStats?> = repo.stats.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val settings: StateFlow<Settings?> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _rolling = MutableStateFlow(false)
    val rolling: StateFlow<Boolean> = _rolling.asStateFlow()

    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 16)
    val notices: SharedFlow<Notice> = _notices.asSharedFlow()

    private val haptics = Haptics(app)

    /** Celebration (confetti) event: one per roll, no matter how much was unlocked. */
    private val _celebrations = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val celebrations: SharedFlow<Unit> = _celebrations.asSharedFlow()

    init {
        viewModelScope.launch {
            settings.collect { s -> if (s != null) haptics.enabled = s.vibration }
        }
        viewModelScope.launch {
            settings.map { s -> s?.let { it.historyKey to it.activeSet } }.distinctUntilChanged().collectLatest { sel ->
                if (sel == null) return@collectLatest
                val (key, set) = sel
                var entries = historyStore.load(key)
                if (entries == null) {
                    // A die without a history file yet: start it from the few results kept for achievements.
                    val die = if (set == null) DieType.byKey(key) else null
                    entries = die?.let { d -> repo.recentRolls(d).map { listOf(DieRoll(d, it)) } } ?: emptyList()
                    if (die != null) historyStore.seed(key, entries)
                }
                _history.value = RollHistory(key, entries)
            }
        }
    }

    fun onRollStarted(respin: Boolean) {
        _rolling.value = true
        haptics.tick()
        if (respin) viewModelScope.launch {
            val unlocks = repo.recordRespin()
            if (unlocks.isNotEmpty()) celebrate()
            emitUnlocks(unlocks)
        }
    }

    /**
     * Dice were thrown in the dice picker: only a vibration, nothing is recorded (no history, stats,
     * respins or achievements). A counted throw still rolling is dropped by it.
     */
    fun onFreeThrow() {
        _rolling.value = false
        haptics.tick()
    }

    /** An element of the interface was held (long-pressed). */
    fun onHold() {
        haptics.hold()
    }

    /** Something was refused (no room for another die). */
    fun onRefuse() {
        haptics.refuse()
    }

    fun onImpact(strength: Float) {
        haptics.impact(strength)
    }

    fun onRollFinished(results: List<DieRoll>) {
        _rolling.value = false
        haptics.land()
        val st = settings.value ?: return
        val set = st.activeSet
        // Ignore a throw that finished just as the selection changed.
        if (results.map { it.die } != st.dice) return
        val key = st.historyKey
        _history.update { h -> if (h?.key == key) h.copy(entries = h.entries + listOf(results)) else h }
        viewModelScope.launch {
            historyStore.append(key, results)
            val outcome = if (set != null) repo.recordSetRoll(results) else repo.recordRoll(results[0].die, results[0].value)
            if (outcome.newRank != null || outcome.unlocks.isNotEmpty()) celebrate()
            outcome.newRank?.let { _notices.emit(Notice.NewRank(it)) }
            emitUnlocks(outcome.unlocks)
        }
    }

    private fun celebrate() {
        haptics.celebrate()
        _celebrations.tryEmit(Unit)
    }

    private suspend fun emitUnlocks(unlocks: List<Unlock>) {
        for (u in unlocks) _notices.emit(Notice.NewTier(u))
    }

    fun setTheme(id: String, group: Int) {
        viewModelScope.launch { repo.setTheme(id, group) }
    }

    /**
     * Saves a theme from the editor: a new one when [id] is null, otherwise new colors and name of
     * [id] (for a built-in theme they are kept as the user's changes to it). The theme is selected.
     */
    fun saveTheme(id: String?, group: Int, background: Int, accent: Int, die: Int, name: String?) {
        val clean = name?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            when {
                id == null -> repo.saveCustomTheme(
                    CustomTheme(CustomTheme.ID_PREFIX + System.currentTimeMillis().toString(36), group, background, accent, die, clean),
                )
                id.startsWith(CustomTheme.ID_PREFIX) -> repo.saveCustomTheme(CustomTheme(id, group, background, accent, die, clean))
                else -> repo.saveThemeOverride(ThemeOverride(id, clean, background, accent, die), group, select = true)
            }
        }
    }

    /** Renames a theme; for a built-in one its colors (if changed) are kept. A null name restores the default. */
    fun renameTheme(id: String, name: String?, current: ThemeOverride?) {
        val clean = name?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            if (id.startsWith(CustomTheme.ID_PREFIX)) repo.renameCustomTheme(id, clean)
            else repo.saveThemeOverride((current ?: ThemeOverride(id)).copy(name = clean), group = 0, select = false)
        }
    }

    /** Deletes a theme; if it was selected, [next] is selected instead. */
    fun deleteTheme(id: String, next: String) {
        viewModelScope.launch { repo.deleteTheme(id, next) }
    }

    fun setDigitFaces(enabled: Boolean) {
        viewModelScope.launch { repo.setDigitFaces(enabled) }
    }

    fun setDie(die: DieType) {
        _rolling.value = false
        viewModelScope.launch { repo.setDie(die) }
    }

    /** Saves [set] if it is new and throws it from now on. */
    fun selectSet(set: DiceSet) {
        _rolling.value = false
        viewModelScope.launch { repo.selectSet(set) }
    }

    /** Deletes saved sets together with their histories. */
    fun deleteSets(sets: Collection<DiceSet>) {
        if (sets.isEmpty()) return
        viewModelScope.launch {
            repo.deleteSets(sets)
            for (s in sets) historyStore.delete(StatsRepository.setHistoryKey(s))
        }
    }

    /** Saves the new [set] with the user's [name] (blank keeps the default one) and throws it from now on. */
    fun createSet(set: DiceSet, name: String, colors: List<Int>) {
        _rolling.value = false
        viewModelScope.launch { repo.createSet(set, name, colors) }
    }

    /** Changes the dice, name and dice colors of a saved [set]; its history goes along. */
    fun updateSet(set: DiceSet, dice: DiceSet, name: String, colors: List<Int>) {
        _rolling.value = false
        viewModelScope.launch {
            // Other dice make another set: the throws of the old dice go (the new key starts empty,
            // so nothing is seeded back into it).
            val target = repo.setAfterChange(set, dice)
            if (target != set) {
                historyStore.delete(StatsRepository.setHistoryKey(set))
                historyStore.clear(StatsRepository.setHistoryKey(target))
            }
            repo.changeSet(set, dice, name, colors)
        }
    }

    /** Gives [set] the user's [name]; a blank name restores the default one. */
    fun renameSet(set: DiceSet, name: String) {
        viewModelScope.launch { repo.renameSet(set, name) }
    }

    /** Empties the roll history of the current die or set; stats and achievements are kept. */
    fun clearHistory() {
        val key = settings.value?.historyKey ?: return
        _history.update { h -> if (h?.key == key) h.copy(entries = emptyList()) else h }
        viewModelScope.launch { historyStore.clear(key) }
    }

    fun setSound(enabled: Boolean) {
        viewModelScope.launch { repo.setSound(enabled) }
    }

    /** Turns vibration on or off; turning it on gives a clear buzz right away (as a die lands). */
    fun setVibration(enabled: Boolean) {
        haptics.enabled = enabled
        if (enabled) haptics.land()
        viewModelScope.launch { repo.setVibration(enabled) }
    }

    /** The app left the screen: stop any vibration still playing. */
    fun onAppStopped() {
        haptics.cancel()
    }

    override fun onCleared() {
        haptics.cancel()
        super.onCleared()
    }

    /** Deletes the chosen kinds of data (see [StatsRepository.clearData]) with the histories they own. */
    fun deleteData(stats: Boolean, achievements: Boolean, sets: Boolean, themes: Boolean) {
        if (!stats && !achievements && !sets && !themes) return
        val savedSets = settings.value?.sets.orEmpty()
        _history.update { h ->
            val gone = stats || (sets && h?.key?.startsWith(SET_KEY_PREFIX) == true)
            if (gone) h?.copy(entries = emptyList()) else h
        }
        viewModelScope.launch {
            if (stats) historyStore.clearAll()
            else if (sets) for (s in savedSets) historyStore.delete(StatsRepository.setHistoryKey(s))
            repo.clearData(stats, achievements, sets, themes)
        }
    }

    private companion object {
        /** History keys of sets start with this (see [StatsRepository.setHistoryKey]). */
        const val SET_KEY_PREFIX = "set_"
    }
}
