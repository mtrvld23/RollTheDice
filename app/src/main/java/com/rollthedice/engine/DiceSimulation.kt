package com.rollthedice.engine

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Dice roll physics: a rigid body (a cube with rounded edges) under gravity,
 * hitting the floor and invisible walls via impulses with restitution and friction.
 *
 * A roll is guaranteed to finish within [MAX_ROLL_TIME] seconds: when the die has almost
 * stopped (or time is running out), a short "settle" phase tips it onto the nearest face.
 * The result is decided by physics alone: no result tweaking.
 *
 * The hot loop (600 substeps per second) works on primitive float fields and allocates
 * nothing on the heap; otherwise garbage collection causes visible animation hitches.
 */
@Suppress("MemberVisibilityCanBePrivate")
class DiceSimulation(
    private val random: Random = Random.Default,
    initialShape: DieShape = DieShapes.get(DieType.D6),
) {

    /** Die shape (D4…D20). Change it via [setShape]. */
    var shape: DieShape = initialShape; private set

    enum class Phase { IDLE, ROLLING, SETTLING }

    interface Listener {
        /** A hit on the floor or a wall; strength is the normal impact speed. */
        fun onImpact(strength: Float) {}
        fun onResult(value: Int) {}
    }

    var listener: Listener? = null

    // Body state: position, orientation (quaternion), linear and angular velocity.
    private var px = 0f; private var py = HALF; private var pz = 0f
    private var qw = 1f; private var qx = 0f; private var qy = 0f; private var qz = 0f
    private var vx = 0f; private var vy = 0f; private var vz = 0f
    private var wx = 0f; private var wy = 0f; private var wz = 0f

    var position: Vec3
        get() = Vec3(px, py, pz)
        private set(v) { px = v.x; py = v.y; pz = v.z }

    var orientation: Quat
        get() = Quat(qw, qx, qy, qz)
        private set(q) { qw = q.w; qx = q.x; qy = q.y; qz = q.z }

    var velocity: Vec3
        get() = Vec3(vx, vy, vz)
        private set(v) { vx = v.x; vy = v.y; vz = v.z }

    var angularVelocity: Vec3
        get() = Vec3(wx, wy, wz)
        private set(v) { wx = v.x; wy = v.y; wz = v.z }

    val positionY: Float get() = py

    var phase = Phase.IDLE; private set

    /** Time since the current spin started, s. */
    var rollTime = 0f; private set

    /** Half-extents of the area the die can roll on. */
    var boundsX = 1.6f
    var boundsZ = 1.6f

    /** Wall plane: the inside is the points where normal·x ≥ offset. */
    data class Plane(val normal: Vec3, val offset: Float)

    /**
     * Walls along the visible area (the side planes of the camera's view frustum).
     * If empty, vertical walls at [boundsX]/[boundsZ] are used.
     */
    var walls: List<Plane> = emptyList()
        set(value) {
            field = value
            wallData = FloatArray(value.size * 4).also { a ->
                value.forEachIndexed { i, w ->
                    a[i * 4] = w.normal.x; a[i * 4 + 1] = w.normal.y; a[i * 4 + 2] = w.normal.z; a[i * 4 + 3] = w.offset
                }
            }
        }
    private var wallData = FloatArray(0)

    private var accumulator = 0f
    private var restTime = 0f
    private var lastImpactTime = -1f

    private var settleFrom = Quat.IDENTITY
    private var settleTo = Quat.IDENTITY
    private var settleFromXZ = Vec3.ZERO
    private var settleToXZ = Vec3.ZERO
    private var settleLift = 0f
    private var settleT = 0f
    private var settleDuration = SETTLE_DURATION
    private var settleResult = 1

    val isBusy get() = phase != Phase.IDLE

    /** Switch the die: the new one lies in the center showing [face] (or 1 if there is no such number). */
    fun setShape(newShape: DieShape, face: Int) {
        shape = newShape
        placeResting(if (face in 1..newShape.sides) face else 1)
    }

    /** Place the die at rest so that it shows [face]. */
    fun placeResting(face: Int, yaw: Float = random.nextFloat() * 6.2831855f) {
        val s = shape
        val n = s.face(face).normal
        val q = Quat.fromAxisAngle(Vec3.UP, yaw) * Quat.fromTo(n, if (s.resultDown) DOWN else Vec3.UP)
        orientation = q
        position = Vec3(0f, restHeight(q) - s.restSink, 0f)
        velocity = Vec3.ZERO
        angularVelocity = Vec3.ZERO
        phase = Phase.IDLE
    }

    /**
     * Roll. If the die is still moving, spins it again from its current pose.
     * @return true if this was a re-roll while spinning.
     */
    fun throwDice(): Boolean {
        val respin = phase != Phase.IDLE
        rollTime = 0f
        restTime = 0f
        accumulator = 0f
        lastImpactTime = -1f
        if (py < shape.inRadius) py = shape.inRadius

        val up = randRange(8.0f, 10.0f)
        val airTime = 2f * up / GRAVITY
        // Landing target: a random point near the center of the area.
        val tx = randRange(-0.55f, 0.55f) * boundsX
        val tz = randRange(-0.55f, 0.55f) * boundsZ
        vx = (tx - px) / airTime + randRange(-0.6f, 0.6f)
        vy = up
        vz = (tz - pz) / airTime + randRange(-0.6f, 0.6f)

        val axis = Vec3(randRange(-1f, 1f), randRange(-1f, 1f), randRange(-1f, 1f)).normalized()
            .let { if (it.lengthSq() < 0.5f) Vec3(1f, 0f, 0f) else it }
        angularVelocity = axis * randRange(14f, 22f)
        phase = Phase.ROLLING
        return respin
    }

    /** Advance the simulation by [frameDt] seconds of real time. */
    fun update(frameDt: Float) {
        val dt = frameDt.coerceIn(0f, 1f / 20f)
        when (phase) {
            Phase.IDLE -> return
            Phase.SETTLING -> updateSettle(dt)
            Phase.ROLLING -> {
                accumulator += dt
                while (accumulator >= SUBSTEP && phase == Phase.ROLLING) {
                    substep(SUBSTEP)
                    accumulator -= SUBSTEP
                }
                if (phase == Phase.SETTLING && accumulator > 0f) {
                    updateSettle(accumulator); accumulator = 0f
                }
            }
        }
    }

    /** Model matrix (column-major) without allocations. */
    fun modelMatrix(out: FloatArray) {
        val xx = qx * qx; val yy = qy * qy; val zz = qz * qz
        val xy = qx * qy; val xz = qx * qz; val yz = qy * qz
        val wxq = qw * qx; val wyq = qw * qy; val wzq = qw * qz
        out[0] = 1f - 2f * (yy + zz); out[1] = 2f * (xy + wzq); out[2] = 2f * (xz - wyq); out[3] = 0f
        out[4] = 2f * (xy - wzq); out[5] = 1f - 2f * (xx + zz); out[6] = 2f * (yz + wxq); out[7] = 0f
        out[8] = 2f * (xz + wyq); out[9] = 2f * (yz - wxq); out[10] = 1f - 2f * (xx + yy); out[11] = 0f
        out[12] = px; out[13] = py; out[14] = pz; out[15] = 1f
    }

    private fun substep(h: Float) {
        rollTime += h
        vy -= GRAVITY * h
        px += vx * h; py += vy * h; pz += vz * h
        integrateOrientation(h)

        var contact = false
        var impact = 0f
        val floorImpact = resolvePlane(0f, 1f, 0f, 0f, RESTITUTION)
        if (floorImpact >= 0f) {
            contact = true; impact = max(impact, floorImpact)
        }
        val w = wallData
        if (w.isNotEmpty()) {
            var i = 0
            while (i < w.size) {
                impact = max(impact, resolvePlane(w[i], w[i + 1], w[i + 2], w[i + 3], WALL_RESTITUTION))
                i += 4
            }
        } else {
            impact = max(impact, resolvePlane(-1f, 0f, 0f, -boundsX, WALL_RESTITUTION))
            impact = max(impact, resolvePlane(1f, 0f, 0f, -boundsX, WALL_RESTITUTION))
            impact = max(impact, resolvePlane(0f, 0f, -1f, -boundsZ, WALL_RESTITUTION))
            impact = max(impact, resolvePlane(0f, 0f, 1f, -boundsZ, WALL_RESTITUTION))
        }

        if (impact > MIN_IMPACT && rollTime - lastImpactTime > 0.08f) {
            lastImpactTime = rollTime
            listener?.onImpact(impact)
        }

        // Air and rolling resistance.
        val ad = 1f - (if (contact) ROLLING_ANGULAR_DAMPING else AIR_ANGULAR_DAMPING) * h
        wx *= ad; wy *= ad; wz *= ad
        if (contact) {
            val k = 1f - ROLLING_LINEAR_DAMPING * h
            vx *= k; vz *= k
        }

        val speed = sqrt(vx * vx + vy * vy + vz * vz)
        val spin = sqrt(wx * wx + wy * wy + wz * wz)
        restTime = if (contact && speed < 0.3f && spin < 1.0f) restTime + h else 0f
        if (restTime > 0.05f) {
            beginSettle(SETTLE_DURATION)
        } else if (rollTime >= FORCE_SETTLE_AT) {
            beginSettle(MAX_ROLL_TIME - rollTime - 0.01f)
        }
    }

    /** q ← normalize(q + ½·(0, ω)·q·h), angular velocity in world coordinates. */
    private fun integrateOrientation(h: Float) {
        val dw = -wx * qx - wy * qy - wz * qz
        val dx = wx * qw + wy * qz - wz * qy
        val dy = -wx * qz + wy * qw + wz * qx
        val dz = wx * qy - wy * qx + wz * qw
        val k = 0.5f * h
        var nw = qw + dw * k; var nx = qx + dx * k; var ny = qy + dy * k; var nz = qz + dz * k
        val l = sqrt(nw * nw + nx * nx + ny * ny + nz * nz)
        if (l < 1e-8f) { nw = 1f; nx = 0f; ny = 0f; nz = 0f } else { nw /= l; nx /= l; ny /= l; nz /= l }
        qw = nw; qx = nx; qy = ny; qz = nz
    }

    /**
     * Collision of the rounded die with the plane n·x ≥ offset.
     * The rounded die is a core polyhedron grown by a sphere of radius [RADIUS], so it is enough
     * to test the core's corners. @return impact speed, or -1 if there was no contact.
     */
    private fun resolvePlane(nx: Float, ny: Float, nz: Float, offset: Float, restitution: Float): Float {
        var maxPen = 0f
        var impact = -1f
        val s = shape
        val cc = s.core
        val radius = s.radius
        val invI = s.invInertia
        var i = 0
        while (i < cc.size) {
            val cx = cc[i]; val cy = cc[i + 1]; val cz = cc[i + 2]
            i += 3
            // Rotate the corner by the quaternion: r' = c + w·t + u×t, t = 2·(u×c).
            val tx = 2f * (qy * cz - qz * cy)
            val ty = 2f * (qz * cx - qx * cz)
            val tz = 2f * (qx * cy - qy * cx)
            val ox = cx + qw * tx + (qy * tz - qz * ty)
            val oy = cy + qw * ty + (qz * tx - qx * tz)
            val oz = cz + qw * tz + (qx * ty - qy * tx)

            val dist = nx * (px + ox) + ny * (py + oy) + nz * (pz + oz) - offset - radius
            if (dist >= 0f) continue
            maxPen = max(maxPen, -dist)
            impact = max(impact, 0f)

            // Lever arm to the contact point (on the rounded surface).
            val rx = ox - nx * radius; val ry = oy - ny * radius; val rz = oz - nz * radius
            var vpx = vx + (wy * rz - wz * ry)
            var vpy = vy + (wz * rx - wx * rz)
            var vpz = vz + (wx * ry - wy * rx)
            val vn = vpx * nx + vpy * ny + vpz * nz
            if (vn >= 0f) continue
            impact = max(impact, -vn)

            val rnx = ry * nz - rz * ny; val rny = rz * nx - rx * nz; val rnz = rx * ny - ry * nx
            val kn = INV_MASS + invI * (rnx * rnx + rny * rny + rnz * rnz)
            val e = if (vn < -1.0f) restitution else 0f
            val jn = -(1f + e) * vn / kn
            vx += nx * jn * INV_MASS; vy += ny * jn * INV_MASS; vz += nz * jn * INV_MASS
            wx += rnx * jn * invI; wy += rny * jn * invI; wz += rnz * jn * invI

            // Coulomb friction.
            vpx = vx + (wy * rz - wz * ry)
            vpy = vy + (wz * rx - wx * rz)
            vpz = vz + (wx * ry - wy * rx)
            val vdn = vpx * nx + vpy * ny + vpz * nz
            val vtx = vpx - nx * vdn; val vty = vpy - ny * vdn; val vtz = vpz - nz * vdn
            val vtl = sqrt(vtx * vtx + vty * vty + vtz * vtz)
            if (vtl > 1e-4f) {
                val ttx = vtx / vtl; val tty = vty / vtl; val ttz = vtz / vtl
                val rtx = ry * ttz - rz * tty; val rty = rz * ttx - rx * ttz; val rtz = rx * tty - ry * ttx
                val kt = INV_MASS + invI * (rtx * rtx + rty * rty + rtz * rtz)
                val jt = min(vtl / kt, FRICTION * jn)
                vx -= ttx * jt * INV_MASS; vy -= tty * jt * INV_MASS; vz -= ttz * jt * INV_MASS
                wx -= rtx * jt * invI; wy -= rty * jt * invI; wz -= rtz * jt * invI
            }
        }
        if (maxPen > 0f) { px += nx * maxPen; py += ny * maxPen; pz += nz * maxPen }
        return impact
    }

    /** Center height at which the die with orientation [q] touches the floor. */
    private fun restHeight(q: Quat): Float {
        var minY = Float.MAX_VALUE
        val cc = shape.core
        var i = 0
        while (i < cc.size) {
            // y component of the rotated corner.
            val cx = cc[i]; val cy = cc[i + 1]; val cz = cc[i + 2]
            i += 3
            val tx = 2f * (q.y * cz - q.z * cy)
            val ty = 2f * (q.z * cx - q.x * cz)
            val tz = 2f * (q.x * cy - q.y * cx)
            val oy = cy + q.w * ty + (q.z * tx - q.x * tz)
            minY = min(minY, oy)
        }
        return shape.radius - minY
    }

    private fun beginSettle(duration: Float) {
        val o = orientation
        val s = shape
        val best = s.resultFace(o)
        val worldNormal = o.rotate(best.normal)
        settleResult = best.value
        settleFrom = o
        settleTo = (Quat.fromTo(worldNormal, if (s.resultDown) DOWN else Vec3.UP) * o).normalized()
        settleFromXZ = Vec3(px, 0f, pz)
        val m = s.boundRadius * 0.6f
        settleToXZ = keepInsideWalls(
            Vec3(
                (px + vx * 0.08f).coerceIn(-boundsX + m, boundsX - m),
                0f,
                (pz + vz * 0.08f).coerceIn(-boundsZ + m, boundsZ - m),
            ),
            restHeight(settleTo) - s.restSink,
        )
        settleLift = max(0f, py - restHeight(o))
        settleDuration = duration.coerceAtLeast(0.12f)
        settleT = 0f
        phase = Phase.SETTLING
    }

    private fun updateSettle(dt: Float) {
        rollTime += dt
        settleT = min(1f, settleT + dt / settleDuration)
        val e = 1f - (1f - settleT).let { it * it * it } // easeOutCubic
        val q = Quat.slerp(settleFrom, settleTo, e)
        orientation = q
        val f = settleFromXZ; val t = settleToXZ
        px = f.x + (t.x - f.x) * e
        pz = f.z + (t.z - f.z) * e
        py = restHeight(q) - shape.restSink * e + settleLift * (1f - e) * (1f - e)
        if (settleT >= 1f) {
            orientation = settleTo
            // The face lies flat on the floor: the center is at the inscribed sphere radius.
            px = t.x; py = shape.inRadius; pz = t.z
            vx = 0f; vy = 0f; vz = 0f
            wx = 0f; wy = 0f; wz = 0f
            phase = Phase.IDLE
            listener?.onResult(settleResult)
        }
    }

    /**
     * Shifts the rest point (x, z) horizontally so that the resting die fits entirely
     * inside all [walls] (with margin for any rotation around the vertical axis).
     */
    private fun keepInsideWalls(xz: Vec3, restY: Float): Vec3 {
        if (walls.isEmpty()) return xz
        var x = xz.x
        var z = xz.z
        repeat(4) {
            for (w in walls) {
                val n = w.normal
                val hn2 = n.x * n.x + n.z * n.z
                if (hn2 < 1e-6f) continue
                val extent = if (shape.type == DieType.D6) HALF * (SQRT2 * sqrt(hn2) + abs(n.y)) else shape.boundRadius
                val deficit = w.offset + extent - (n.x * x + n.y * restY + n.z * z)
                if (deficit > 0f) {
                    x += n.x / hn2 * deficit
                    z += n.z / hn2 * deficit
                }
            }
        }
        return Vec3(x, 0f, z)
    }

    private fun randRange(a: Float, b: Float) = a + random.nextFloat() * (b - a)

    companion object {
        const val HALF = 0.5f
        /** Edge rounding radius of the D6. */
        const val RADIUS = 0.09f
        private const val SQRT2 = 1.4142135f
        /** Hits weaker than this (normal speed) are not reported to the listener. */
        const val MIN_IMPACT = 1.2f

        const val GRAVITY = 30f
        const val RESTITUTION = 0.35f
        const val WALL_RESTITUTION = 0.5f
        const val FRICTION = 0.45f
        const val AIR_ANGULAR_DAMPING = 0.15f
        const val ROLLING_ANGULAR_DAMPING = 3.0f
        const val ROLLING_LINEAR_DAMPING = 2.0f

        /** Maximum duration of one spin, s. */
        const val MAX_ROLL_TIME = 2.0f
        const val SETTLE_DURATION = 0.3f
        const val FORCE_SETTLE_AT = MAX_ROLL_TIME - 0.32f

        private const val SUBSTEP = 1f / 600f
        private const val INV_MASS = 1f
        private val DOWN = Vec3(0f, -1f, 0f)
    }
}
