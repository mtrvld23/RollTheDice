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
