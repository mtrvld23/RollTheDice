package com.rollthedice.engine

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Several dice thrown together: one physics body per die plus die–die collisions
 * (on the dice's real rounded shapes). A throw ends when every die has settled; since all dice start together
 * and each body finishes within [DiceSimulation.MAX_ROLL_TIME], so does the whole throw.
 */
class DiceScene(private val random: Random = Random.Default) {

    interface Listener {
        /** A hit on the floor, a wall or another die; strength is the impact speed. */
        fun onImpact(strength: Float) {}
        /** All dice have settled; results are in [bodies] order. */
        fun onFinished(results: List<DieRoll>) {}
    }

    var listener: Listener? = null

    /** The dice, in throw order. */
    var bodies: List<DiceSimulation> = emptyList(); private set

    private var results = IntArray(0)
    private var pending = 0
    private var time = 0f
    private var lastImpact = -1f
    private var accumulator = 0f

    var walls: List<DiceSimulation.Plane> = emptyList()
        set(value) { field = value; bodies.forEach { it.walls = value } }

    var boundsX = 1.6f
        set(value) { field = value; bodies.forEach { it.boundsX = value } }
    var boundsZ = 1.6f
        set(value) { field = value; bodies.forEach { it.boundsZ = value } }

    val isBusy: Boolean get() = bodies.any { it.isBusy }

    /** Replaces the dice. Each one rests showing [faces] (or its highest number). */
    fun setDice(types: List<DieType>, faces: List<Int>? = null) {
        val list = types.mapIndexed { i, t ->
            DiceSimulation(random, DieShapes.get(t)).also { sim ->
                sim.walls = walls; sim.boundsX = boundsX; sim.boundsZ = boundsZ
                val index = i
                sim.listener = object : DiceSimulation.Listener {
                    override fun onImpact(strength: Float) = impact(strength)
                    override fun onResult(value: Int) = result(index, value)
                }
            }
        }
        list.forEach { it.neighbors = list }
        bodies = list
        results = IntArray(list.size)
        pending = 0
        layout(faces)
    }

    /**
     * Lays the dice out at rest in a centred grid that fits the floor area.
     * A single die lies in the centre.
     */
    fun layout(faces: List<Int>? = null) {
        val n = bodies.size
        if (n == 0) return
        var spacing = bodies.maxOf { it.collisionRadius } * 2f * 1.12f
        val margin = bodies.maxOf { it.shape.inRadius }
        // As many columns as fit across; if the rows then don't fit, add columns and close up.
        var cols = max(1, min(n, ((2f * boundsX - 2f * margin) / spacing).toInt() + 1))
        while (cols < n && (ceil(n / cols.toFloat()) - 1f) * spacing > 2f * (boundsZ - margin)) cols++
        val rows = ceil(n / cols.toFloat()).toInt()
        val fitX = if (cols > 1) 2f * (boundsX - margin) / (cols - 1) else spacing
        val fitZ = if (rows > 1) 2f * (boundsZ - margin) / (rows - 1) else spacing
        spacing = min(spacing, min(fitX, fitZ))
        for ((i, b) in bodies.withIndex()) {
            val r = i / cols
            val inRow = if (r == rows - 1) n - r * cols else cols
            val c = i % cols
            val x = (c - (inRow - 1) / 2f) * spacing
            val z = (r - (rows - 1) / 2f) * spacing
            val sides = b.shape.sides
            val face = faces?.getOrNull(i)?.takeIf { it in 1..sides } ?: sides
            b.placeResting(face, x, z)
        }
        pending = 0
    }

    /**
     * Throws every die. @return true if some die was still moving (a respin).
     */
    fun throwAll(): Boolean {
        val respin = isBusy
        pending = bodies.size
        results.fill(0)
        for (b in bodies) b.throwDice()
        return respin
    }

    /**
     * Advances the throw by [dt] seconds. All dice move in the same fixed small steps and the
     * contacts between them are resolved after every step, so fast dice can't pass into each other.
     */
    fun update(dt: Float) {
        if (!isBusy) { accumulator = 0f; return }
        accumulator += dt.coerceIn(0f, 1f / 20f)
        val list = bodies
        val h = DiceSimulation.SUBSTEP
        while (accumulator >= h && isBusy) {
            accumulator -= h
            time += h
            for (b in list) b.step(h)
            // Two passes, so a die squeezed between two others is pushed out of both.
            repeat(CONTACT_PASSES) { pass ->
                for (i in list.indices) for (j in i + 1 until list.size) {
                    val hit = list[i].collide(list[j])
                    if (pass == 0 && hit > DiceSimulation.MIN_IMPACT) impact(hit)
                }
            }
            // Dice that have stopped rolling are eased apart if they still touch too deeply.
            for (i in list.indices) for (j in i + 1 until list.size) list[i].separate(list[j])
        }
    }

    /** Impacts are reported at most every [IMPACT_GAP] s, so many dice don't make a din. */
    private fun impact(strength: Float) {
        if (lastImpact >= 0f && time - lastImpact < IMPACT_GAP) return
        lastImpact = time
        listener?.onImpact(strength)
    }

    private fun result(index: Int, value: Int) {
        if (pending <= 0) return
        results[index] = value
        pending--
        if (pending == 0) {
            listener?.onFinished(bodies.mapIndexed { i, b -> DieRoll(b.shape.type, results[i]) })
        }
    }

    companion object {
        private const val IMPACT_GAP = 0.045f
        private const val CONTACT_PASSES = 2

        /** Screen scale of the dice for a throw of [count] dice (1 for a single die). */
        fun zoomFor(count: Int): Float = 1f / kotlin.math.sqrt(1f + 0.35f * (max(1, count) - 1))
    }
}
