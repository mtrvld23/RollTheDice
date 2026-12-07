package com.rollthedice.engine

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Unit orientation quaternion (w + xi + yj + zk). */
data class Quat(val w: Float, val x: Float, val y: Float, val z: Float) {

    operator fun times(o: Quat) = Quat(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    fun dot(o: Quat) = w * o.w + x * o.x + y * o.y + z * o.z

    fun normalized(): Quat {
        val l = sqrt(w * w + x * x + y * y + z * z)
        return if (l < 1e-8f) IDENTITY else Quat(w / l, x / l, y / l, z / l)
    }

    /** Rotate a vector: v' = q v q*. */
    fun rotate(v: Vec3): Vec3 {
        val q = Vec3(x, y, z)
        val t = (q cross v) * 2f
        return v + t * w + (q cross t)
    }

    /** Integrate angular velocity (in world coordinates) over a step dt. */
    fun integrate(omega: Vec3, dt: Float): Quat {
        val dq = Quat(0f, omega.x, omega.y, omega.z) * this
        val h = 0.5f * dt
        return Quat(w + dq.w * h, x + dq.x * h, y + dq.y * h, z + dq.z * h).normalized()
    }

    /** 4x4 model matrix (column-major, as in OpenGL) with translation [pos]. */
    fun toMatrix(out: FloatArray, pos: Vec3) {
        val xx = x * x; val yy = y * y; val zz = z * z
        val xy = x * y; val xz = x * z; val yz = y * z
        val wx = w * x; val wy = w * y; val wz = w * z
        out[0] = 1f - 2f * (yy + zz); out[1] = 2f * (xy + wz); out[2] = 2f * (xz - wy); out[3] = 0f
        out[4] = 2f * (xy - wz); out[5] = 1f - 2f * (xx + zz); out[6] = 2f * (yz + wx); out[7] = 0f
        out[8] = 2f * (xz + wy); out[9] = 2f * (yz - wx); out[10] = 1f - 2f * (xx + yy); out[11] = 0f
        out[12] = pos.x; out[13] = pos.y; out[14] = pos.z; out[15] = 1f
    }

    companion object {
        val IDENTITY = Quat(1f, 0f, 0f, 0f)

        fun fromAxisAngle(axis: Vec3, angle: Float): Quat {
            val a = axis.normalized()
            val s = sin(angle / 2f)
            return Quat(cos(angle / 2f), a.x * s, a.y * s, a.z * s)
        }

        /** Shortest rotation taking unit vector [from] to [to]. */
        fun fromTo(from: Vec3, to: Vec3): Quat {
            val d = from dot to
            if (d > 0.999999f) return IDENTITY
            if (d < -0.999999f) {
                var axis = Vec3(1f, 0f, 0f) cross from
                if (axis.lengthSq() < 1e-6f) axis = Vec3(0f, 0f, 1f) cross from
                return fromAxisAngle(axis, Math.PI.toFloat())
            }
            val c = from cross to
            return Quat(1f + d, c.x, c.y, c.z).normalized()
        }

        fun slerp(a: Quat, bIn: Quat, t: Float): Quat {
            var b = bIn
            var d = a.dot(b)
            if (d < 0f) {
                b = Quat(-b.w, -b.x, -b.y, -b.z); d = -d
            }
            if (d > 0.9995f) {
                return Quat(
                    a.w + (b.w - a.w) * t, a.x + (b.x - a.x) * t,
                    a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t,
                ).normalized()
            }
            val theta = acos(d.coerceIn(-1f, 1f))
            val s = sin(theta)
            val wa = sin((1f - t) * theta) / s
            val wb = sin(t * theta) / s
            return Quat(
                a.w * wa + b.w * wb, a.x * wa + b.x * wb,
                a.y * wa + b.y * wb, a.z * wa + b.z * wb,
            )
        }

        @Suppress("unused")
        fun angleBetween(a: Quat, b: Quat): Float = 2f * acos(abs(a.dot(b)).coerceAtMost(1f))
    }
}
