package com.rollthedice.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class DiceSimulationTest {

    private class Recorder : DiceSimulation.Listener {
        var result: Int? = null
        override fun onResult(value: Int) { result = value }
    }

    /** Runs a roll at a 60 Hz frame step; returns (result, duration). */
    private fun roll(sim: DiceSimulation, rec: Recorder): Pair<Int, Float> {
        rec.result = null
        sim.throwDice()
        var t = 0f
        while (rec.result == null && t < 5f) {
            sim.update(1f / 60f); t += 1f / 60f
        }
        return (rec.result ?: -1) to t
    }

    @Test
    fun rollFinishesWithinTwoSecondsAndShowsUpperFace() {
        val sim = DiceSimulation(Random(42))
        val rec = Recorder().also { sim.listener = it }
        val counts = IntArray(7)
        var maxT = 0f
        var sumT = 0f
        val n = 3000
        repeat(n) {
            val (value, t) = roll(sim, rec)
            assertTrue("result $value", value in 1..6)
            assertTrue("roll took $t s", t <= DiceSimulation.MAX_ROLL_TIME + 1f / 60f)
            assertEquals(value, DiceFaces.upperFace(sim.orientation))
            // The die rests flat on a face.
            assertEquals(1f, sim.orientation.rotate(DiceFaces.face(value).normal).y, 1e-3f)
            assertEquals(DiceSimulation.HALF, sim.position.y, 1e-4f)
            assertTrue(abs(sim.position.x) <= sim.boundsX && abs(sim.position.z) <= sim.boundsZ)
            counts[value]++
            maxT = maxOf(maxT, t); sumT += t
        }
        println("distribution: ${counts.drop(1)}, mean time ${sumT / n}, max $maxT")
        for (v in 1..6) assertTrue("face $v came up ${counts[v]} times", counts[v] in 380..620)
    }

    @Test
    fun respinRestartsRoll() {
        val sim = DiceSimulation(Random(7))
        val rec = Recorder().also { sim.listener = it }
        sim.throwDice()
        repeat(40) { sim.update(1f / 60f) }
        assertTrue(sim.isBusy)
        assertTrue(sim.throwDice())
        assertEquals(0f, sim.rollTime, 0f)
        var t = 0f
        while (rec.result == null) { sim.update(1f / 60f); t += 1f / 60f }
        assertTrue(t <= DiceSimulation.MAX_ROLL_TIME + 1f / 60f)
    }

    /** Side planes of the camera's view frustum, as in the renderer (portrait screen). */
    private fun frustumWalls(margin: Float = 0.05f): List<DiceSimulation.Plane> {
        val target = Vec3(0f, 0.3f, 0.15f)
        val elev = Math.toRadians(58.0)
        val eye = target + Vec3(0f, kotlin.math.sin(elev).toFloat(), kotlin.math.cos(elev).toFloat()) * 12f
        val f = (target - eye).normalized()
        val r = (f cross Vec3.UP).normalized()
        val u = r cross f
        val tx = 0.16f
        val ty = 0.268f
        fun ray(i: Float, j: Float) = f + r * (i * tx) + u * (j * ty)
        val corners = listOf(ray(-1f, -1f), ray(1f, -1f), ray(1f, 1f), ray(-1f, 1f))
        return (0 until 4).map { k ->
            var n = (corners[k] cross corners[(k + 1) % 4]).normalized()
            if ((n dot f) < 0f) n = n * -1f
            DiceSimulation.Plane(n, (n dot eye) + margin)
        }
    }

    @Test
    fun dieStaysInsideViewportWalls() {
        val walls = frustumWalls()
        val sim = DiceSimulation(Random(123))
        sim.walls = walls
        sim.boundsX = 1.3f
        sim.boundsZ = 1.3f
        val rec = Recorder().also { sim.listener = it }
        val core = DiceSimulation.HALF - DiceSimulation.RADIUS
        val corners = buildList {
            for (sx in -1..1 step 2) for (sy in -1..1 step 2) for (sz in -1..1 step 2)
                add(Vec3(sx * core, sy * core, sz * core))
        }
        fun worst(): Float {
            var w = Float.MAX_VALUE
            for (p in walls) for (c in corners) {
                val cw = sim.position + sim.orientation.rotate(c)
                w = minOf(w, (p.normal dot cw) - p.offset - DiceSimulation.RADIUS)
            }
            return w
        }
        var worstSeen = Float.MAX_VALUE
        repeat(1500) {
            rec.result = null
            // Sometimes re-roll mid-flight.
            sim.throwDice()
            var t = 0f
            var respun = false
            while (rec.result == null && t < 5f) {
                sim.update(1f / 60f); t += 1f / 60f
                if (!respun && it % 5 == 0 && t > 0.4f) { sim.throwDice(); respun = true; t = 0f }
                worstSeen = minOf(worstSeen, worst())
                assertTrue("die escaped past a wall by ${-worst()}", worst() > -0.12f)
            }
            assertTrue("roll took $t s", t <= DiceSimulation.MAX_ROLL_TIME + 1f / 60f)
            assertTrue("die at rest beyond a wall: ${worst()}", worst() > -0.02f)
        }
        println("minimum wall clearance: $worstSeen")
    }

    @Test
    fun allDiceRollFairlyAndRestFlatInsideWalls() {
        val walls = frustumWalls()
        for (type in DieType.entries) {
            val shape = DieShapes.get(type)
            assertEquals(type.sides, shape.faces.size)
            assertEquals((1..type.sides).toSet(), shape.faces.map { it.value }.toSet())
            val sim = DiceSimulation(Random(1000 + type.sides), shape)
            sim.walls = walls
            sim.boundsX = 1.3f
            sim.boundsZ = 1.3f
            sim.placeResting(1)
            val rec = Recorder().also { sim.listener = it }
            fun worst(): Float {
                var w = Float.MAX_VALUE
                val c = shape.core
                for (p in walls) for (i in c.indices step 3) {
                    val cw = sim.position + sim.orientation.rotate(Vec3(c[i], c[i + 1], c[i + 2]))
                    w = minOf(w, (p.normal dot cw) - p.offset - shape.radius)
                }
                return w
            }
            val counts = IntArray(type.sides + 1)
            val n = 150 * type.sides
            var maxT = 0f
            repeat(n) {
                val (value, t) = roll(sim, rec)
                assertTrue("${type.label}: result $value", value in 1..type.sides)
                assertTrue("${type.label}: roll took $t s", t <= DiceSimulation.MAX_ROLL_TIME + 1f / 60f)
                val face = shape.resultFace(sim.orientation)
                assertEquals("${type.label}: result face", value, face.value)
                val ny = sim.orientation.rotate(face.normal).y
                assertEquals("${type.label}: lies flat", if (shape.resultDown) -1f else 1f, ny, 1e-3f)
                assertTrue("${type.label}: at rest beyond a wall ${worst()}", worst() > -0.02f)
                counts[value]++
                maxT = maxOf(maxT, t)
            }
            println("${type.label}: ${counts.drop(1)}, max time $maxT")
            val expected = n.toFloat() / type.sides
            for (v in 1..type.sides) {
                assertTrue("${type.label}: $v came up ${counts[v]} times of ~$expected", counts[v] in (expected * 0.6f).toInt()..(expected * 1.4f).toInt())
            }
        }
    }

    @Test
    fun placeRestingShowsRequestedFace() {
        val sim = DiceSimulation(Random(1))
        for (v in 1..6) {
            sim.placeResting(v)
            assertEquals(v, DiceFaces.upperFace(sim.orientation))
        }
    }

    @Test
    fun oppositeFacesSumToSeven() {
        for (f in DiceFaces.faces) {
            val opposite = DiceFaces.faces.first { (it.normal + f.normal).length() < 1e-6f }
            assertEquals(7, f.value + opposite.value)
            assertEquals(1f, (f.u cross f.v) dot f.normal, 1e-6f)
        }
    }
}
