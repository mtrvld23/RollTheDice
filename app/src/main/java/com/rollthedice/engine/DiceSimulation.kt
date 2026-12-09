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
    private var settleVX = 0f
    private var settleVZ = 0f
    private var settleT = 0f
    private var settleDuration = SETTLE_DURATION
    private var settleResult = 1

    val isBusy get() = phase != Phase.IDLE

    /**
     * Where the die should come to lie after the dice on the table changed (not after a throw):
     * a die falling in glides there once it lands. Cleared by a throw.
     */
    var homeX = 0f; private set
    var homeZ = 0f; private set
    var hasHome = false; private set
    /** The face the die should show once it is at rest (0: any); cleared by a throw. */
    var wantFace = 0
    /** Falling in from above the view: the top wall lets it through until it lands. */
    private var dropping = false
    /** Body color of this die (ARGB), or 0 for the theme's die color. */
    var tint = 0

    /** Height of a little hop while gliding (a die turning over to another face). */
    private var settleHop = 0f

    /**
     * Being swept off the table by an invisible palm moving to the left (−x) from [palmX]: the palm
     * pushes the die (with friction, so it tips and tumbles), there are no walls, and it never settles.
     */
    var sweeping = false; private set
    var palmX = 0f; private set
    private var palmZ = 0f
    private var palmV = 0f
    private var palmT = 0f
    /** This die's palm: the way it pushes (mostly −x, a little askew) and how it leans and hits. */
    private var palmUx = -1f
    private var palmUz = 0f
    private var palmNx = PALM_NX
    private var palmNy = PALM_NY
    private var palmPower = 1f

    /**
     * Starts the sweep. Each die gets a slightly different hit ([random]): a hand knocking dice off a
     * table is not a straight ruler, so they go off askew, some higher and harder than others.
     */
    fun sweepFrom(x: Float, random: kotlin.random.Random = kotlin.random.Random.Default) {
        hasHome = false; wantFace = 0; dropping = false
        velocity = Vec3.ZERO; angularVelocity = Vec3.ZERO
        rollTime = 0f; restTime = 0f; accumulator = 0f; lastImpactTime = -1f
        val yaw = (random.nextFloat() * 2f - 1f) * PALM_YAW
        palmUx = -kotlin.math.cos(yaw); palmUz = kotlin.math.sin(yaw)
        val lean = PALM_LEAN + (random.nextFloat() * 2f - 1f) * PALM_LEAN_SPREAD
        palmNx = kotlin.math.cos(lean); palmNy = kotlin.math.sin(lean)
        palmPower = 1f + (random.nextFloat() * 2f - 1f) * PALM_POWER_SPREAD
        palmX = x; palmZ = pz; palmV = PALM_START * palmPower; palmT = 0f
        sweeping = true
        phase = Phase.ROLLING
    }

    fun setHome(x: Float, z: Float) { homeX = x; homeZ = z; hasHome = true }
    fun clearHome() { hasHome = false }

    /** The face that is up (or down, for a D4) now. */
    val shownFace: Int get() = shape.resultFace(orientation).value

    /**
     * Radius of the sphere used for collisions with other dice. It covers the die's horizontal
     * extent at rest, so resting dice that keep this distance never intersect.
     */
    val collisionRadius: Float
        get() = if (shape.type == DieType.D6) HALF * SQRT2 else shape.boundRadius * 0.95f

    /** All dice of the scene (this one included); resting places are chosen so they don't overlap. */
    var neighbors: List<DiceSimulation> = emptyList()

    // Scratch results of the contact search (no allocations in the hot loop).
    private var cDepth = 0f
    private var cnx = 0f; private var cny = 0f; private var cnz = 0f
    private var cpx = 0f; private var cpy = 0f; private var cpz = 0f

    /**
     * Deepest contact of [pr]'s rounded probes with [hl]'s rounded shape: depth, the normal pushing
     * [pr] out and the contact point go to the scratch fields of this object. Both dice are their
     * core polyhedron grown by a sphere, so the overlap is the sum of the radii minus the distance
     * from the probe to [hl]'s core (exact, edges and corners of [hl] included).
     */
    private fun deepest(pr: DiceSimulation, hl: DiceSimulation): Float {
        val hp = hullOf(pr.shape).probes
        val hh = hullOf(hl.shape)
        val planes = hh.planes
        val ra = pr.shape.radius
        val reach = ra + hl.shape.radius
        var best = 0f
        var i = 0
        while (i < hp.size) {
            val lx = hp[i]; val ly = hp[i + 1]; val lz = hp[i + 2]
            i += 3
            // World position of the probe: pr.pos + rotate(pr.q, l).
            var tx = 2f * (pr.qy * lz - pr.qz * ly)
            var ty = 2f * (pr.qz * lx - pr.qx * lz)
            var tz = 2f * (pr.qx * ly - pr.qy * lx)
            val wx0 = pr.px + lx + pr.qw * tx + (pr.qy * tz - pr.qz * ty)
            val wy0 = pr.py + ly + pr.qw * ty + (pr.qz * tx - pr.qx * tz)
            val wz0 = pr.pz + lz + pr.qw * tz + (pr.qx * ty - pr.qy * tx)
            // Into hl's frame: rotate by the conjugate of hl.q.
            val dx = wx0 - hl.px; val dy = wy0 - hl.py; val dz = wz0 - hl.pz
            val ux = -hl.qx; val uy = -hl.qy; val uz = -hl.qz
            tx = 2f * (uy * dz - uz * dy)
            ty = 2f * (uz * dx - ux * dz)
            tz = 2f * (ux * dy - uy * dx)
            val bx = dx + hl.qw * tx + (uy * tz - uz * ty)
            val by = dy + hl.qw * ty + (uz * tx - ux * tz)
            val bz = dz + hl.qw * tz + (ux * ty - uy * tx)
            var maxS = -Float.MAX_VALUE
            var face = 0
            var j = 0
            var far = false
            while (j < planes.size) {
                val s = planes[j] * bx + planes[j + 1] * by + planes[j + 2] * bz - planes[j + 3]
                if (s >= reach) { far = true; break }
                if (s > maxS) { maxS = s; face = j }
                j += 4
            }
            if (far) continue
            // Local contact normal (nx, ny, nz) and distance from the core.
            var nx: Float; var ny: Float; var nz: Float
            var dist: Float
            if (maxS <= 0f) {
                // Inside the core: out through the nearest face.
                nx = planes[face]; ny = planes[face + 1]; nz = planes[face + 2]
                dist = maxS
            } else {
                // Outside: the nearest point lies on a face that faces the probe.
                var bestD2 = Float.MAX_VALUE
                var qx = 0f; var qy = 0f; var qz = 0f
                j = 0
                while (j < planes.size) {
                    val pnx = planes[j]; val pny = planes[j + 1]; val pnz = planes[j + 2]
                    val s = pnx * bx + pny * by + pnz * bz - planes[j + 3]
                    if (s > 0f && s * s < bestD2) {
                        closestOnFace(hh, j / 4, bx, by, bz, pnx, pny, pnz, s)
                        val ex = bx - fqx; val ey = by - fqy; val ez = bz - fqz
                        val d2 = ex * ex + ey * ey + ez * ez
                        if (d2 < bestD2) { bestD2 = d2; qx = fqx; qy = fqy; qz = fqz }
                    }
                    j += 4
                }
                dist = sqrt(bestD2)
                if (dist >= reach) continue
                if (dist > 1e-5f) {
                    nx = (bx - qx) / dist; ny = (by - qy) / dist; nz = (bz - qz) / dist
                } else {
                    nx = planes[face]; ny = planes[face + 1]; nz = planes[face + 2]
                }
            }
            val depth = reach - dist
            if (depth > best) {
                best = depth
                // Normal to world: rotate by hl.q.
                tx = 2f * (hl.qy * nz - hl.qz * ny)
                ty = 2f * (hl.qz * nx - hl.qx * nz)
                tz = 2f * (hl.qx * ny - hl.qy * nx)
                cnx = nx + hl.qw * tx + (hl.qy * tz - hl.qz * ty)
                cny = ny + hl.qw * ty + (hl.qz * tx - hl.qx * tz)
                cnz = nz + hl.qw * tz + (hl.qx * ty - hl.qy * tx)
                cpx = wx0 - cnx * ra; cpy = wy0 - cny * ra; cpz = wz0 - cnz * ra
            }
        }
        cDepth = best
        return best
    }

    // Scratch result of [closestOnFace].
    private var fqx = 0f; private var fqy = 0f; private var fqz = 0f

    /** Nearest point of face [fi]'s polygon to the local point b (s = its height above the face plane). */
    private fun closestOnFace(h: Hull, fi: Int, bx: Float, by: Float, bz: Float, nx: Float, ny: Float, nz: Float, s: Float) {
        val v = h.polyVerts
        val start = h.polyStart[fi]; val end = h.polyStart[fi + 1]
        // Projection onto the plane; inside the polygon if it is on the same side of every edge.
        val px0 = bx - nx * s; val py0 = by - ny * s; val pz0 = bz - nz * s
        var pos = false; var neg = false
        var k = start
        while (k < end) {
            val a = k; val b = if (k + 3 < end) k + 3 else start
            val ex = v[b] - v[a]; val ey = v[b + 1] - v[a + 1]; val ez = v[b + 2] - v[a + 2]
            val rx = px0 - v[a]; val ry = py0 - v[a + 1]; val rz = pz0 - v[a + 2]
            // (e × r) · n has the same sign for every edge when the point is inside (either winding).
            val c = (ey * rz - ez * ry) * nx + (ez * rx - ex * rz) * ny + (ex * ry - ey * rx) * nz
            if (c > 0f) pos = true else if (c < 0f) neg = true
            k += 3
        }
        if (!(pos && neg)) { fqx = px0; fqy = py0; fqz = pz0; return }
        var bestD2 = Float.MAX_VALUE
        k = start
        while (k < end) {
            val a = k; val b = if (k + 3 < end) k + 3 else start
            val ex = v[b] - v[a]; val ey = v[b + 1] - v[a + 1]; val ez = v[b + 2] - v[a + 2]
            val el2 = ex * ex + ey * ey + ez * ez
            var u = ((bx - v[a]) * ex + (by - v[a + 1]) * ey + (bz - v[a + 2]) * ez) / el2
            u = u.coerceIn(0f, 1f)
            val cx = v[a] + ex * u; val cy = v[a + 1] + ey * u; val cz = v[a + 2] + ez * u
            val d2 = (bx - cx) * (bx - cx) + (by - cy) * (by - cy) + (bz - cz) * (bz - cz)
            if (d2 < bestD2) { bestD2 = d2; fqx = cx; fqy = cy; fqz = cz }
            k += 3
        }
    }
    /** How deep the two dice's real (rounded convex) shapes overlap, 0 if they don't. */
    fun penetration(other: DiceSimulation): Float {
        val dx = other.px - px; val dy = other.py - py; val dz = other.pz - pz
        val reach = shape.boundRadius + other.shape.boundRadius
        if (dx * dx + dy * dy + dz * dz >= reach * reach) return 0f
        return max(deepest(this, other), deepest(other, this))
    }

    /**
     * Contact between this die and [other] using their real shapes: separates them and applies a
     * bounce and friction impulse at the contact point. A die that is not rolling (settling or
     * resting) is not moved by the contact: it acts as a fixed obstacle.
     * @return the approach speed, or -1 if the dice did not touch.
     */
    fun collide(other: DiceSimulation): Float {
        val aRoll = phase == Phase.ROLLING
        val bRoll = other.phase == Phase.ROLLING
        if (!aRoll && !bRoll) return -1f
        val dx = other.px - px; val dy = other.py - py; val dz = other.pz - pz
        val reach = shape.boundRadius + other.shape.boundRadius
        if (dx * dx + dy * dy + dz * dz >= reach * reach) return -1f

        // The deeper of "this die's probes inside the other" and the reverse.
        val d1 = deepest(this, other)
        val n1x = cnx; val n1y = cny; val n1z = cnz; val p1x = cpx; val p1y = cpy; val p1z = cpz
        val d2 = deepest(other, this)
        if (d1 <= 0f && d2 <= 0f) return -1f
        // p: the die pushed along +n; h: the die whose face gave the normal.
        val p: DiceSimulation; val h: DiceSimulation; val depth: Float
        var nx: Float; var ny: Float; var nz: Float; val cx: Float; val cy: Float; val cz: Float
        if (d1 >= d2) {
            p = this; h = other; depth = d1; nx = n1x; ny = n1y; nz = n1z; cx = p1x; cy = p1y; cz = p1z
        } else {
            p = other; h = this; depth = d2; nx = cnx; ny = cny; nz = cnz; cx = cpx; cy = cpy; cz = cpz
        }
        if (depth > DEEP_CONTACT) {
            // Deep overlap: the nearest face is no longer a reliable direction, so push apart
            // along the line between the centers (stable, it doesn't flip from step to step).
            var lx = p.px - h.px; var ly = p.py - h.py; var lz = p.pz - h.pz
            val l = sqrt(lx * lx + ly * ly + lz * lz)
            if (l > 1e-4f) { lx /= l; ly /= l; lz /= l } else { lx = 1f; ly = 0f; lz = 0f }
            nx = lx; ny = ly; nz = lz
        }
        val pRoll = p.phase == Phase.ROLLING
        val hRoll = h.phase == Phase.ROLLING
        val imP = if (pRoll) INV_MASS else 0f
        val imH = if (hRoll) INV_MASS else 0f
        val iiP = if (pRoll) p.shape.invInertia else 0f
        val iiH = if (hRoll) h.shape.invInertia else 0f

        // Soft positional correction: most of the overlap, minus a small slop that keeps contacts stable.
        // A die that has stopped rolling gives way a little along the floor (it never turns, so its
        // number stays), so a die wedged between two others can push them apart and reach the floor.
        if (depth > CONTACT_SLOP) {
            val cp = if (pRoll) 1f else GIVE_WAY
            val ch = if (hRoll) 1f else GIVE_WAY
            val corr = min((depth - CONTACT_SLOP) * 0.8f, MAX_CORRECTION) / (cp + ch)
            if (pRoll) { p.px += nx * corr; p.py += ny * corr; p.pz += nz * corr }
            else p.shiftAlongFloor(nx * corr * cp, nz * corr * cp)
            if (hRoll) { h.px -= nx * corr; h.py -= ny * corr; h.pz -= nz * corr }
            else h.shiftAlongFloor(-nx * corr * ch, -nz * corr * ch)
        }

        val rpx = cx - p.px; val rpy = cy - p.py; val rpz = cz - p.pz
        val rhx = cx - h.px; val rhy = cy - h.py; val rhz = cz - h.pz
        var vrx = p.vx + (p.wy * rpz - p.wz * rpy) - h.vx - (h.wy * rhz - h.wz * rhy)
        var vry = p.vy + (p.wz * rpx - p.wx * rpz) - h.vy - (h.wz * rhx - h.wx * rhz)
        var vrz = p.vz + (p.wx * rpy - p.wy * rpx) - h.vz - (h.wx * rhy - h.wy * rhx)
        val vn = vrx * nx + vry * ny + vrz * nz
        if (vn >= 0f) return 0f

        // Normal impulse.
        val apx = rpy * nz - rpz * ny; val apy = rpz * nx - rpx * nz; val apz = rpx * ny - rpy * nx
        val ahx = rhy * nz - rhz * ny; val ahy = rhz * nx - rhx * nz; val ahz = rhx * ny - rhy * nx
        val kn = imP + imH + iiP * (apx * apx + apy * apy + apz * apz) + iiH * (ahx * ahx + ahy * ahy + ahz * ahz)
        val e = if (vn < -1f && depth <= DEEP_CONTACT) DICE_RESTITUTION else 0f
        val jn = -(1f + e) * vn / kn
        p.vx += nx * jn * imP; p.vy += ny * jn * imP; p.vz += nz * jn * imP
        p.wx += apx * jn * iiP; p.wy += apy * jn * iiP; p.wz += apz * jn * iiP
        h.vx -= nx * jn * imH; h.vy -= ny * jn * imH; h.vz -= nz * jn * imH
        h.wx -= ahx * jn * iiH; h.wy -= ahy * jn * iiH; h.wz -= ahz * jn * iiH

        // Friction between the dice.
        vrx = p.vx + (p.wy * rpz - p.wz * rpy) - h.vx - (h.wy * rhz - h.wz * rhy)
        vry = p.vy + (p.wz * rpx - p.wx * rpz) - h.vy - (h.wz * rhx - h.wx * rhz)
        vrz = p.vz + (p.wx * rpy - p.wy * rpx) - h.vz - (h.wx * rhy - h.wy * rhx)
        val vdn = vrx * nx + vry * ny + vrz * nz
        val vtx = vrx - nx * vdn; val vty = vry - ny * vdn; val vtz = vrz - nz * vdn
        val vtl = sqrt(vtx * vtx + vty * vty + vtz * vtz)
        if (vtl > 1e-4f) {
            val ttx = vtx / vtl; val tty = vty / vtl; val ttz = vtz / vtl
            val bpx = rpy * ttz - rpz * tty; val bpy = rpz * ttx - rpx * ttz; val bpz = rpx * tty - rpy * ttx
            val bhx = rhy * ttz - rhz * tty; val bhy = rhz * ttx - rhx * ttz; val bhz = rhx * tty - rhy * ttx
            val kt = imP + imH + iiP * (bpx * bpx + bpy * bpy + bpz * bpz) + iiH * (bhx * bhx + bhy * bhy + bhz * bhz)
            val jt = min(vtl / kt, DICE_FRICTION * jn)
            p.vx -= ttx * jt * imP; p.vy -= tty * jt * imP; p.vz -= ttz * jt * imP
            p.wx -= bpx * jt * iiP; p.wy -= bpy * jt * iiP; p.wz -= bpz * jt * iiP
            h.vx += ttx * jt * imH; h.vy += tty * jt * imH; h.vz += ttz * jt * imH
            h.wx += bhx * jt * iiH; h.wy += bhy * jt * iiH; h.wz += bhz * jt * iiH
        }
        return -vn
    }

    /**
     * Slowly moves two dice that are not rolling (settling or lying) apart along the floor if their
     * shapes overlap, a few millimetres per step, so the motion stays smooth. A settling die's whole
     * glide is shifted, so it keeps lying flat and ends at the moved point.
     */
    fun separate(other: DiceSimulation) {
        if (phase == Phase.ROLLING || other.phase == Phase.ROLLING) return
        val dx = other.px - px; val dz = other.pz - pz
        val reach = shape.boundRadius + other.shape.boundRadius
        if (dx * dx + (other.py - py) * (other.py - py) + dz * dz >= reach * reach) return
        val depth = max(deepest(this, other), deepest(other, this))
        if (depth <= CONTACT_SLOP) return
        var hx = -dx; var hz = -dz
        val l = sqrt(hx * hx + hz * hz)
        if (l < 1e-4f) { hx = 1f; hz = 0f } else { hx /= l; hz /= l }
        // A die that is tipping flat is pushed off what it touches about as fast as it sinks in;
        // two lying dice drift apart slowly, sharing the move.
        val aSettles = phase == Phase.SETTLING
        val bSettles = other.phase == Phase.SETTLING
        val amount = min(depth - CONTACT_SLOP, if (aSettles || bSettles) SETTLE_PUSH else SEPARATE_STEP)
        // The lying die gives way a little too, so a die squeezed between two others makes room.
        val sa = if (aSettles == bSettles) 0.5f else if (aSettles) 0.7f else 0.3f
        if (sa > 0f) shiftAlongFloor(hx * amount * sa, hz * amount * sa)
        if (sa < 1f) other.shiftAlongFloor(-hx * amount * (1f - sa), -hz * amount * (1f - sa))
    }


    private fun shiftAlongFloor(sx: Float, sz: Float) {
        if (phase == Phase.SETTLING) {
            val t = keepInsideWalls(Vec3(settleToXZ.x + sx, 0f, settleToXZ.z + sz), restHeight(settleTo) - shape.restSink, settleTo)
            val mx = t.x - settleToXZ.x; val mz = t.z - settleToXZ.z
            settleToXZ = t
            settleFromXZ = Vec3(settleFromXZ.x + mx, 0f, settleFromXZ.z + mz)
            px += mx; pz += mz
        } else {
            val t = keepInsideWalls(Vec3(px + sx, 0f, pz + sz), py, orientation)
            px = t.x; pz = t.z
        }
    }

    /**
     * Whether this die, lying flat at its rest point, would cut into a neighbour that is not rolling
     * (a settling neighbour is checked where it will lie). With [fixTarget] the rest point is moved
     * away from such neighbours until it is clear (used only when time forces the settle).
     */
    private fun flatOverlaps(fixTarget: Boolean): Boolean {
        if (neighbors.size < 2) return false
        val keepQ = orientation; val kx = px; val ky = py; val kz = pz
        orientation = settleTo
        py = restHeight(settleTo) - shape.restSink
        var hit = false
        for (iter in 0 until if (fixTarget) 24 else 1) {
            px = settleToXZ.x; pz = settleToXZ.z
            var mx = 0f; var mz = 0f
            var clear = true
            for (o in neighbors) {
                if (o === this || o.phase == Phase.ROLLING) continue
                val depth = o.atRestPose { 
                    val dx = o.px - px; val dz = o.pz - pz
                    val reach = shape.boundRadius + o.shape.boundRadius
                    if (dx * dx + dz * dz >= reach * reach) 0f else max(deepest(this, o), deepest(o, this))
                }
                if (depth <= FLAT_TOLERANCE) continue
                hit = true; clear = false
                if (!fixTarget) break
                // Step away from the neighbour's center along the floor.
                val (ox, oz) = o.restXZ()
                var hx = px - ox; var hz = pz - oz
                val l = sqrt(hx * hx + hz * hz)
                if (l < 1e-4f) { hx = 1f; hz = 0f } else { hx /= l; hz /= l }
                val stepLen = max(depth, 0.03f)
                mx += hx * stepLen; mz += hz * stepLen
            }
            if (clear || !fixTarget) break
            settleToXZ = keepInsideWalls(Vec3(settleToXZ.x + mx, 0f, settleToXZ.z + mz), py, settleTo)
        }
        orientation = keepQ; px = kx; py = ky; pz = kz
        return hit
    }

    /** Where a non-rolling die ends up on the floor. */
    private fun restXZ(): Pair<Float, Float> =
        if (phase == Phase.SETTLING) settleToXZ.x to settleToXZ.z else px to pz

    /** Runs [block] with this die put in its final resting pose (if it is settling), then restores it. */
    private inline fun atRestPose(block: () -> Float): Float {
        if (phase != Phase.SETTLING) return block()
        val q = orientation; val x = px; val y = py; val z = pz
        orientation = settleTo; px = settleToXZ.x; pz = settleToXZ.z; py = shape.inRadius
        val r = block()
        orientation = q; px = x; py = y; pz = z
        return r
    }
    /** Switch the die: the new one lies in the center showing [face] (or 1 if there is no such number). */
    fun setShape(newShape: DieShape, face: Int) {
        shape = newShape
        placeResting(if (face in 1..newShape.sides) face else 1)
    }

    /** Place the die at rest at (x, z) so that it shows [face]. */
    fun placeResting(face: Int, x: Float = 0f, z: Float = 0f, yaw: Float = random.nextFloat() * 6.2831855f) {
        val s = shape
        val n = s.face(face).normal
        val q = Quat.fromAxisAngle(Vec3.UP, yaw) * Quat.fromTo(n, if (s.resultDown) DOWN else Vec3.UP)
        orientation = q
        position = Vec3(x, restHeight(q) - s.restSink, z)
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
        hasHome = false; wantFace = 0; dropping = false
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

    /**
     * Drops the die in from height [y] above (x, z), turning a little: it falls through the top wall
     * of the view (it comes from under the screen's top block) and lands by physics. Results of such a
     * fall are not a throw: the scene ignores them.
     */
    fun dropIn(x: Float, y: Float, z: Float) {
        val axis = Vec3(randRange(-1f, 1f), randRange(-1f, 1f), randRange(-1f, 1f)).normalized()
            .let { if (it.lengthSq() < 0.5f) Vec3(1f, 0f, 0f) else it }
        orientation = Quat.fromAxisAngle(axis, randRange(0f, 6.2831855f))
        position = Vec3(x, y, z)
        velocity = Vec3(0f, -DROP_SPEED, 0f)
        angularVelocity = axis * randRange(4f, 8f)
        rollTime = 0f; restTime = 0f; accumulator = 0f; lastImpactTime = -1f
        dropping = true
        phase = Phase.ROLLING
    }

    /**
     * Glides the resting (or settling) die to (x, z) over [duration] s. With a [face] it turns over to
     * show that face on the way, with a small hop; otherwise it keeps lying as it is.
     */
    fun glideTo(x: Float, z: Float, face: Int, duration: Float) {
        if (phase == Phase.ROLLING) return
        val s = shape
        val o = orientation
        val turn = face in 1..s.sides && face != shownFace
        settleTo = if (turn) {
            val n = o.rotate(s.face(face).normal)
            (Quat.fromTo(n, if (s.resultDown) DOWN else Vec3.UP) * o).normalized()
        } else if (phase == Phase.SETTLING) settleTo else o
        settleFrom = o
        settleFromXZ = Vec3(px, 0f, pz)
        settleToXZ = Vec3(x, 0f, z)
        settleLift = max(0f, py - restHeight(o))
        settleHop = if (turn) TURN_HOP else 0f
        settleVX = 0f; settleVZ = 0f
        settleDuration = duration
        settleResult = s.resultFace(settleTo).value
        settleT = 0f
        phase = Phase.SETTLING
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
            dropping = false
        }
        val w = wallData
        if (sweeping) {
            // The palm speeds up to a brisk sweep. Its contact is solved in its own frame (it moves at
            // −palmV), so it carries the die along; the palm is smooth, so the floor's grip tips it over.
            // A flick: the palm strikes fast and then eases off, so the dice fly on ahead of it and
            // tumble; it keeps following slowly to push any that stop short.
            palmT += h
            palmV = palmPower * (if (palmT < PALM_STRIKE) min(PALM_START + PALM_ACCEL * palmT, PALM_SPEED)
            else max(PALM_SPEED - PALM_DECEL * (palmT - PALM_STRIKE), PALM_MIN))
            palmX += palmUx * palmV * h; palmZ += palmUz * palmV * h
            // The palm leans back, like a hand swiping low over the table: it hits the dice from the
            // side and below, so they jump, turn over and fly off.
            val nx = palmUx * palmNx
            val nz = palmUz * palmNx
            val ux = palmUx * palmV
            val uz = palmUz * palmV
            vx -= ux; vz -= uz
            impact = max(impact, resolvePlane(nx, palmNy, nz, nx * palmX + nz * palmZ, PALM_RESTITUTION, PALM_FRICTION))
            vx += ux; vz += uz
        } else if (w.isNotEmpty()) {
            // The last wall is the top of the view, which a die falling in passes through.
            val end = if (dropping) w.size - 4 else w.size
            var i = 0
            while (i < end) {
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

        if (sweeping) return
        val speed = sqrt(vx * vx + vy * vy + vz * vz)
        val spin = sqrt(wx * wx + wy * wy + wz * wz)
        // At rest on the floor, or lying still on top of other dice.
        restTime = if (speed < 0.3f && spin < 1.0f && (contact || py < 2f * shape.boundRadius + 0.5f)) restTime + h else 0f
        if (rollTime >= FORCE_SETTLE_AT) {
            // Time is up: settle now; if tipping flat would cut into a neighbour, the rest point moves apart a little.
            planSettle()
            flatOverlaps(fixTarget = true)
            beginSettle(MAX_ROLL_TIME - rollTime - 0.01f)
        } else if (restTime > 0.05f) {
            // Tip flat only where it doesn't cut into a resting neighbour; otherwise keep simulating.
            planSettle()
            if (!flatOverlaps(fixTarget = false)) beginSettle(SETTLE_DURATION)
            else if (py > restHeight(orientation) + LIFTED && neighbors.none { it !== this && it.phase == Phase.ROLLING && penetration(it) > 0f }) {
                // Lying on top of dice that have stopped: glide down beside them.
                flatOverlaps(fixTarget = true)
                beginSettle(min(LIFTED_SETTLE, MAX_ROLL_TIME - rollTime - 0.01f))
            }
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
    private fun resolvePlane(nx: Float, ny: Float, nz: Float, offset: Float, restitution: Float, friction: Float = FRICTION): Float {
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
                val jt = min(vtl / kt, friction * jn)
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

    /**
     * Where and how the die will lie: tipped onto the nearest face, in place. It only keeps a little
     * of its own sliding (no moving towards the centre), and is shifted just enough to stay inside the walls.
     */
    private fun planSettle() {
        val o = orientation
        val s = shape
        val best = s.resultFace(o)
        val worldNormal = o.rotate(best.normal)
        settleResult = best.value
        settleTo = (Quat.fromTo(worldNormal, if (s.resultDown) DOWN else Vec3.UP) * o).normalized()
        val carry = SETTLE_DURATION / 3f
        var cx = vx * carry; var cz = vz * carry
        val cl = sqrt(cx * cx + cz * cz)
        if (cl > MAX_CARRY) { cx *= MAX_CARRY / cl; cz *= MAX_CARRY / cl }
        settleToXZ = keepInsideWalls(Vec3(px + cx, 0f, pz + cz), restHeight(settleTo) - s.restSink, settleTo)
    }

    private fun beginSettle(duration: Float) {
        settleFrom = orientation
        settleFromXZ = Vec3(px, 0f, pz)
        settleLift = max(0f, py - restHeight(orientation))
        settleDuration = duration.coerceAtLeast(0.12f)
        // Start gliding with the die's own speed, but not so fast that it would overshoot the rest point.
        val gx = settleToXZ.x - px; val gz = settleToXZ.z - pz
        val vMax = 2f * sqrt(gx * gx + gz * gz) / settleDuration
        val v = sqrt(vx * vx + vz * vz)
        val k = if (v > vMax && v > 1e-4f) vMax / v else 1f
        settleVX = vx * k; settleVZ = vz * k
        settleHop = 0f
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
        // Cubic Hermite from the current position and floor velocity to the rest point at zero speed,
        // so the die glides on instead of changing its speed abruptly.
        val s = settleT; val s2 = s * s; val s3 = s2 * s
        val h01 = 3f * s2 - 2f * s3
        val h10 = (s3 - 2f * s2 + s) * settleDuration
        px = f.x + (t.x - f.x) * h01 + settleVX * h10
        pz = f.z + (t.z - f.z) * h01 + settleVZ * h10
        // A die lying on another one first glides off it, then comes down (not straight through it).
        py = restHeight(q) - shape.restSink * e + settleLift * (1f - h01 * h01 * h01 * h01) +
            settleHop * kotlin.math.sin(Math.PI.toFloat() * s)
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
     * Shifts the rest point (x, z) horizontally just enough that the die lying with orientation [q]
     * stays inside all [walls] (its real shape is checked, so a die that is inside isn't moved).
     */
    private fun keepInsideWalls(xz: Vec3, restY: Float, q: Quat): Vec3 {
        // Without frustum walls the area is the box ±boundsX, ±boundsZ (as in the rolling step).
        val ws = walls.ifEmpty {
            listOf(
                Plane(Vec3(-1f, 0f, 0f), -boundsX), Plane(Vec3(1f, 0f, 0f), -boundsX),
                Plane(Vec3(0f, 0f, -1f), -boundsZ), Plane(Vec3(0f, 0f, 1f), -boundsZ),
            )
        }
        var x = xz.x
        var z = xz.z
        val cc = shape.core
        repeat(3) {
            for (w in ws) {
                val n = w.normal
                val hn2 = n.x * n.x + n.z * n.z
                if (hn2 < 1e-6f) continue
                var minD = Float.MAX_VALUE
                var i = 0
                while (i < cc.size) {
                    val c = q.rotate(Vec3(cc[i], cc[i + 1], cc[i + 2]))
                    i += 3
                    minD = min(minD, n.x * (x + c.x) + n.y * (restY + c.y) + n.z * (z + c.z))
                }
                val deficit = w.offset + shape.radius - minD
                if (deficit > 0f) {
                    x += n.x / hn2 * deficit
                    z += n.z / hn2 * deficit
                }
            }
        }
        return Vec3(x, 0f, z)
    }

    /** Advances the die by one fixed physics step [h] (the scene steps all dice together). */
    fun step(h: Float) {
        when (phase) {
            Phase.IDLE -> return
            Phase.ROLLING -> substep(h)
            Phase.SETTLING -> updateSettle(h)
        }
    }
    private fun randRange(a: Float, b: Float) = a + random.nextFloat() * (b - a)

    companion object {
        const val HALF = 0.5f
        /** Edge rounding radius of the D6 for physics (its collision probes need this much rounding). */
        const val RADIUS = 0.09f
        /** Edge rounding radius of the D6 as drawn: the same as the D8's, so the dice look of one set. */
        const val DRAWN_RADIUS = 0.065f
        private const val SQRT2 = 1.4142135f
        /** Hits weaker than this (normal speed) are not reported to the listener. */
        const val MIN_IMPACT = 1.2f
        /**
         * The sweeping palm (units/s): speed when it touches the first die, acceleration to its top
         * speed during the strike (s), then easing off to a slow follow.
         */
        private const val PALM_START = 14f
        private const val PALM_ACCEL = 140f
        private const val PALM_SPEED = 22f
        private const val PALM_STRIKE = 0.07f
        private const val PALM_DECEL = 34f
        private const val PALM_MIN = 6f
        private const val PALM_RESTITUTION = 0.5f
        private const val PALM_FRICTION = 0.55f
        /** The palm's face: its normal, leaning about 26° up from the floor (each die a little more or less). */
        private const val PALM_NX = 0.899f
        private const val PALM_NY = 0.438f
        private const val PALM_LEAN = 0.45f
        private const val PALM_LEAN_SPREAD = 0.14f
        /** How far askew (radians) and how much harder or softer a die can be hit. */
        private const val PALM_YAW = 0.38f
        private const val PALM_POWER_SPREAD = 0.18f

        const val GRAVITY = 30f
        const val RESTITUTION = 0.35f
        const val WALL_RESTITUTION = 0.5f
        const val DICE_RESTITUTION = 0.4f
        const val DICE_FRICTION = 0.3f
        /** Overlap left to contacts between dice (keeps resting contacts from jittering). */
        private const val CONTACT_SLOP = 0.004f
        /** Deeper than this the contact normal comes from the centers' line. */
        private const val DEEP_CONTACT = 0.1f
        /** Largest positional correction of one contact pass (smooths out deep overlaps). */
        private const val MAX_CORRECTION = 0.01f
        /** A die this high above the floor is lying on other dice. */
        private const val LIFTED = 0.05f
        /** How long a die lying on others takes to glide down beside them, s. */
        private const val LIFTED_SETTLE = 0.45f
        /** Share of a contact's push taken by a die that is no longer rolling (along the floor only). */
        private const val GIVE_WAY = 0.35f
        /** How far a die tipping flat can be pushed off a neighbour per step at most. */
        private const val SETTLE_PUSH = 0.02f
        /** How far two lying dice are moved apart per step at most. */
        private const val SEPARATE_STEP = 0.01f
        /** A die may tip flat while touching a neighbour this deep at most. */
        private const val FLAT_TOLERANCE = 0.02f
        /** Longest slide a settling die keeps from its own motion. */
        private const val MAX_CARRY = 0.3f
        const val FRICTION = 0.45f
        const val AIR_ANGULAR_DAMPING = 0.15f
        const val ROLLING_ANGULAR_DAMPING = 3.0f
        const val ROLLING_LINEAR_DAMPING = 2.0f

        /** Maximum duration of one spin, s. */
        const val MAX_ROLL_TIME = 2.0f
        const val SETTLE_DURATION = 0.3f
        /** Downward speed a die falling in starts with. */
        private const val DROP_SPEED = 2f
        /** Hop of a die turning over to another face. */
        private const val TURN_HOP = 0.45f
        const val FORCE_SETTLE_AT = MAX_ROLL_TIME - 0.32f

        const val SUBSTEP = 1f / 600f
        private const val INV_MASS = 1f
        private val DOWN = Vec3(0f, -1f, 0f)

        /**
         * Collision data of a shape's core polyhedron: probes (vertices and edge midpoints), face
         * planes (n, d) and face polygons ([polyStart] indexes [polyVerts], xyz triples).
         */
        private class Hull(val probes: FloatArray, val planes: FloatArray, val polyStart: IntArray, val polyVerts: FloatArray)

        private val hulls = HashMap<DieType, Hull>()

        private fun hullOf(s: DieShape): Hull = synchronized(hulls) {
            hulls.getOrPut(s.type) {
                // The core is the outer polyhedron scaled in so that its faces are [radius] deeper.
                val k = 1f - s.radius / s.inRadius
                val probes = ArrayList<Float>()
                for (v in s.core) probes += v
                val mids = ArrayList<Vec3>()
                for (f in s.faces) for (j in f.polygon.indices) {
                    val m = (f.polygon[j] + f.polygon[(j + 1) % f.polygon.size]) * (0.5f * k)
                    if (mids.none { (it - m).length() < 1e-4f }) mids += m
                }
                for (m in mids) { probes += m.x; probes += m.y; probes += m.z }
                val planes = FloatArray(s.faces.size * 4)
                val starts = IntArray(s.faces.size + 1)
                val verts = ArrayList<Float>()
                s.faces.forEachIndexed { fi, f ->
                    planes[fi * 4] = f.normal.x; planes[fi * 4 + 1] = f.normal.y; planes[fi * 4 + 2] = f.normal.z
                    planes[fi * 4 + 3] = (f.normal dot f.center) * k
                    starts[fi] = verts.size
                    for (p in f.polygon) { verts += p.x * k; verts += p.y * k; verts += p.z * k }
                }
                starts[s.faces.size] = verts.size
                Hull(probes.toFloatArray(), planes, starts, verts.toFloatArray())
            }
        }    }
}
