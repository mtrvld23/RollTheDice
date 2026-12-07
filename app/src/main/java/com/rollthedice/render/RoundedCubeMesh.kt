package com.rollthedice.render

import com.rollthedice.engine.DiceFaces
import com.rollthedice.engine.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.tan

/**
 * A cube with rounded edges. Each face is a grid, denser near the edges;
 * points are projected onto the "core + sphere of radius r" surface for smooth normals.
 * Vertex: position (3), normal (3), UV in the face atlas (2).
 */
class RoundedCubeMesh(half: Float, radius: Float, edgeSegments: Int = 6, midSegments: Int = 3) : DieMesh {

    override val vertices: FloatBuffer
    override val indices: ShortBuffer
    override val indexCount: Int

    init {
        val core = half - radius
        // Coordinates along a face edge: uniform in normal angle within the rounded zone.
        val coords = buildList {
            for (k in edgeSegments downTo 1) add(-core - radius * tan(PI / 4 * k / edgeSegments).toFloat())
            for (k in 0..midSegments) add(-core + 2 * core * k / midSegments)
            for (k in 1..edgeSegments) add(core + radius * tan(PI / 4 * k / edgeSegments).toFloat())
        }
        val n = coords.size
        val vData = FloatArray(6 * n * n * 8)
        val iData = ShortArray(6 * (n - 1) * (n - 1) * 6)
        var vi = 0
        var ii = 0
        for ((faceIndex, face) in DiceFaces.faces.withIndex()) {
            val base = faceIndex * n * n
            val cellX = (faceIndex % 3) / FaceAtlas.COLUMNS.toFloat()
            val cellY = (faceIndex / 3) / 2f
            for (j in 0 until n) for (i in 0 until n) {
                val a = coords[i]
                val b = coords[j]
                val p = face.normal * half + face.u * a + face.v * b
                val c = Vec3(p.x.coerceIn(-core, core), p.y.coerceIn(-core, core), p.z.coerceIn(-core, core))
                val nrm = (p - c).normalized()
                val pos = c + nrm * radius
                val u = (a / half + 1f) / 2f
                val v = 1f - (b / half + 1f) / 2f
                vData[vi++] = pos.x; vData[vi++] = pos.y; vData[vi++] = pos.z
                vData[vi++] = nrm.x; vData[vi++] = nrm.y; vData[vi++] = nrm.z
                vData[vi++] = cellX + u / FaceAtlas.COLUMNS; vData[vi++] = cellY + v / 2f
            }
            for (j in 0 until n - 1) for (i in 0 until n - 1) {
                val i0 = (base + j * n + i).toShort()
                val i1 = (base + j * n + i + 1).toShort()
                val i2 = (base + (j + 1) * n + i + 1).toShort()
                val i3 = (base + (j + 1) * n + i).toShort()
                iData[ii++] = i0; iData[ii++] = i1; iData[ii++] = i2
                iData[ii++] = i0; iData[ii++] = i2; iData[ii++] = i3
            }
        }
        vertices = ByteBuffer.allocateDirect(vData.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            .apply { put(vData); position(0) }
        indices = ByteBuffer.allocateDirect(iData.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer()
            .apply { put(iData); position(0) }
        indexCount = iData.size
    }

    companion object {
        const val STRIDE = 8 * 4
    }
}
