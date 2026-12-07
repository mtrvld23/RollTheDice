package com.rollthedice.engine

/**
 * Face layout of the cube (opposite faces sum to 7).
 * Each face has a normal and tangent axes U (right) and V (up) used for UV mapping.
 */
object DiceFaces {
    class Face(val value: Int, val normal: Vec3, val u: Vec3, val v: Vec3)

    val faces: List<Face> = listOf(
        Face(1, Vec3(0f, 0f, 1f), Vec3(1f, 0f, 0f), Vec3(0f, 1f, 0f)),
        Face(2, Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1f, 0f)),
        Face(3, Vec3(0f, 1f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, -1f)),
        Face(4, Vec3(0f, -1f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f)),
        Face(5, Vec3(-1f, 0f, 0f), Vec3(0f, 0f, 1f), Vec3(0f, 1f, 0f)),
        Face(6, Vec3(0f, 0f, -1f), Vec3(-1f, 0f, 0f), Vec3(0f, 1f, 0f)),
    )

    fun face(value: Int): Face = faces[value - 1]

    /** The face pointing up for orientation [q]. */
    fun upperFace(q: Quat): Int = faces.maxBy { q.rotate(it.normal).y }.value
}
