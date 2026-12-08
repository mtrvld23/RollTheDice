package com.rollthedice.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

class DiceSceneTest {

    private companion object {
        /**
         * Largest allowed sudden growth of a landed die's per-frame move (the die is ~1 unit wide).
         * A bounce off another die stays below it; a snap to a far rest point went up to ~0.7.
         */
        const val MAX_JUMP = 0.15f
        /** Overlap of two dice's real shapes allowed at rest (contacts keep a tiny slop). */
        const val MAX_PENETRATION = 0.02f
        /** Overlap allowed in any frame of a throw (the dice are about 1 unit wide). */
        const val MAX_FRAME_PENETRATION = 0.1f
        /** Overlaps deeper than this must be rare: under 1 in 10 000 pair-frames. */
        const val VISIBLE_PENETRATION = 0.04f
    }

    private class Recorder : DiceScene.Listener {
        var results: List<DieRoll>? = null
        override fun onFinished(results: List<DieRoll>) { this.results = results }
    }

    /** Throws all dice at 60 Hz; returns (results, duration). */
    private fun throwAll(scene: DiceScene, rec: Recorder): Pair<List<DieRoll>?, Float> {
        rec.results = null
        scene.throwAll()
        var t = 0f
        while (rec.results == null && t < 5f) { scene.update(1f / 60f); t += 1f / 60f }
        return rec.results to t
    }

    private fun checkThrows(types: List<DieType>, throws: Int, seed: Int) {
        val scene = DiceScene(Random(seed))
        // The floor grows as the camera zooms out for more dice, like in the renderer.
        val half = 1.45f / DiceScene.zoomFor(types.size)
        scene.boundsX = half; scene.boundsZ = half * 1.3f
        scene.setDice(types)
        val rec = Recorder().also { scene.listener = it }
        var overlaps = 0
        repeat(throws) {
            val (results, t) = throwAll(scene, rec)
            assertNotNull("throw did not finish", results)
            assertTrue("throw took $t s", t <= DiceSimulation.MAX_ROLL_TIME + 1f / 60f)
            assertEquals(types, results!!.map { it.die })
            for ((i, b) in scene.bodies.withIndex()) {
                val r = results[i]
                assertTrue(r.value in 1..r.die.sides)
                assertEquals("die $i result", r.value, b.shape.resultFace(b.orientation).value)
                // Resting flat on a face, inside the area.
                assertEquals("die $i not flat", b.shape.inRadius, b.position.y, 1e-3f)
                assertTrue("die $i outside: ${b.position}", abs(b.position.x) <= scene.boundsX && abs(b.position.z) <= scene.boundsZ)
            }
            for (i in scene.bodies.indices) for (j in i + 1 until scene.bodies.size) {
                if (scene.bodies[i].penetration(scene.bodies[j]) > MAX_PENETRATION) overlaps++
            }
        }
        // Resting dice never cut into each other.
        assertEquals("overlapping pairs in $throws throws", 0, overlaps)
    }

    @Test
    fun twoD6AndD20() = checkThrows(listOf(DieType.D6, DieType.D6, DieType.D20), 400, 1)

    @Test
    fun tenDice() = checkThrows(DiceSet.of(mapOf(DieType.D4 to 2, DieType.D6 to 4, DieType.D12 to 2, DieType.D20 to 2))!!.dice, 200, 2)

    /**
     * Largest sideways move of any die in one 60 Hz frame after it has landed, over [throws] throws.
     * A die rolling on the floor moves smoothly; a jump means it was teleported (pushed or snapped).
     */
    private fun maxLandedStep(types: List<DieType>, throws: Int, seed: Int): Float {
        val scene = DiceScene(Random(seed))
        val half = 1.45f / DiceScene.zoomFor(types.size)
        scene.boundsX = half; scene.boundsZ = half * 1.3f
        scene.setDice(types)
        val rec = Recorder().also { scene.listener = it }
        var worst = 0f
        var deepest = 0f
        var pairFrames = 0L
        var visibleFrames = 0L
        repeat(throws) {
            rec.results = null
            scene.throwAll()
            val n = scene.bodies.size
            val landed = BooleanArray(n)
            val lastX = FloatArray(n) { scene.bodies[it].position.x }
            val lastZ = FloatArray(n) { scene.bodies[it].position.z }
            // Speed along the floor in the previous frame: a smooth die moves about as much as it did.
            val lastStep = FloatArray(n)
            var t = 0f
            while (rec.results == null && t < 5f) {
                scene.update(1f / 60f); t += 1f / 60f
                for (i in 0 until n) for (j in i + 1 until n) {
                    val d = scene.bodies[i].penetration(scene.bodies[j])
                    deepest = maxOf(deepest, d)
                    pairFrames++
                    if (d > VISIBLE_PENETRATION) visibleFrames++
                }
                for ((i, b) in scene.bodies.withIndex()) {
                    val p = b.position
                    val step = sqrt((p.x - lastX[i]) * (p.x - lastX[i]) + (p.z - lastZ[i]) * (p.z - lastZ[i]))
                    if (landed[i]) worst = maxOf(worst, step - lastStep[i])
                    if (p.y < b.shape.boundRadius * 1.05f) landed[i] = true
                    lastX[i] = p.x; lastZ[i] = p.z; lastStep[i] = step
                }
            }
        }
        println("deepest overlap of two dice in any frame: $deepest; frames with an overlap over $VISIBLE_PENETRATION: $visibleFrames of $pairFrames pair-frames; max sudden step $worst")
        assertTrue("dice overlapped by $deepest", deepest < MAX_FRAME_PENETRATION)
        assertTrue("$visibleFrames frames with visible overlap", visibleFrames * 10_000 < pairFrames)
        return worst
    }

    @Test
    fun landedDiceDontJump() {
        val ten = DiceSet.of(mapOf(DieType.D4 to 2, DieType.D6 to 4, DieType.D12 to 2, DieType.D20 to 2))!!.dice
        val worstTen = maxLandedStep(ten, 100, 7)
        val worstThree = maxLandedStep(listOf(DieType.D6, DieType.D6, DieType.D20), 200, 8)
        println("max sudden step: ten=$worstTen three=$worstThree")
        assertTrue("a landed die jumped by $worstTen", worstTen < MAX_JUMP)
        assertTrue("a landed die jumped by $worstThree", worstThree < MAX_JUMP)
    }

    @Test
    fun layoutKeepsDiceApart() {
        val scene = DiceScene(Random(3))
        val half = 1.45f / DiceScene.zoomFor(10)
        scene.boundsX = half; scene.boundsZ = half
        scene.setDice(List(10) { DieType.D6 })
        for (i in 0 until 10) for (j in i + 1 until 10) {
            val a = scene.bodies[i].position; val b = scene.bodies[j].position
            val d = sqrt((a.x - b.x) * (a.x - b.x) + (a.z - b.z) * (a.z - b.z))
            assertTrue(d >= scene.bodies[i].collisionRadius * 2f)
        }
    }

    @Test
    fun setCapAndIds() {
        assertNull(DiceSet.of(mapOf(DieType.D6 to 1)))
        assertNull(DiceSet.of(mapOf(DieType.D6 to 11)))
        assertNull(DiceSet.of(mapOf(DieType.D6 to 6, DieType.D20 to 5)))
        val s = DiceSet.of(mapOf(DieType.D20 to 1, DieType.D6 to 2))!!
        assertEquals("d6x2-d20x1", s.id)
        assertEquals("2×D6 + D20", s.label)
        assertEquals(listOf(DieType.D6, DieType.D6, DieType.D20), s.dice)
        assertEquals(s, DiceSet.parse(s.id))
        assertNull(DiceSet.parse("d7x2"))
        assertEquals(10, DiceSet.of(mapOf(DieType.D4 to 10))!!.size)
    }

    @Test
    fun rollCodecRoundTrip() {
        val rolls = listOf(DieRoll(DieType.D6, 3), DieRoll(DieType.D6, 5), DieRoll(DieType.D20, 17))
        assertEquals("6:3,6:5,20:17", RollCodec.encode(rolls))
        assertEquals(rolls, RollCodec.decode("6:3,6:5,20:17"))
        assertNull(RollCodec.decode("6:7"))
        assertNull(RollCodec.decode(""))
    }
}
