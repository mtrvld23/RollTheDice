package com.rollthedice.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import com.rollthedice.engine.DieShape
import com.rollthedice.engine.DieType
import com.rollthedice.engine.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sin
import kotlin.math.sqrt

/** Die mesh: position (3), normal (3), UV (2); stride [RoundedCubeMesh.STRIDE]. */
interface DieMesh {
    val vertices: FloatBuffer
    val indices: ShortBuffer
    val indexCount: Int
}

/** A label in an atlas cell: 0..1 coordinates inside the cell, clockwise rotation (degrees). */
class FaceLabel(val x: Float, val y: Float, val rotation: Float, val text: String, val size: Float)

/**
 * A polyhedron (D4, D8, D10, D12, D20) with rounded edges, exactly the physics shape:
 * a core grown by a sphere of radius [DieShape.radius]. Flat faces carry numbers from the atlas,
 * edges are cylindrical strips, vertices are spherical caps (smooth normals).
 */
class PolyMesh(shape: DieShape) : DieMesh {

    override val vertices: FloatBuffer
    override val indices: ShortBuffer
    override val indexCount: Int

    /** Labels per atlas cell (cell index = face index). */
    val labels: List<List<FaceLabel>>

    private val vData = ArrayList<Float>()
    private val pos = ArrayList<Vec3>()
    private val iData = ArrayList<Short>()

    private fun vertex(p: Vec3, n: Vec3, u: Float, v: Float): Int {
        vData += p.x; vData += p.y; vData += p.z
        vData += n.x; vData += n.y; vData += n.z
        vData += u; vData += v
        pos += p
        return pos.size - 1
    }

    /** A triangle wound to face outwards (along [outward]), for back-face culling. */
    private fun tri(a: Int, b: Int, c: Int, outward: Vec3) {
        val n = (pos[b] - pos[a]) cross (pos[c] - pos[a])
        iData += a.toShort()
        if ((n dot outward) >= 0f) { iData += b.toShort(); iData += c.toShort() } else { iData += c.toShort(); iData += b.toShort() }
    }

    init {
        val faces = shape.faces
        val r = shape.radius
        val k = shape.coreScale
        // A plain atlas cell (the last one, with no numbers) for edges and vertices.
        val plainU = (COLUMNS - 0.5f) / COLUMNS
        val plainV = (ROWS - 0.5f) / ROWS
        val allLabels = ArrayList<List<FaceLabel>>(faces.size)

        // Shared polyhedron vertices (by original coordinates).
        val corners = ArrayList<Vec3>()
        fun cornerIndex(p: Vec3): Int {
            val i = corners.indexOfFirst { (it - p).length() < 1e-4f }
            if (i >= 0) return i
            corners += p
            return corners.size - 1
        }
        val faceCorners = faces.map { f -> f.polygon.map { cornerIndex(it) } }

        // 1. Flat faces: core vertices pushed out along the normal by r (they lie in the original plane).
        for ((fi, f) in faces.withIndex()) {
            val n = f.normal
            val up = f.up
            val right = up cross n
            val fr = f.polygon.maxOf { (it - f.center).length() }
            val scale = 0.5f / fr * CELL_FILL
            val cellX = (fi % COLUMNS).toFloat()
            val cellY = (fi / COLUMNS).toFloat()
            val flat = f.polygon.map { it * k + n * r }
            val local = flat.map { p ->
                val d = p - f.center
                floatArrayOf(0.5f + (d dot right) * scale, 0.5f - (d dot up) * scale)
            }
            val ids = flat.mapIndexed { i, p -> vertex(p, n, (cellX + local[i][0]) / COLUMNS, (cellY + local[i][1]) / ROWS) }
            for (i in 1 until ids.size - 1) tri(ids[0], ids[i], ids[i + 1], n)

            // The inscribed radius of the visible flat part of the face sets the number size.
            val inR = local.indices.minOf { i ->
                val a = local[i]; val b = local[(i + 1) % local.size]
                val ex = b[0] - a[0]; val ey = b[1] - a[1]
                val len = sqrt(ex * ex + ey * ey)
                abs((0.5f - a[0]) * ey - (0.5f - a[1]) * ex) / len
            }
            allLabels += if (shape.type == DieType.D4) {
                // Like a real D4: each face vertex carries that vertex's number, facing it.
                f.vertexValues.mapIndexed { i, value ->
                    val dx = local[i][0] - 0.5f; val dy = local[i][1] - 0.5f
                    val deg = Math.toDegrees(atan2(dx.toDouble(), -dy.toDouble())).toFloat()
                    FaceLabel(0.5f + dx * 0.56f, 0.5f + dy * 0.56f, deg, value.toString(), inR * 0.62f)
                }
            } else {
                val digits = f.value.toString().length
                val size = inR * (if (digits > 1) 1.05f else 1.25f)
                listOf(FaceLabel(0.5f, 0.5f, 0f, f.value.toString(), size))
            }
        }

        // 2. Edges: a strip between the normals of two adjacent faces.
        for ((fa, ca) in faceCorners.withIndex()) {
            for (i in ca.indices) {
                val a = ca[i]; val b = ca[(i + 1) % ca.size]
                val fb = faceCorners.indices.first { it != fa && a in faceCorners[it] && b in faceCorners[it] }
                if (fb < fa) continue
                val na = faces[fa].normal; val nb = faces[fb].normal
                val pa = corners[a] * k; val pb = corners[b] * k
                var prevA = -1; var prevB = -1
                for (s in 0..EDGE_SEGMENTS) {
                    val n = slerp(na, nb, s.toFloat() / EDGE_SEGMENTS)
                    val ia = vertex(pa + n * r, n, plainU, plainV)
                    val ib = vertex(pb + n * r, n, plainU, plainV)
                    if (s > 0) { tri(prevA, prevB, ib, n); tri(prevA, ib, ia, n) }
                    prevA = ia; prevB = ib
                }
            }
        }

        // 3. Vertices: a fan forming a spherical cap between the faces meeting at the vertex.
        for ((ci, corner) in corners.withIndex()) {
            val around = faceCorners.indices.filter { ci in faceCorners[it] }
            val axis = corner.normalized()
            val e1 = (faces[around[0]].normal - axis * (faces[around[0]].normal dot axis)).normalized()
            val e2 = axis cross e1
            val ring = around.sortedBy { val n = faces[it].normal; atan2(n dot e2, n dot e1) }
            val p = corner * k
            val center = ring.map { faces[it].normal }.reduce { x, y -> x + y }.normalized()
            val ic = vertex(p + center * r, center, plainU, plainV)
            val rim = ArrayList<Int>()
            for (j in ring.indices) {
                val n0 = faces[ring[j]].normal; val n1 = faces[ring[(j + 1) % ring.size]].normal
                for (s in 0 until EDGE_SEGMENTS) {
                    val n = slerp(n0, n1, s.toFloat() / EDGE_SEGMENTS)
                    rim += vertex(p + n * r, n, plainU, plainV)
                }
            }
            for (j in rim.indices) tri(ic, rim[j], rim[(j + 1) % rim.size], axis)
        }

        labels = allLabels
        vertices = ByteBuffer.allocateDirect(vData.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(vData.toFloatArray()); position(0) }
        indices = ByteBuffer.allocateDirect(iData.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
            .apply { put(iData.toShortArray()); position(0) }
        indexCount = iData.size
    }

    companion object {
        const val COLUMNS = 8
        const val ROWS = 4
        /** Share of the cell taken by the face (margin from neighbor cells for mip filtering). */
        private const val CELL_FILL = 0.92f
        /** Segments per rounded edge. */
        private const val EDGE_SEGMENTS = 4

        /** Spherical interpolation of unit vectors. */
        private fun slerp(a: Vec3, b: Vec3, t: Float): Vec3 {
            val dot = (a dot b).coerceIn(-1f, 1f)
            val angle = acos(dot)
            if (angle < 1e-4f) return a
            val s = sin(angle)
            return (a * (sin((1f - t) * angle) / s) + b * (sin(t * angle) / s)).normalized()
        }
    }
}
/** Number atlas for polyhedra: flat medium-weight digits on a tonal background. */
object NumberAtlas {
    private const val CELL = 256

    fun create(labels: List<List<FaceLabel>>, bodyColor: Int, inkColor: Int, sides: Int): Bitmap {
        val bmp = Bitmap.createBitmap(CELL * PolyMesh.COLUMNS, CELL * PolyMesh.ROWS, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(bodyColor)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
            strokeCap = Paint.Cap.ROUND
        }
        for ((cell, list) in labels.withIndex()) {
            val ox = (cell % PolyMesh.COLUMNS) * CELL.toFloat()
            val oy = (cell / PolyMesh.COLUMNS) * CELL.toFloat()
            for (l in list) {
                paint.textSize = l.size * CELL
                val fm = paint.fontMetrics
                canvas.save()
                canvas.translate(ox + l.x * CELL, oy + l.y * CELL)
                canvas.rotate(l.rotation)
                canvas.drawText(l.text, 0f, -(fm.ascent + fm.descent) / 2f, paint)
                // Underline 6 and 9 so they aren't confused (on D8 and up).
                if (sides >= 8 && (l.text == "6" || l.text == "9")) {
                    val w = paint.measureText(l.text)
                    paint.strokeWidth = paint.textSize * 0.07f
                    val y = paint.textSize * 0.48f
                    canvas.drawLine(-w * 0.4f, y, w * 0.4f, y, paint)
                }
                canvas.restore()
            }
        }
        return bmp
    }
}
