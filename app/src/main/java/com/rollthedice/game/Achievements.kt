package com.rollthedice.game

/**
 * An achievement counts one event, with tiers at round numbers.
 * For rare events the first tier is "first time" (1). Texts live in resources, keyed by event.
 */
data class Achievement(
    val event: GameEvent,
    val tiers: List<Int>,
) {
    /** How many tiers are unlocked at the given count. */
    fun unlocked(count: Int): Int = tiers.count { count >= it }
    fun nextGoal(count: Int): Int? = tiers.firstOrNull { count < it }
}

/** A newly unlocked achievement tier. */
data class Unlock(val achievement: Achievement, val tier: Int, val goal: Int)

object Achievements {
    val all: List<Achievement> = listOf(
        Achievement(GameEvent.MAX_FACE, listOf(10, 50, 100, 500, 1000)),
        Achievement(GameEvent.MIN_FACE, listOf(10, 50, 100, 500, 1000)),
        Achievement(GameEvent.DOUBLE, listOf(10, 50, 100, 500)),
        Achievement(GameEvent.TRIPLE, listOf(1, 10, 50, 100)),
        Achievement(GameEvent.QUAD, listOf(1, 5, 10, 25)),
        Achievement(GameEvent.LADDER, listOf(1, 10, 50, 100)),
        Achievement(GameEvent.OPPOSITES, listOf(10, 50, 100, 500)),
        Achievement(GameEvent.FULL_SET, listOf(1, 10, 50)),
        Achievement(GameEvent.RESPIN, listOf(10, 50, 100, 500)),
        Achievement(GameEvent.SET_JACKPOT, listOf(1, 5, 10, 25)),
        Achievement(GameEvent.SET_UNISON, listOf(1, 10, 50, 100)),
        Achievement(GameEvent.SET_STRAIGHT, listOf(1, 10, 50)),
        Achievement(GameEvent.SET_FULL_TABLE, listOf(10, 50, 100, 500)),
        Achievement(GameEvent.SET_BIG_HAND, listOf(1, 10, 50)),
    )

    val totalTiers: Int = all.sumOf { it.tiers.size }

    fun unlockedTiers(counts: Map<GameEvent, Int>): Int =
        all.sumOf { it.unlocked(counts[it.event] ?: 0) }

    /** Tiers unlocked when counters go from [before] to [after]. */
    fun newUnlocks(before: Map<GameEvent, Int>, after: Map<GameEvent, Int>): List<Unlock> =
        all.flatMap { a ->
            val b = a.unlocked(before[a.event] ?: 0)
            val n = a.unlocked(after[a.event] ?: 0)
            (b until n).map { Unlock(a, it + 1, a.tiers[it]) }
        }
}
