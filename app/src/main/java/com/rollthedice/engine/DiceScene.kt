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
        /**
         * A hit; strength is the impact speed. [withDie] tells a die striking another die
         * from a die landing on the floor or bumping a wall.
         */
        fun onImpact(strength: Float, withDie: Boolean) {}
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

    val isBusy: Boolean get() = bodies.any { it.isBusy } || swept.isNotEmpty()

    /** Dice taken off the table by being swept away to the left (see [sweep]). */
    val swept = ArrayList<DiceSimulation>()
    private var sweepEnd = 0f

    /**
     * Sweeps [list] (dice no longer on the table) off to the left with an invisible palm that starts
     * at the rightmost of them; they are gone once the palm passes [endX] (beyond the left of the view).
     */
    fun sweep(list: List<DiceSimulation>, endX: Float) {
        if (list.isEmpty()) return
        val start = list.maxOf { it.position.x + it.shape.boundRadius } + 0.02f
        val group = swept + list
        for (b in list) {
            b.listener = object : DiceSimulation.Listener {
                override fun onImpact(strength: Float) = impact(strength, withDie = false)
            }
            b.sweepFrom(start)
        }
        group.forEach { it.neighbors = group }
        swept += list
        sweepEnd = endX
    }

    /** Replaces the dice. Each one rests showing [faces] (or its highest number). */
    fun setDice(types: List<DieType>, faces: List<Int>? = null) {
        use(types.map { newBody(it) })
        layout(faces)
    }

    private fun newBody(type: DieType) = DiceSimulation(random, DieShapes.get(type)).also { sim ->
        sim.walls = walls; sim.boundsX = boundsX; sim.boundsZ = boundsZ
    }

    /** Makes [list] the dice of the table, in throw order. */
    private fun use(list: List<DiceSimulation>) {
        list.forEachIndexed { i, sim ->
            sim.listener = object : DiceSimulation.Listener {
                override fun onImpact(strength: Float) = impact(strength, withDie = false)
                override fun onResult(value: Int) = result(i, value)
            }
        }
        list.forEach { it.neighbors = list }
        bodies = list
        results = IntArray(list.size)
        pending = 0
    }

    /** True from a throw until all its dice have settled (a fall of dice put on the table is not a throw). */
    val isThrowing: Boolean get() = pending > 0

    /**
     * Changes the dice on the table to [types] (in throw order) without starting over: the dice that
     * stay glide to their places in the new arrangement, new ones fall in from [dropHeight] above their
     * places, and the dice that are no longer wanted are returned (to fade out where they lie).
     * Call only between throws ([isThrowing] false).
     */
    fun morph(types: List<DieType>, dropHeight: (x: Float, z: Float) -> Float): List<DiceSimulation> {
        val pool = HashMap<DieType, ArrayDeque<DiceSimulation>>()
        for (b in bodies) pool.getOrPut(b.shape.type) { ArrayDeque() }.addLast(b)
        val added = ArrayList<DiceSimulation>()
        val list = types.map { t -> pool[t]?.removeFirstOrNull() ?: newBody(t).also { added += it } }
        use(list)
        val slots = slots()
        var stagger = 0f
        for ((i, b) in list.withIndex()) {
            val (x, z) = slots[i]
            b.setHome(x, z)
            if (b in added) {
                b.dropIn(x, dropHeight(x, z) + stagger, z)
                stagger += DROP_STAGGER
            } else if (!b.isBusy || b.phase == DiceSimulation.Phase.SETTLING) {
                b.glideTo(x, z, b.wantFace, MOVE_TIME)
                b.wantFace = 0
            }
        }
        return pool.values.flatten()
    }

    /**
     * The dice should show [faces] (the last results): those lying with another face up turn over
     * to it, and those still falling in do so once they land. Dice of a throw are left alone.
     */
    fun setFaces(faces: List<Int>) {
        if (isThrowing) return
        for ((i, b) in bodies.withIndex()) {
            val f = faces.getOrNull(i)?.takeIf { it in 1..b.shape.sides } ?: continue
            when {
                !b.isBusy -> if (b.shownFace != f) b.glideTo(b.position.x, b.position.z, f, TURN_TIME)
                // Gliding to its place: it turns over on the way.
                b.phase == DiceSimulation.Phase.SETTLING && b.hasHome -> b.glideTo(b.homeX, b.homeZ, f, MOVE_TIME)
                // Still falling in: it turns once it lands.
                else -> b.wantFace = f
            }
        }
    }

    /** Dice that fell in and have landed glide to their places (and turn to their faces). */
    private fun tidy() {
        for (b in bodies) {
            if (b.isBusy || !b.hasHome) continue
            b.clearHome()
            val dx = b.position.x - b.homeX
            val dz = b.position.z - b.homeZ
            if (dx * dx + dz * dz > 0.0004f || (b.wantFace != 0 && b.wantFace != b.shownFace)) {
                b.glideTo(b.homeX, b.homeZ, b.wantFace, MOVE_TIME)
            }
            b.wantFace = 0
        }
    }

    /** The resting places of the dice: a centred grid that fits the floor area (see [layout]). */
    private fun slots(): List<Pair<Float, Float>> {
        val n = bodies.size
        if (n == 0) return emptyList()
        var spacing = bodies.maxOf { it.collisionRadius } * 2f * 1.12f
        val margin = bodies.maxOf { it.shape.inRadius }
        // At most MAX_COLS in a row, so a set reads at a glance.
        var cols = max(1, min(min(n, MAX_COLS), ((2f * boundsX - 2f * margin) / spacing).toInt() + 1))
        while (cols < min(n, MAX_COLS) && (ceil(n / cols.toFloat()) - 1f) * spacing > 2f * (boundsZ - margin)) cols++
        val rows = ceil(n / cols.toFloat()).toInt()
        val fitX = if (cols > 1) 2f * (boundsX - margin) / (cols - 1) else spacing
        val fitZ = if (rows > 1) 2f * (boundsZ - margin) / (rows - 1) else spacing
        spacing = min(spacing, min(fitX, fitZ))
        return List(n) { i ->
            val r = i / cols
            val inRow = if (r == rows - 1) n - r * cols else cols
            val c = i % cols
            ((c - (inRow - 1) / 2f) * spacing) to ((r - (rows - 1) / 2f) * spacing)
        }
    }

    /**
     * Lays the dice out at rest in a centred grid that fits the floor area.
     * A single die lies in the centre.
     */
    fun layout(faces: List<Int>? = null) {
        // As many columns as fit across; if the rows then don't fit, add columns and close up.
        for ((i, slot) in slots().withIndex()) {
            val b = bodies[i]
            val (x, z) = slot
            val sides = b.shape.sides
            val face = faces?.getOrNull(i)?.takeIf { it in 1..sides } ?: sides
            b.placeResting(face, x, z)
        }
        pending = 0
    }

    /**
     * Lays resting dice out again after the floor area changed, each still showing its number,
     * so none is left outside the visible area. Does nothing during a throw.
     */
    fun relayout() {
        if (bodies.isEmpty() || isBusy) return
        layout(bodies.map { it.shape.resultFace(it.orientation).value })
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
        tidy()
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
                    if (pass == 0 && hit > DiceSimulation.MIN_IMPACT) impact(hit, withDie = true)
                }
            }
            // Dice that have stopped rolling are eased apart if they still touch too deeply.
            for (i in list.indices) for (j in i + 1 until list.size) list[i].separate(list[j])
            if (swept.isNotEmpty()) {
                for (b in swept) b.step(h)
                for (i in swept.indices) for (j in i + 1 until swept.size) swept[i].collide(swept[j])
                swept.removeAll { it.palmX < sweepEnd || it.rollTime > SWEEP_MAX_TIME }
            }
        }
        // A die that has just landed glides on at once (the frames stop once nothing moves).
        tidy()
    }

    /** Impacts are reported at most every [IMPACT_GAP] s, so many dice don't make a din. */
    private fun impact(strength: Float, withDie: Boolean) {
        if (lastImpact >= 0f && time - lastImpact < IMPACT_GAP) return
        lastImpact = time
        listener?.onImpact(strength, withDie)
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
        /** How long dice take to glide to new places, s (the screen's block changes size in this time too). */
        const val MOVE_TIME = 0.42f
        private const val TURN_TIME = 0.36f
        /** Each further die falling in at once starts this much higher, so they land one after another. */
        private const val DROP_STAGGER = 0.9f
        private const val SWEEP_MAX_TIME = 3f
        private const val MAX_COLS = 5

        /** Screen scale of the dice for a throw of [count] dice (1 for a single die). */
        fun zoomFor(count: Int): Float = 1f / kotlin.math.sqrt(1f + 0.35f * (max(1, count) - 1))
    }
}
