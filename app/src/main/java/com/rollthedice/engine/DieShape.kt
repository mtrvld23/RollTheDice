package com.rollthedice.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Die type. The key is used in DataStore. */
enum class DieType(val key: String, val sides: Int) {
    D4("d4", 4), D6("d6", 6), D8("d8", 8), D10("d10", 10), D12("d12", 12), D20("d20", 20);

    val label: String get() = "D$sides"

    /** Whether faces can be drawn with pips (only the six-sided die). */
    val hasPips: Boolean get() = this == D6

    companion object {
        fun byKey(key: String?): DieType = entries.firstOrNull { it.key == key } ?: D6
    }
}

/**
 * A polyhedron face.
 * @param value the face number (for D4: the number read at the top vertex when this face is down)
 * @param up the "up" direction for the label in the face plane
 * @param polygon face vertices in order (counter-clockwise when viewed from outside)
 */
class ShapeFace(
    val value: Int,
    val normal: Vec3,
    val center: Vec3,
    val polygon: List<Vec3>,
    val up: Vec3,
    /** For D4: the numbers at the face's vertices (in [polygon] order). */
    val vertexValues: List<Int> = emptyList(),
)

/**
 * A convex die for physics and rendering: a core polyhedron [core] grown by a sphere [radius]
 * (rounded edges), with numbered faces.
 */
class DieShape(
    val type: DieType,
    val faces: List<ShapeFace>,
    /** Core vertices, flattened: x, y, z. */
    val core: FloatArray,
    val radius: Float,
    val invInertia: Float,
    /** Circumscribed sphere radius (including rounding). */
    val boundRadius: Float,
    /** The result is read from the face pointing down (D4). */
    val resultDown: Boolean,
    /** Core = the original polyhedron scaled towards the center by this factor (face planes moved in by [radius]). */
    val coreScale: Float = 1f,
) {
    val sides: Int get() = type.sides

    /** Center height above the floor when the die rests on a face. */
    val inRadius: Float = faces.minOf { it.normal dot it.center }

    /**
     * Rest height correction. The rendered shape is exactly the physics shape
     * (core grown by a sphere), so a face already lies on the floor: no correction needed.
     */
    val restSink: Float = 0f

    /** The result face for orientation [q]. */
    fun resultFace(q: Quat): ShapeFace =
        if (resultDown) faces.minBy { q.rotate(it.normal).y } else faces.maxBy { q.rotate(it.normal).y }

    fun face(value: Int): ShapeFace = faces.first { it.value == value }
}

object DieShapes {
    private val cache = HashMap<DieType, DieShape>()

    fun get(type: DieType): DieShape = synchronized(cache) { cache.getOrPut(type) { build(type) } }

    private val PHI = ((1.0 + sqrt(5.0)) / 2.0).toFloat()

    private fun build(type: DieType): DieShape = when (type) {
        DieType.D6 -> cube()
        DieType.D4 -> polyhedron(
            type, listOf(Vec3(1f, 1f, 1f), Vec3(1f, -1f, -1f), Vec3(-1f, 1f, -1f), Vec3(-1f, -1f, 1f)),
            circumradius = 0.95f, rounding = 0.075f,
        )
        DieType.D8 -> polyhedron(
            type,
            listOf(Vec3(1f, 0f, 0f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f), Vec3(0f, -1f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 0f, -1f)),
            circumradius = 0.8f, rounding = 0.065f,
        )
        DieType.D10 -> {
            // Pentagonal trapezohedron: poles at ±1 and 10 belt vertices at alternating heights ±a;
            // with a = (1 − cos36°)/(1 + cos36°) every face is a planar kite.
            val c = cos(PI / 5).toFloat()
            val a = (1f - c) / (1f + c)
            val pts = mutableListOf(Vec3(0f, 1f, 0f), Vec3(0f, -1f, 0f))
            for (i in 0 until 10) {
                val ang = (PI / 5 * i).toFloat()
                pts += Vec3(cos(ang), if (i % 2 == 0) a else -a, sin(ang))
            }
            polyhedron(type, pts, circumradius = 0.8f, rounding = 0.06f)
        }
        DieType.D12 -> {
            val pts = mutableListOf<Vec3>()
            for (x in listOf(-1f, 1f)) for (y in listOf(-1f, 1f)) for (z in listOf(-1f, 1f)) pts += Vec3(x, y, z)
            val ip = 1f / PHI
            for (s1 in listOf(-1f, 1f)) for (s2 in listOf(-1f, 1f)) {
                pts += Vec3(0f, s1 * ip, s2 * PHI)
                pts += Vec3(s1 * ip, s2 * PHI, 0f)
                pts += Vec3(s1 * PHI, 0f, s2 * ip)
            }
            polyhedron(type, pts, circumradius = 0.78f, rounding = 0.06f)
        }
        DieType.D20 -> {
            val pts = mutableListOf<Vec3>()
            for (s1 in listOf(-1f, 1f)) for (s2 in listOf(-1f, 1f)) {
                pts += Vec3(0f, s1, s2 * PHI)
                pts += Vec3(s1, s2 * PHI, 0f)
                pts += Vec3(s2 * PHI, 0f, s1)
            }
            polyhedron(type, pts, circumradius = 0.8f, rounding = 0.06f)
        }
    }

    /** The original D6 with rounded edges. */
    private fun cube(): DieShape {
        val half = DiceSimulation.HALF
        val r = DiceSimulation.RADIUS
        val core = half - r
        val faces = DiceFaces.faces.map { f ->
            val c = f.normal * half
            val poly = listOf(
                c - f.u * half - f.v * half, c + f.u * half - f.v * half,
                c + f.u * half + f.v * half, c - f.u * half + f.v * half,
            )
            ShapeFace(f.value, f.normal, c, poly, f.v)
        }
        val coreArr = FloatArray(24).also { a ->
            var i = 0
            for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) for (sz in intArrayOf(-1, 1)) {
                a[i++] = sx * core; a[i++] = sy * core; a[i++] = sz * core
            }
        }
        return DieShape(DieType.D6, faces, coreArr, r, invInertia = 6f, boundRadius = sqrt(3f) * half, resultDown = false)
    }

    /**
     * Convex hull of a regular point set: faces are found by testing vertex triples
     * (at most 20 points, so this is instant); coplanar vertices are merged into a polygon.
     */
    private fun polyhedron(type: DieType, raw: List<Vec3>, circumradius: Float, rounding: Float): DieShape {
        val maxR = raw.maxOf { it.length() }
        val pts = raw.map { it * (circumradius / maxR) }
        val eps = 1e-3f * circumradius

        class RawFace(val normal: Vec3, val idx: List<Int>)
        val found = mutableListOf<RawFace>()
        for (i in pts.indices) for (j in i + 1 until pts.size) for (k in j + 1 until pts.size) {
            var n = (pts[j] - pts[i]) cross (pts[k] - pts[i])
            if (n.length() < 1e-6f) continue
            n = n.normalized()
            var d = n dot pts[i]
            var above = false
            var below = false
            for (p in pts) {
                val s = (n dot p) - d
                if (s > eps) above = true
                if (s < -eps) below = true
            }
            if (above && below) continue
            if (above) { n = -n; d = -d }
            if (found.any { (it.normal dot n) > 0.9999f }) continue
            val on = pts.indices.filter { abs((n dot pts[it]) - d) <= eps }
            found += RawFace(n, on)
        }
        require(found.size == type.sides) { "${type.label}: found ${found.size} faces" }

        // Sort each face's vertices around it.
        fun ordered(f: RawFace): List<Int> {
            val c = f.idx.map { pts[it] }.reduce { a, b -> a + b } * (1f / f.idx.size)
            val ax = (pts[f.idx[0]] - c).normalized()
            val ay = f.normal cross ax
            return f.idx.sortedBy { val d = pts[it] - c; atan2(d dot ay, d dot ax) }
        }

        // Deterministic face order: top to bottom, then by angle.
        val sorted = found.sortedWith(compareBy({ -it.normal.y }, { atan2(it.normal.z, it.normal.x) }))
        val values = IntArray(sorted.size)
        if (type == DieType.D4) {
            // Face number = number of the opposite vertex (seen from above when the face is down).
            for ((fi, f) in sorted.withIndex()) {
                val opposite = pts.indices.first { it !in f.idx }
                values[fi] = opposite + 1
            }
        } else {
            // Opposite faces sum to N + 1, like real dice.
            var next = 1
            for ((fi, f) in sorted.withIndex()) {
                if (values[fi] != 0) continue
                values[fi] = next
                val opp = sorted.indices.first { (sorted[it].normal dot f.normal) < -0.9999f }
                values[opp] = type.sides + 1 - next
                next++
            }
        }

        val faces = sorted.mapIndexed { fi, f ->
            val ring = ordered(f)
            val poly = ring.map { pts[it] }
            val center = poly.reduce { a, b -> a + b } * (1f / poly.size)
            // Label "up" points to the farthest vertex (the pole for the D10 kite).
            val far = poly.maxBy { (it - center).length() }
            val up = (far - center).let { it - f.normal * (it dot f.normal) }.normalized()
            ShapeFace(
                value = values[fi], normal = f.normal, center = center, polygon = poly, up = up,
                vertexValues = if (type == DieType.D4) ring.map { it + 1 } else emptyList(),
            )
        }

        // Core: all face planes moved inwards by rounding (faces of these dice are
        // equidistant from the center, so this is a plain scaling). Core + sphere of rounding = a die
        // with flat faces in their original places and rounded edges and vertices.
        val inR = faces.minOf { it.normal dot it.center }
        val k = 1f - rounding / inR
        val core = FloatArray(pts.size * 3)
        pts.forEachIndexed { i, p ->
            core[i * 3] = p.x * k; core[i * 3 + 1] = p.y * k; core[i * 3 + 2] = p.z * k
        }
        // Moment of inertia ≈ 0.22·m·R² (as for a cube: 1/6 at R = √3/2).
        val inertia = 0.222f * circumradius * circumradius
        return DieShape(type, faces, core, rounding, invInertia = 1f / inertia, boundRadius = circumradius, resultDown = type == DieType.D4, coreScale = k)
    }
}
