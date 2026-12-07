package com.rollthedice.game

/** The rank depends only on the total number of rolls (round thresholds). */
data class Rank(val level: Int, val key: String, val threshold: Int)

object Ranks {
    val all: List<Rank> = listOf(
        0 to "novice",
        10 to "amateur",
        25 to "player",
        50 to "connoisseur",
        100 to "master",
        250 to "veteran",
        500 to "expert",
        1000 to "grandmaster",
        2500 to "legend",
        5000 to "lord",
        10000 to "god",
    ).mapIndexed { i, (t, key) -> Rank(i, key, t) }

    fun forRolls(total: Int): Rank = all.last { total >= it.threshold }

    fun next(total: Int): Rank? = all.firstOrNull { it.threshold > total }

    /** Progress to the next rank, 0..1. */
    fun progress(total: Int): Float {
        val cur = forRolls(total)
        val nxt = next(total) ?: return 1f
        return (total - cur.threshold).toFloat() / (nxt.threshold - cur.threshold)
    }
}
