package com.rollthedice.game

/** Distinct events counted for achievements. */
enum class GameEvent(val key: String) {
    /** The die's highest number (6 on D6, 20 on D20). The key dates back to the D6-only version. */
    MAX_FACE("six"),
    /** A one. */
    MIN_FACE("one"),
    DOUBLE("double"),
    TRIPLE("triple"),
    QUAD("quad"),
    LADDER("ladder"),
    FULL_SET("full_set"),
    /** Two rolls in a row summing to N + 1 (opposite faces). */
    OPPOSITES("lucky_seven"),
    RESPIN("respin"),

    // Set throws (several dice at once).
    /** Every die of the throw shows its highest number. */
    SET_JACKPOT("set_jackpot"),
    /** Every die of the throw shows the same number. */
    SET_UNISON("set_unison"),
    /** Three or more dice show consecutive numbers, all different (e.g. 2‑3‑4‑5). */
    SET_STRAIGHT("set_straight"),
    /** A throw of the largest set ([com.rollthedice.engine.DiceSet.MAX_DICE] dice). */
    SET_FULL_TABLE("set_full_table"),
    /** The dice of one throw add up to [SetEventDetector.BIG_HAND_SUM] or more. */
    SET_BIG_HAND("set_big_hand");

    /** Counted from set throws (shown in their own section). */
    val forSets: Boolean get() = key.startsWith("set_")
}

/** Events of one throw of a set. */
object SetEventDetector {
    /** The smallest sum of one throw that counts as a big hand. */
    const val BIG_HAND_SUM = 50

    /**
     * @param values the result of each die.
     * @param sides faces of each die, in the same order.
     * @param maxDice dice in the largest possible set.
     */
    fun detect(values: List<Int>, sides: List<Int>, maxDice: Int): Set<GameEvent> {
        val events = mutableSetOf<GameEvent>()
        if (values.size < 2 || values.size != sides.size) return events
        if (values.indices.all { values[it] == sides[it] }) events += GameEvent.SET_JACKPOT
        if (values.toSet().size == 1) events += GameEvent.SET_UNISON
        if (values.size >= 3) {
            val sorted = values.sorted()
            if (sorted.zipWithNext().all { (a, b) -> b == a + 1 }) events += GameEvent.SET_STRAIGHT
        }
        if (values.size >= maxDice) events += GameEvent.SET_FULL_TABLE
        if (values.sum() >= BIG_HAND_SUM) events += GameEvent.SET_BIG_HAND
        return events
    }
}

object EventDetector {
    /** How many recent results to remember for event detection. */
    const val HISTORY_SIZE = 5

    /**
     * Events triggered by rolling [value] on a die with [sides] faces.
     * @param history previous results of this die, newest last.
     */
    fun detect(history: List<Int>, value: Int, sides: Int = 6): Set<GameEvent> {
        val events = mutableSetOf<GameEvent>()
        if (value == sides) events += GameEvent.MAX_FACE
        if (value == 1) events += GameEvent.MIN_FACE

        var streak = 1
        for (i in history.indices.reversed()) {
            if (history[i] == value) streak++ else break
        }
        when (streak) {
            2 -> events += GameEvent.DOUBLE
            3 -> events += GameEvent.TRIPLE
            4 -> events += GameEvent.QUAD
        }

        if (history.size >= 2) {
            val a = history[history.size - 2]
            val b = history[history.size - 1]
            if (b == a + 1 && value == b + 1) events += GameEvent.LADDER
        }
        if (history.isNotEmpty() && history.last() + value == sides + 1) events += GameEvent.OPPOSITES
        val setSize = fullSetSize(sides)
        if (history.size >= setSize - 1 && (history.takeLast(setSize - 1) + value).toSet().size == setSize) {
            events += GameEvent.FULL_SET
        }
        return events
    }

    /** "Full set": this many distinct results in a row (all faces for D4/D6, otherwise 6). */
    fun fullSetSize(sides: Int) = minOf(sides, 6)
}
