package com.rollthedice.render

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import com.rollthedice.engine.DiceScene
import com.rollthedice.engine.DiceSimulation
import com.rollthedice.engine.DieShapes
import com.rollthedice.engine.DieType
import com.rollthedice.engine.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Scene colors from the selected theme (ARGB). */
data class DiceSceneColors(
    val background: Int,
    val body: Int,
    val pip: Int,
    val shadow: Int,
    val shadowAlpha: Float,
    /** A light theme: its warm to turquoise and light grey dice get white pips (see [pipColorFor]). */
    val lightTheme: Boolean = false,
)

/**
 * The pips or numbers on a die of [body] color: dark or light, whichever stands out more (equal at
 * a luminance of about 0.18), in the die's own hue. On a [lightTheme] the dice from red to turquoise
 * and the light greys get white ones (not white dice themselves).
 */
fun pipColorFor(body: Int, lightTheme: Boolean): Int {
    fun ch(shift: Int) = ((body shr shift) and 0xFF) / 255f
    val r = ch(16); val g = ch(8); val b = ch(0)
    fun lin(v: Float): Float = if (v <= 0.04045f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    val lum = 0.2126f * lin(r) + 0.7152f * lin(g) + 0.0722f * lin(b)
    val max = maxOf(r, g, b)
    val d = max - minOf(r, g, b)
    val grey = max == 0f || d / max < 0.12f
    val hue = if (grey) 0f else when (max) {
        r -> 60f * (((g - b) / d) % 6f)
        g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val warmToTurquoise = !grey && (hue <= 190f || hue >= 340f)
    val whiteOnLight = lightTheme && lum < 0.85f && (warmToTurquoise || (grey && lum > 0.25f))
    val (to, k) = when {
        whiteOnLight -> 1f to 0.96f
        lum > 0.18f -> 0f to 0.8f
        else -> 1f to 0.88f
    }
    fun mix(v: Float) = ((v + (to - v) * k) * 255f).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (mix(r) shl 16) or (mix(g) shl 8) or mix(b)
}

/**
 * OpenGL ES 2.0 renderer: a rounded die with lighting (diffuse + specular + sky/ground)
 * and a soft shadow on an invisible floor. All physics runs on the GL thread.
 */
class DiceRenderer(
    private val scene: DiceScene,
    private val onAnimatingChanged: (Boolean) -> Unit,
) : GLSurfaceView.Renderer {

    /** Mesh, face labels and texture of one die type (shared by all dice of that type). */
    private class DieGfx(val mesh: DieMesh, val labels: List<List<FaceLabel>>) {
        var texture = 0
        var dirty = true
        /** Textures of dice of this type in a color of their own (a set's die colors), by body color. */
        val tinted = HashMap<Int, Int>()
        var tintsDirty = false
    }

    /** Body colors of the dice on the table, in throw order (0: the theme's die color). */
    private var tints: List<Int> = emptyList()

    private val gfx = HashMap<DieType, DieGfx>()
    private fun gfxFor(type: DieType): DieGfx = gfx.getOrPut(type) {
        if (type == DieType.D6) DieGfx(RoundedCubeMesh(DiceSimulation.HALF, DiceSimulation.DRAWN_RADIUS), emptyList())
        else PolyMesh(DieShapes.get(type)).let { DieGfx(it, it.labels) }
    }

    /** Screen scale of the dice: smaller when several are thrown together. */
    private var zoom = 1f
    private var needsLayout = true
    private var pendingFaces: List<Int>? = null
    private val quad = ByteBuffer.allocateDirect(4 * 2 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    private var diceProgram = 0
    private var shadowProgram = 0
    private var colors: DiceSceneColors? = null
    private var digits = false

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val viewProj = FloatArray(16)
    private val invViewProj = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private var eye = Vec3(0f, 8f, 7f)
    /** The drawing area: the surface minus [topInset] pixels at the top, which the screen covers. */
    private var viewW = 1
    private var viewH = 1
    private var surfaceW = 1
    private var surfaceH = 1
    /** Pixels at the top covered by the screen now (between two values while the area changes). */
    private var topInset = 0f

    /**
     * A change of the dice on the table in place ([morph]): the camera moves from one zoom and area
     * to the other in [MORPH_MS] while the dice glide, fall in and fade out.
     */
    private var morphing = false
    private var morphStart = 0L
    private var zoomFrom = 1f; private var zoomTo = 1f
    private var insetFrom = 0f; private var insetTo = 0f
    /** Dice taken off the table, fading out where they lie. */
    private class Fade(val sim: DiceSimulation, val start: Long)
    private val fading = ArrayList<Fade>()

    private var dMVP = 0; private var dModel = 0; private var dLight = 0; private var dEye = 0; private var dTex = 0; private var dAlpha = 0
    private var dPos = 0; private var dNormal = 0; private var dUV = 0
    private var sVP = 0; private var sCenter = 0; private var sSize = 0; private var sRot = 0
    private var sSharp = 0; private var sColor = 0; private var sCorner = 0; private var sRound = 0

    private var lastFrameNs = 0L
    private var animating = false

    private val light = Vec3(-0.35f, 0.85f, 0.4f).normalized()

    /** Replace the dice; each rests showing [faces]. Call on the GL thread. */
    fun setDice(types: List<DieType>, faces: List<Int>?) {
        // Free the meshes and textures of die types no longer on the table.
        val iter = gfx.entries.iterator()
        while (iter.hasNext()) {
            val (type, g) = iter.next()
            if (type in types) continue
            if (g.texture != 0) GLES20.glDeleteTextures(1, intArrayOf(g.texture), 0)
            g.tinted.values.forEach { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
            iter.remove()
        }
        types.distinct().forEach { gfxFor(it) }
        zoom = DiceScene.zoomFor(types.size)
        zoomTo = zoom
        morphing = false
        fading.clear()
        scene.setDice(types, faces)
        applyTints()
        pendingFaces = faces
        // The floor area depends on the zoom, so the dice are laid out once the camera is set.
        if (viewW > 1) { updateCamera(); scene.layout(faces); needsLayout = false } else needsLayout = true
        lastFrameNs = 0L
    }

    fun setColors(c: DiceSceneColors, digitFaces: Boolean) {
        if (c != colors || digitFaces != digits) {
            colors = c; digits = digitFaces
            gfx.values.forEach { it.dirty = true; it.tintsDirty = true }
        }
    }

    /** Body colors of the dice in throw order (0 or missing: the theme's die color). Call on the GL thread. */
    fun setTints(list: List<Int>) {
        if (list == tints) return
        tints = list
        applyTints()
        gfxStale = true
        setAnimating(true)
    }

    private fun applyTints() {
        scene.bodies.forEachIndexed { i, b -> b.tint = tints.getOrElse(i) { 0 } }
    }

    /** Makes the textures of dice in a color of their own that are drawn now. */
    private fun ensureTints(c: DiceSceneColors) {
        for (g in gfx.values) if (g.tintsDirty) {
            g.tinted.values.forEach { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
            g.tinted.clear()
            g.tintsDirty = false
        }
        fun need(sim: DiceSimulation) {
            val tint = sim.tint
            if (tint == 0) return
            val g = gfx[sim.shape.type] ?: return
            if (tint in g.tinted) return
            g.tinted[tint] = makeTexture(sim.shape.type, g, tint, pipColorFor(tint, c.lightTheme), 0)
        }
        scene.bodies.forEach(::need)
        scene.swept.forEach(::need)
        fading.forEach { need(it.sim) }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        diceProgram = GlUtils.program(DICE_VS, DICE_FS)
        shadowProgram = GlUtils.program(SHADOW_VS, SHADOW_FS)
        // Look up uniform/attribute locations once, not every frame.
        diceProgram.let { p ->
            dMVP = GLES20.glGetUniformLocation(p, "uMVP")
            dModel = GLES20.glGetUniformLocation(p, "uModel")
            dLight = GLES20.glGetUniformLocation(p, "uLight")
            dEye = GLES20.glGetUniformLocation(p, "uEye")
            dTex = GLES20.glGetUniformLocation(p, "uTex")
            dAlpha = GLES20.glGetUniformLocation(p, "uAlpha")
            dPos = GLES20.glGetAttribLocation(p, "aPos")
            dNormal = GLES20.glGetAttribLocation(p, "aNormal")
            dUV = GLES20.glGetAttribLocation(p, "aUV")
        }
        shadowProgram.let { p ->
            sVP = GLES20.glGetUniformLocation(p, "uVP")
            sCenter = GLES20.glGetUniformLocation(p, "uCenter")
            sSize = GLES20.glGetUniformLocation(p, "uSize")
            sRot = GLES20.glGetUniformLocation(p, "uRot")
            sSharp = GLES20.glGetUniformLocation(p, "uSharp")
            sRound = GLES20.glGetUniformLocation(p, "uRound")
            sColor = GLES20.glGetUniformLocation(p, "uColor")
            sCorner = GLES20.glGetAttribLocation(p, "aCorner")
        }
        // A new EGL context: textures have to be created again.
        gfx.values.forEach { it.texture = 0; it.dirty = true; it.tinted.clear() }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        lastFrameNs = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        surfaceW = max(1, width); surfaceH = max(1, height)
        applyViewport()
    }

    /** Pixels at the top of the surface covered by the screen; the dice stay below them. Call on the GL thread. */
    fun setTopInset(px: Int) {
        if (px.toFloat() == topInset && !morphing) return
        topInset = px.toFloat()
        insetTo = topInset
        if (morphing) { morphing = false; zoom = zoomTo }
        if (surfaceW > 1) applyViewport()
    }

    /**
     * Changes the dice to [types] in place, the screen covering [inset] pixels at the top: the camera
     * moves smoothly to the new zoom and area, dice that stay glide to their new places, new ones fall
     * in from under the screen's block and dice taken away fade out. Resting dice then turn to show
     * [faces] where given. With [sweep] the dice taken away are swept off to the left instead of fading.
     * When only the area grows (the dice stay the same), the dice are left where they lie.
     * Call on the GL thread.
     */
    fun morph(types: List<DieType>, inset: Int, faces: List<Int>?, sweep: Boolean = false, gather: Boolean = false) {
        if (viewW <= 1 || needsLayout) {
            // Nothing is drawn yet: just set the dice up.
            topInset = inset.toFloat(); insetTo = topInset
            if (types != scene.bodies.map { it.shape.type }) setDice(types, faces) else if (surfaceW > 1) applyViewport()
            return
        }
        // A throw in flight finishes first.
        if (scene.isThrowing) { deferred = Triple(types, inset, faces); deferredSweep = sweep; deferredGather = gather; return }
        deferred = null
        // Clearing the table keeps the zoom: the dice leaving it don't grow.
        val targetZoom = if (types.isEmpty()) zoomTo else DiceScene.zoomFor(types.size)
        val changed = gather || types != scene.bodies.map { it.shape.type } || inset.toFloat() != insetTo || targetZoom != zoomTo
        if (changed) {
            types.distinct().forEach { gfxFor(it) }
            val now = System.nanoTime()
            zoomFrom = zoom; insetFrom = topInset
            zoomTo = targetZoom; insetTo = inset.toFloat()
            // Walls and the floor area are those of the final view at once, so the dice find their places in it.
            val sameDice = types == scene.bodies.map { it.shape.type }
            val leftFrom = leftEdge()
            camera(zoomTo, insetTo, walls = true)
            // The same dice in a larger area (a choice confirmed, the panel folding away) stay put.
            // Dice thrown about while being chosen ([gather]) are gathered in any case, so none is left
            // outside the view as the camera comes closer.
            if (gather || !(sameDice && insetTo <= insetFrom)) {
                val removed = scene.morph(types, ::dropHeight)
                applyTints()
                if (sweep) scene.sweep(removed, min(leftFrom, leftEdge()) - SWEEP_MARGIN)
                else removed.forEach { fading += Fade(it, now) }
            }
            camera(zoomFrom, insetFrom, walls = false)
            morphStart = now
            morphing = true
            gfxStale = true
            lastFrameNs = 0L
        }
        if (faces != null) scene.setFaces(faces)
        setAnimating(true)
    }

    private var gfxStale = false
    private var deferred: Triple<List<DieType>, Int, List<Int>?>? = null
    private var deferredSweep = false
    private var deferredGather = false

    /** The leftmost x of the floor that the current view shows (its far, wider edge included). */
    private fun leftEdge(): Float {
        var left = -scene.boundsX
        for (sy in floatArrayOf(-1f, 0f, 1f)) {
            val near = unproject(-1f, sy, -1f)
            val far = unproject(-1f, sy, 1f)
            val dy = far.y - near.y
            if (abs(dy) < 1e-5f) continue
            val t = -near.y / dy
            if (t <= 0f) continue
            left = minOf(left, near.x + (far.x - near.x) * t)
        }
        return left
    }

    /** How high above (x, z) a die must start to be hidden above the top of the view. */
    private fun dropHeight(x: Float, z: Float): Float {
        val out = FloatArray(4)
        var y = 1f
        while (y < 30f) {
            Matrix.multiplyMV(out, 0, viewProj, 0, floatArrayOf(x, y, z, 1f), 0)
            if (out[3] > 0f && out[1] / out[3] > 1.25f) break
            y += 0.25f
        }
        return y + 0.6f
    }

    /** Sets the camera for [zoom] and an area under [inset] pixels; [walls] moves the walls with it. */
    private fun camera(zoom: Float, inset: Float, walls: Boolean) {
        this.zoom = zoom
        topInset = inset
        viewW = surfaceW
        viewH = max(1, surfaceH - inset.toInt())
        updateCamera(walls)
    }

    /** One frame of a [morph]: the camera between the old and the new view. */
    private fun stepMorph(now: Long) {
        if (!morphing) return
        val t = ((now - morphStart) / 1e6f / MORPH_MS).coerceIn(0f, 1f)
        val e = ease(t)
        if (t >= 1f) {
            morphing = false
            camera(zoomTo, insetTo, walls = true)
        } else {
            camera(zoomFrom + (zoomTo - zoomFrom) * e, insetFrom + (insetTo - insetFrom) * e, walls = false)
        }
    }

    private fun applyViewport() {
        val w = surfaceW
        val h = max(1, surfaceH - topInset.toInt())
        val changed = w != viewW || h != viewH
        viewW = w; viewH = h
        updateCamera()
        when {
            needsLayout -> { scene.layout(pendingFaces); needsLayout = false }
            // The floor area changed: keep the resting dice inside it.
            changed -> scene.relayout()
        }
    }

    private fun updateCamera(walls: Boolean = true) {
        val aspect = viewW.toFloat() / viewH
        val fovY = 30f
        Matrix.perspectiveM(proj, 0, fovY, aspect, 0.5f, 60f)

        // Camera above and in front; the distance is chosen so the area fits the width.
        val tanY = tan(Math.toRadians(fovY / 2.0)).toFloat()
        val tanX = tanY * aspect
        val boundsX = 1.45f
        val dist = max((boundsX + 1.0f) / tanX, 7.5f) / zoom
        val elevation = Math.toRadians(58.0)
        val dir = Vec3(0f, sin(elevation).toFloat(), kotlin.math.cos(elevation).toFloat())
        val target = Vec3(0f, 0.3f, 0.15f)
        eye = target + dir * dist
        Matrix.setLookAtM(view, 0, eye.x, eye.y, eye.z, target.x, target.y, target.z, 0f, 1f, 0f)
        Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
        Matrix.invertM(invViewProj, 0, viewProj, 0)

        if (walls) updateWalls()
    }

    /**
     * Walls = the four side planes of the view frustum (Gribb–Hartmann method),
     * so the die bounces off every viewport edge and never leaves the screen.
     * The aiming and settling area is where the frustum meets the floor.
     */
    private fun updateWalls() {
        val m = viewProj
        fun row(r: Int) = floatArrayOf(m[r], m[4 + r], m[8 + r], m[12 + r]) // column-major
        val r0 = row(0); val r1 = row(1); val r3 = row(3)
        val raw = listOf(
            FloatArray(4) { r3[it] + r0[it] }, // left
            FloatArray(4) { r3[it] - r0[it] }, // right
            // The bottom wall is raised to y_ndc = BOTTOM_NDC: the large result number lives below.
            FloatArray(4) { r1[it] - BOTTOM_NDC * r3[it] },
            FloatArray(4) { r3[it] - r1[it] }, // top
        )
        scene.walls = raw.map { p ->
            val len = sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])
            DiceSimulation.Plane(Vec3(p[0] / len, p[1] / len, p[2] / len), -p[3] / len + WALL_MARGIN)
        }

        // Conservative rectangle on the floor inside the visible area.
        var bx = Float.MAX_VALUE
        var bz = Float.MAX_VALUE
        for (sx in floatArrayOf(-FLOOR_NDC, FLOOR_NDC)) for (sy in floatArrayOf(BOTTOM_NDC + 0.15f, FLOOR_NDC)) {
            val near = unproject(sx, sy, -1f)
            val far = unproject(sx, sy, 1f)
            val dy = far.y - near.y
            if (abs(dy) < 1e-5f) continue
            val t = (0f - near.y) / dy
            if (t <= 0f) continue
            val hit = near + (far - near) * t
            bx = minOf(bx, abs(hit.x))
            bz = minOf(bz, abs(hit.z))
        }
        if (bx == Float.MAX_VALUE) bx = 1.45f
        if (bz == Float.MAX_VALUE) bz = 1.45f
        scene.boundsX = bx.coerceIn(0.8f, 8f)
        scene.boundsZ = bz.coerceIn(0.8f, 8f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 0f else (now - lastFrameNs) / 1e9f
        lastFrameNs = now
        stepMorph(now)
        scene.update(dt)
        deferred?.let { (types, inset, faces) -> if (!scene.isThrowing) morph(types, inset, faces, deferredSweep, deferredGather) }
        if (frameStats && animating) recordFrame(dt, now)
        fading.removeAll { now - it.start > FADE_MS * 1_000_000L }
        setAnimating(scene.isBusy || morphing || fading.isNotEmpty() || deferred != null)
        if (gfxStale && !morphing && fading.isEmpty() && scene.swept.isEmpty()) { gfxStale = false; dropUnusedGfx() }

        val c = colors
        if (c != null) {
            for ((type, g) in gfx) if (g.dirty) uploadTexture(type, g, c)
            ensureTints(c)
        }
        val bg = c?.background ?: 0xFF202020.toInt()
        GLES20.glClearColor(r(bg), g(bg), b(bg), 1f)
        // glClear fills the whole surface; the dice are drawn into the area below the inset.
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glViewport(0, 0, viewW, viewH)
        if (c == null) return

        val bodies = scene.bodies
        val swept = scene.swept
        for (b in bodies) drawShadow(b, c, 1f)
        for (b in swept) drawShadow(b, c, 1f)
        for (f in fading) drawShadow(f.sim, c, fadeOf(f, now))
        for (b in bodies) drawDice(b, 1f)
        for (b in swept) drawDice(b, 1f)
        if (fading.isNotEmpty()) {
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            for (f in fading) drawDice(f.sim, fadeOf(f, now))
            GLES20.glDisable(GLES20.GL_BLEND)
        }
    }

    private fun fadeOf(f: Fade, now: Long): Float {
        val t = ((now - f.start) / 1e6f / FADE_MS).coerceIn(0f, 1f)
        return 1f - t * t * (3f - 2f * t)
    }

    /** Frees the meshes and textures of die types no longer on the table. */
    private fun dropUnusedGfx() {
        val used = scene.bodies.mapTo(HashSet()) { it.shape.type }
        val iter = gfx.entries.iterator()
        while (iter.hasNext()) {
            val (type, g) = iter.next()
            if (type in used) {
                // Colors no die of this type has any more.
                val tintsUsed = scene.bodies.filter { it.shape.type == type }.mapTo(HashSet()) { it.tint }
                val ti = g.tinted.entries.iterator()
                while (ti.hasNext()) {
                    val (tint, tex) = ti.next()
                    if (tint !in tintsUsed) { GLES20.glDeleteTextures(1, intArrayOf(tex), 0); ti.remove() }
                }
                continue
            }
            if (g.texture != 0) GLES20.glDeleteTextures(1, intArrayOf(g.texture), 0)
            g.tinted.values.forEach { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
            iter.remove()
        }
    }

    /** Matches the screen's own easing (fast out, slow in), so the area moves with the block above it. */
    private fun ease(t: Float): Float {
        // Cubic Bézier (0.4, 0, 0.2, 1): solve x(s) = t, return y(s).
        var s = t
        repeat(8) {
            val x = bez(s, 0.4f, 0.2f) - t
            val dx = bezD(s, 0.4f, 0.2f)
            if (abs(dx) < 1e-5f) return@repeat
            s = (s - x / dx).coerceIn(0f, 1f)
        }
        return bez(s, 0f, 1f)
    }

    private fun bez(s: Float, p1: Float, p2: Float): Float {
        val u = 1f - s
        return 3f * u * u * s * p1 + 3f * u * s * s * p2 + s * s * s
    }

    private fun bezD(s: Float, p1: Float, p2: Float): Float {
        val u = 1f - s
        return 3f * u * u * p1 + 6f * u * s * (p2 - p1) + 3f * s * s * (1f - p2)
    }

    /** Whether a tap (in view pixels) hits any die. Call on the GL thread. */
    fun hitTest(x: Float, y: Float): Boolean {
        val nx = 2f * x / viewW - 1f
        val ny = 1f - 2f * (y - topInset.toInt()) / viewH
        val near = unproject(nx, ny, -1f)
        val far = unproject(nx, ny, 1f)
        val d = (far - near).normalized()
        // A smaller margin when the dice are crowded, so a tap between them hits the nearest one.
        val margin = HIT_MARGIN * zoom
        return scene.bodies.any { sim ->
            val toCenter = sim.position - near
            val along = toCenter dot d
            val closest = near + d * along
            (sim.position - closest).length() < sim.shape.boundRadius + margin
        }
    }

    /** Frame stats in logcat (tag DiceFrames), debug builds only. */
    var frameStats = false
    private var statFrames = 0
    private var statSlow = 0
    private var statMaxMs = 0f
    private var statSumMs = 0f
    private var statGcStart = 0

    private fun recordFrame(dt: Float, now: Long) {
        if (dt <= 0f) return
        val ms = dt * 1000f
        statFrames++; statSumMs += ms
        if (ms > statMaxMs) statMaxMs = ms
        if (ms > 25f) statSlow++

    }

    private fun flushFrameStats() {
        if (!frameStats || statFrames == 0) return
        val gc = android.os.Debug.getRuntimeStat("art.gc.gc-count")?.toIntOrNull() ?: 0
        android.util.Log.d(
            "DiceFrames",
            "frames=$statFrames avg=%.1fms max=%.1fms slow(>25ms)=$statSlow gc=${gc - statGcStart}"
                .format(statSumMs / statFrames, statMaxMs),
        )
        statFrames = 0; statSlow = 0; statMaxMs = 0f; statSumMs = 0f
    }

    /** Frames are drawn only while the die moves, to save battery. */
    private fun setAnimating(value: Boolean) {
        if (value != animating) {
            animating = value
            if (value && frameStats) statGcStart = android.os.Debug.getRuntimeStat("art.gc.gc-count")?.toIntOrNull() ?: 0
            if (!value) { lastFrameNs = 0L; flushFrameStats() }
            onAnimatingChanged(value)
        }
    }

    fun onResumeTiming() { lastFrameNs = 0L }

    private fun unproject(x: Float, y: Float, z: Float): Vec3 {
        val v = floatArrayOf(x, y, z, 1f)
        val out = FloatArray(4)
        Matrix.multiplyMV(out, 0, invViewProj, 0, v, 0)
        return Vec3(out[0] / out[3], out[1] / out[3], out[2] / out[3])
    }

    private fun uploadTexture(type: DieType, g: DieGfx, c: DiceSceneColors) {
        g.texture = makeTexture(type, g, c.body, c.pip, g.texture)
        g.dirty = false
    }

    private fun lin(v: Float): Float = if (v <= 0.04045f) v / 12.92f else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()

    /** Draws the atlas of a [type] die in [body] and [pip] colors into [existing] (or a new texture). */
    private fun makeTexture(type: DieType, g: DieGfx, body: Int, pip: Int, existing: Int): Int {
        val bmp: Bitmap = if (type == DieType.D6) FaceAtlas.create(body, pip, digits)
        else NumberAtlas.create(g.labels, body, pip, type.sides)
        var tex = existing
        if (tex == 0) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            tex = t[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        bmp.recycle()
        return tex
    }

    private fun drawShadow(sim: DiceSimulation, c: DiceSceneColors, fade: Float) {
        sim.modelMatrix(model)
        val px = model[12]; val pz = model[14]
        val height = max(0f, model[13] - sim.shape.inRadius)
        val k = (height / 2.2f).coerceIn(0f, 1f)
        val shapeK = sim.shape.boundRadius / BOUND_D6
        val size = (0.95f + height * 0.4f) * shapeK * (FADE_SCALE + (1f - FADE_SCALE) * fade)
        val alpha = c.shadowAlpha * (1f - 0.6f * k) * fade
        // The shadow is slightly offset from the light and drifts with height.
        val sx = px - light.x / light.y * height * 0.5f
        val sz = pz - light.z / light.y * height * 0.5f
        // Yaw of the square shadow: the die axis lying closest to horizontal
        // (model matrix columns are the images of the x, y, z axes).
        var best = 0
        for (i in 1..2) if (abs(model[i * 4 + 1]) < abs(model[best * 4 + 1])) best = i
        var dx = model[best * 4]; var dz = model[best * 4 + 2]
        val dl = sqrt(dx * dx + dz * dz)
        if (dl > 1e-5f) { dx /= dl; dz /= dl } else { dx = 1f; dz = 0f }

        GLES20.glUseProgram(shadowProgram)
        GLES20.glDepthMask(false)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUniformMatrix4fv(sVP, 1, false, viewProj, 0)
        GLES20.glUniform3f(sCenter, sx, 0.002f, sz)
        GLES20.glUniform1f(sSize, size)
        GLES20.glUniform2f(sRot, dx, dz)
        GLES20.glUniform1f(sSharp, 1f - k)
        GLES20.glUniform1f(sRound, if (sim.shape.type == DieType.D6) 0f else 1f)
        GLES20.glUniform4f(sColor, r(c.shadow), g(c.shadow), b(c.shadow), alpha)
        GLES20.glEnableVertexAttribArray(sCorner)
        quad.position(0)
        GLES20.glVertexAttribPointer(sCorner, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glDisableVertexAttribArray(sCorner)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDepthMask(true)
    }

    private fun drawDice(sim: DiceSimulation, fade: Float) {
        val g = gfx[sim.shape.type] ?: return
        val mesh = g.mesh
        sim.modelMatrix(model)
        if (fade < 1f) {
            // A die fading out also shrinks a little, staying on the floor.
            val s = FADE_SCALE + (1f - FADE_SCALE) * fade
            for (i in 0..10) if (i % 4 != 3) model[i] *= s
            model[13] -= (1f - s) * sim.shape.inRadius
        }
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0)

        GLES20.glUseProgram(diceProgram)
        GLES20.glUniformMatrix4fv(dMVP, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(dModel, 1, false, model, 0)
        GLES20.glUniform3f(dLight, light.x, light.y, light.z)
        GLES20.glUniform3f(dEye, eye.x, eye.y, eye.z)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val tex = if (sim.tint != 0) g.tinted[sim.tint] ?: g.texture else g.texture
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex)
        GLES20.glUniform1i(dTex, 0)
        GLES20.glUniform1f(dAlpha, fade)

        val vb = mesh.vertices
        vb.position(0)
        GLES20.glVertexAttribPointer(dPos, 3, GLES20.GL_FLOAT, false, RoundedCubeMesh.STRIDE, vb)
        vb.position(3)
        GLES20.glVertexAttribPointer(dNormal, 3, GLES20.GL_FLOAT, false, RoundedCubeMesh.STRIDE, vb)
        vb.position(6)
        GLES20.glVertexAttribPointer(dUV, 2, GLES20.GL_FLOAT, false, RoundedCubeMesh.STRIDE, vb)
        GLES20.glEnableVertexAttribArray(dPos)
        GLES20.glEnableVertexAttribArray(dNormal)
        GLES20.glEnableVertexAttribArray(dUV)
        mesh.indices.position(0)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, mesh.indexCount, GLES20.GL_UNSIGNED_SHORT, mesh.indices)
        GLES20.glDisableVertexAttribArray(dPos)
        GLES20.glDisableVertexAttribArray(dNormal)
        GLES20.glDisableVertexAttribArray(dUV)
    }
    private fun r(c: Int) = ((c shr 16) and 0xFF) / 255f
    private fun g(c: Int) = ((c shr 8) and 0xFF) / 255f
    private fun b(c: Int) = (c and 0xFF) / 255f

    companion object {
        private const val HIT_MARGIN = 0.25f
        /** Must match the screen's unfold of the block above the dice. */
        private const val MORPH_MS = 420f
        private const val FADE_MS = 320f
/** Swept dice are gone once the palm is this far beyond the left edge of the view (world units). */
private const val SWEEP_MARGIN = 1.2f
        /** Size a die fading out shrinks to. */
        private const val FADE_SCALE = 0.55f
        private val BOUND_D6 = sqrt(3f) * DiceSimulation.HALF
        private const val WALL_MARGIN = 0.05f
        private const val FLOOR_NDC = 0.7f
        private const val BOTTOM_NDC = -0.55f

        private const val DICE_VS = """
            uniform mat4 uMVP;
            uniform mat4 uModel;
            attribute vec3 aPos;
            attribute vec3 aNormal;
            attribute vec2 aUV;
            varying vec3 vN;
            varying vec3 vW;
            varying vec2 vUV;
            void main() {
                vN = (uModel * vec4(aNormal, 0.0)).xyz;
                vW = (uModel * vec4(aPos, 1.0)).xyz;
                vUV = aUV;
                gl_Position = uMVP * vec4(aPos, 1.0);
            }
        """

        /**
         * Calm "material" lighting: high ambient, low-contrast diffuse,
         * the top face slightly brighter than the sides, a faint wide highlight, no rim.
         */
        private const val DICE_FS = """
            precision mediump float;
            uniform sampler2D uTex;
            uniform vec3 uLight;
            uniform vec3 uEye;
            uniform float uAlpha;
            varying vec3 vN;
            varying vec3 vW;
            varying vec2 vUV;
            void main() {
                vec3 n = normalize(vN);
                vec3 base = texture2D(uTex, vUV).rgb;
                float up = n.y * 0.5 + 0.5;
                float diff = max(dot(n, uLight), 0.0);
                float tone = 0.74 + 0.16 * up + 0.12 * diff;
                vec3 v = normalize(uEye - vW);
                vec3 h = normalize(uLight + v);
                float spec = pow(max(dot(n, h), 0.0), 16.0) * 0.035;
                float ao = mix(0.88, 1.0, clamp(vW.y * 1.6, 0.0, 1.0));
                gl_FragColor = vec4(base * tone * ao + vec3(spec), uAlpha);
            }
        """
        private const val SHADOW_VS = """
            uniform mat4 uVP;
            uniform vec3 uCenter;
            uniform float uSize;
            uniform vec2 uRot;
            attribute vec2 aCorner;
            varying vec2 vL;
            void main() {
                vL = aCorner;
                vec2 c = vec2(aCorner.x * uRot.x - aCorner.y * uRot.y, aCorner.x * uRot.y + aCorner.y * uRot.x);
                vec3 p = uCenter + vec3(c.x * uSize, 0.0, c.y * uSize);
                gl_Position = uVP * vec4(p, 1.0);
            }
        """

        private const val SHADOW_FS = """
            precision mediump float;
            uniform vec4 uColor;
            uniform float uSharp;
            uniform float uRound;
            varying vec2 vL;
            void main() {
                // Rounded square shadow; blur grows with height.
                vec2 q = abs(vL);
                float d = length(max(q - vec2(0.45), 0.0)) + max(q.x, q.y) * 0.25;
                // Polyhedra get a round shadow.
                d = mix(d, length(vL) * 0.95, uRound);
                float inner = mix(0.0, 0.3, uSharp);
                float a = 1.0 - smoothstep(inner, 1.0, d);
                a *= a;
                gl_FragColor = vec4(uColor.rgb, uColor.a * a);
            }
        """
    }
}
