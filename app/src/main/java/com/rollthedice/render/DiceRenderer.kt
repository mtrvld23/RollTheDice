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
)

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
    }

    private val gfx = HashMap<DieType, DieGfx>()
    private fun gfxFor(type: DieType): DieGfx = gfx.getOrPut(type) {
        if (type == DieType.D6) DieGfx(RoundedCubeMesh(DiceSimulation.HALF, DiceSimulation.RADIUS), emptyList())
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
    private var viewW = 1
    private var viewH = 1

    private var dMVP = 0; private var dModel = 0; private var dLight = 0; private var dEye = 0; private var dTex = 0
    private var dPos = 0; private var dNormal = 0; private var dUV = 0
    private var sVP = 0; private var sCenter = 0; private var sSize = 0; private var sRot = 0
    private var sSharp = 0; private var sColor = 0; private var sCorner = 0; private var sRound = 0

    private var lastFrameNs = 0L
    private var animating = false

    private val light = Vec3(-0.35f, 0.85f, 0.4f).normalized()

    /** Replace the dice; each rests showing [faces]. Call on the GL thread. */
    fun setDice(types: List<DieType>, faces: List<Int>?) {
        types.distinct().forEach { gfxFor(it) }
        zoom = DiceScene.zoomFor(types.size)
        scene.setDice(types, faces)
        pendingFaces = faces
        // The floor area depends on the zoom, so the dice are laid out once the camera is set.
        if (viewW > 1) { updateCamera(); scene.layout(faces); needsLayout = false } else needsLayout = true
        lastFrameNs = 0L
    }

    fun setColors(c: DiceSceneColors, digitFaces: Boolean) {
        if (c != colors || digitFaces != digits) {
            colors = c; digits = digitFaces
            gfx.values.forEach { it.dirty = true }
        }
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
        gfx.values.forEach { it.texture = 0; it.dirty = true }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        lastFrameNs = 0L
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = max(1, width); viewH = max(1, height)
        GLES20.glViewport(0, 0, viewW, viewH)
        updateCamera()
        if (needsLayout) { scene.layout(pendingFaces); needsLayout = false }
    }

    private fun updateCamera() {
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

        updateWalls()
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
        scene.update(dt)
        if (frameStats && animating) recordFrame(dt, now)
        setAnimating(scene.isBusy)

        val c = colors
        if (c != null) for ((type, g) in gfx) if (g.dirty) uploadTexture(type, g, c)
        val bg = c?.background ?: 0xFF202020.toInt()
        GLES20.glClearColor(r(bg), g(bg), b(bg), 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (c == null) return

        val bodies = scene.bodies
        for (b in bodies) drawShadow(b, c)
        for (b in bodies) drawDice(b)
    }

    /** Whether a tap (in view pixels) hits any die. Call on the GL thread. */
    fun hitTest(x: Float, y: Float): Boolean {
        val nx = 2f * x / viewW - 1f
        val ny = 1f - 2f * y / viewH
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
        val bmp: Bitmap = if (type == DieType.D6) FaceAtlas.create(c.body, c.pip, digits)
        else NumberAtlas.create(g.labels, c.body, c.pip, type.sides)
        if (g.texture == 0) {
            val t = IntArray(1)
            GLES20.glGenTextures(1, t, 0)
            g.texture = t[0]
        }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, g.texture)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        bmp.recycle()
        g.dirty = false
    }

    private fun drawShadow(sim: DiceSimulation, c: DiceSceneColors) {
        sim.modelMatrix(model)
        val px = model[12]; val pz = model[14]
        val height = max(0f, model[13] - sim.shape.inRadius)
        val k = (height / 2.2f).coerceIn(0f, 1f)
        val shapeK = sim.shape.boundRadius / BOUND_D6
        val size = (0.95f + height * 0.4f) * shapeK
        val alpha = c.shadowAlpha * (1f - 0.6f * k)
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

    private fun drawDice(sim: DiceSimulation) {
        val g = gfx[sim.shape.type] ?: return
        val mesh = g.mesh
        sim.modelMatrix(model)
        Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0)

        GLES20.glUseProgram(diceProgram)
        GLES20.glUniformMatrix4fv(dMVP, 1, false, mvp, 0)
        GLES20.glUniformMatrix4fv(dModel, 1, false, model, 0)
        GLES20.glUniform3f(dLight, light.x, light.y, light.z)
        GLES20.glUniform3f(dEye, eye.x, eye.y, eye.z)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, g.texture)
        GLES20.glUniform1i(dTex, 0)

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
                gl_FragColor = vec4(base * tone * ao + vec3(spec), 1.0);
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
