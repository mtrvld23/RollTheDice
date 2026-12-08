package com.rollthedice

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rollthedice.audio.Haptics
import com.rollthedice.data.DiceStats
import com.rollthedice.data.Settings
import com.rollthedice.data.HistoryStore
import com.rollthedice.data.StatsRepository
import com.rollthedice.engine.DiceSet
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import java.io.File
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import com.rollthedice.game.Rank
import com.rollthedice.game.Unlock
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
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

    fun setTheme(id: String) {
        viewModelScope.launch { repo.setTheme(id) }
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

    /** Deletes a saved set together with its history. */
    fun deleteSet(set: DiceSet) {
        viewModelScope.launch {
            repo.deleteSet(set)
            historyStore.delete(StatsRepository.setHistoryKey(set))
        }
    }

    fun setSound(enabled: Boolean) {
        viewModelScope.launch { repo.setSound(enabled) }
    }

    fun setVibration(enabled: Boolean) {
        haptics.enabled = enabled
        viewModelScope.launch { repo.setVibration(enabled) }
    }

    fun resetStats() {
        _history.update { h -> h?.copy(entries = emptyList()) }
        viewModelScope.launch {
            historyStore.clearAll()
            repo.reset()
        }
    }
}
