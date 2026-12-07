package com.rollthedice

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rollthedice.audio.Haptics
import com.rollthedice.data.DiceStats
import com.rollthedice.data.Settings
import com.rollthedice.data.StatsRepository
import com.rollthedice.engine.DieType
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

class DiceViewModel(app: Application) : AndroidViewModel(app) {

    private val repo = StatsRepository(app)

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

    fun onRollFinished(die: DieType, value: Int) {
        _rolling.value = false
        viewModelScope.launch {
            val outcome = repo.recordRoll(die, value)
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

    fun setSound(enabled: Boolean) {
        viewModelScope.launch { repo.setSound(enabled) }
    }

    fun setVibration(enabled: Boolean) {
        haptics.enabled = enabled
        viewModelScope.launch { repo.setVibration(enabled) }
    }

    fun resetStats() {
        viewModelScope.launch { repo.reset() }
    }
}
