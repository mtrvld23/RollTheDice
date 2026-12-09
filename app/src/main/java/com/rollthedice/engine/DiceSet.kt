package com.rollthedice.engine

/** One die's result in a throw. */
data class DieRoll(val die: DieType, val value: Int)

/**
 * A saved set of several dice (for example 2×D6 + D20): how many dice of each type.
 * The dice are always ordered by type (D4 first). Several sets can have the same dice (with other
 * names and colors): [copy] tells them apart (0 for the first one, whose [id] is just the dice).
 */
class DiceSet private constructor(private val counts: IntArray, val copy: Int = 0) {

    /** Number of dice of [type] in the set. */
    fun count(type: DieType): Int = counts[type.ordinal]

    /** Total number of dice. */
    val size: Int = counts.sum()

    /** The dice in throw order. */
    val dice: List<DieType> = DieType.entries.flatMap { t -> List(counts[t.ordinal]) { t } }

    /** The dice alone, e.g. "d6x2-d20x1": the same for every set of these dice. */
    val diceKey: String = DieType.entries.filter { counts[it.ordinal] > 0 }.joinToString("-") { "${it.key}x${counts[it.ordinal]}" }

    /** Stable key for storage, e.g. "d6x2-d20x1", or "d6x2-d20x1#1" for a second set of these dice. */
    val id: String = if (copy == 0) diceKey else "$diceKey#$copy"

    /** True if [other] has the same dice (whatever its name or colors). */
    fun sameDice(other: DiceSet?): Boolean = other != null && other.counts.contentEquals(counts)

    /** The set of these dice with copy number [n]. */
    fun withCopy(n: Int): DiceSet = DiceSet(counts, n)

    /** Display name, e.g. "2×D6 + D20". */
    val label: String = DieType.entries.filter { counts[it.ordinal] > 0 }.joinToString(" + ") {
        val c = counts[it.ordinal]
        if (c == 1) it.label else "$c×${it.label}"
    }

    override fun equals(other: Any?) = other is DiceSet && other.counts.contentEquals(counts) && other.copy == copy
    override fun hashCode() = counts.contentHashCode() * 31 + copy
    override fun toString() = label

    companion object {
        /** At most this many dice can be thrown at once. */
        const val MAX_DICE = 10

        /** A set from per-type counts; null if it has fewer than 2 or more than [MAX_DICE] dice. */
        fun of(counts: Map<DieType, Int>): DiceSet? {
            val arr = IntArray(DieType.entries.size) { i -> (counts[DieType.entries[i]] ?: 0).coerceAtLeast(0) }
            val total = arr.sum()
            return if (total in 2..MAX_DICE) DiceSet(arr) else null
        }

        /** Parses an [id]; null if it is malformed. */
        fun parse(id: String?): DiceSet? {
            if (id.isNullOrBlank()) return null
            val hash = id.indexOf('#')
            val copy = if (hash < 0) 0 else id.substring(hash + 1).toIntOrNull()?.takeIf { it > 0 } ?: return null
            val dice = if (hash < 0) id else id.substring(0, hash)
            val map = HashMap<DieType, Int>()
            for (part in dice.split('-')) {
                val (key, count) = part.split('x').takeIf { it.size == 2 } ?: return null
                val type = DieType.entries.firstOrNull { it.key == key } ?: return null
                map[type] = count.toIntOrNull() ?: return null
            }
            return of(map)?.withCopy(copy)
        }
    }
}

/** Compact text form of a throw for the history file: "6:3,6:5,20:17" (sides:value). */
object RollCodec {
    fun encode(rolls: List<DieRoll>): String = rolls.joinToString(",") { "${it.die.sides}:${it.value}" }

    fun decode(line: String): List<DieRoll>? {
        if (line.isBlank()) return null
        val out = ArrayList<DieRoll>()
        for (part in line.split(',')) {
            val i = part.indexOf(':')
            if (i <= 0) return null
            val sides = part.substring(0, i).toIntOrNull() ?: return null
            val value = part.substring(i + 1).toIntOrNull() ?: return null
            val die = DieType.entries.firstOrNull { it.sides == sides } ?: return null
            if (value !in 1..sides) return null
            out += DieRoll(die, value)
        }
        return out
    }
}
