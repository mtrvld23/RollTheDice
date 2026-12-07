package com.rollthedice.render

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import com.rollthedice.audio.SoundManager
import com.rollthedice.engine.DiceSimulation
import com.rollthedice.engine.DieShapes
import com.rollthedice.engine.DieType
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/** Callbacks to the main thread. */
interface DiceViewListener {
    fun onRollStarted(respin: Boolean)
    fun onRollFinished(die: DieType, value: Int)
}

@SuppressLint("ViewConstructor")
class DiceSurfaceView(
    context: Context,
    initialDie: DieType,
    initialFace: Int,
) : GLSurfaceView(context) {

    var listener: DiceViewListener? = null

    private val main = Handler(Looper.getMainLooper())
    private val sim = DiceSimulation()
    private val renderer: DiceRenderer

    /** Sound is created when attached to a window and released when detached. */
    @Volatile private var sound: SoundManager? = null

    var soundEnabled: Boolean = true
        set(value) { field = value; sound?.enabled = value }

    /** Haptic taps on impacts and landing (the "Vibration" setting). */
    @Volatile var hapticsEnabled: Boolean = true

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(MultisampleConfigChooser())
        preserveEGLContextOnPause = true
        sim.listener = object : DiceSimulation.Listener {
            override fun onImpact(strength: Float) {
                sound?.playImpact(strength)
                if (strength > 4f && hapticsEnabled) main.post { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
            }

            override fun onResult(value: Int) {
                val die = sim.shape.type
                main.post {
                    if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    listener?.onRollFinished(die, value)
                }
            }
        }
        renderer = DiceRenderer(sim) { animating ->
            renderMode = if (animating) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
        }
        renderer.frameStats = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        // The GL thread hasn't started yet, so the shape can be set right here.
        renderer.setShape(DieShapes.get(initialDie), initialFace)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    private var currentDie = initialDie

    /** Switch the die (from the main thread). The new one shows [face]. */
    fun setDie(die: DieType, face: Int) {
        if (die == currentDie) return
        currentDie = die
        val shape = DieShapes.get(die)
        queueEvent { renderer.setShape(shape, face) }
        requestRender()
    }

    private var lastColors: DiceSceneColors? = null
    private var lastDigits = false

    /** Called on every recomposition; only actual changes are sent to the GL thread. */
    fun setSceneColors(colors: DiceSceneColors, digitFaces: Boolean) {
        if (colors == lastColors && digitFaces == lastDigits) return
        lastColors = colors; lastDigits = digitFaces
        queueEvent { renderer.setColors(colors, digitFaces) }
        requestRender()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val x = event.x
            val y = event.y
            queueEvent {
                if (renderer.hitTest(x, y)) {
                    val respin = sim.throwDice()
                    if (renderer.frameStats) android.util.Log.d("DiceFrames", "throw respin=$respin")
                    sound?.playThrow()
                    renderMode = RENDERMODE_CONTINUOUSLY
                    main.post { listener?.onRollStarted(respin) }
                }
            }
        }
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (sound == null) sound = SoundManager(context).also { it.enabled = soundEnabled }
    }

    override fun onDetachedFromWindow() {
        sound?.release()
        sound = null
        super.onDetachedFromWindow()
    }

    override fun onResume() {
        super.onResume()
        queueEvent { renderer.onResumeTiming() }
        requestRender()
    }

    /** 4x MSAA if supported, otherwise plain RGB888 + depth. */
    private class MultisampleConfigChooser : GLSurfaceView.EGLConfigChooser {
        override fun chooseConfig(egl: EGL10, display: EGLDisplay): EGLConfig {
            val msaa = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_SAMPLE_BUFFERS, 1, EGL10.EGL_SAMPLES, 4, EGL10.EGL_NONE,
            )
            val plain = intArrayOf(
                EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 16, EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL10.EGL_NONE,
            )
            return choose(egl, display, msaa) ?: choose(egl, display, plain)
                ?: throw IllegalStateException("No suitable EGL config")
        }

        private fun choose(egl: EGL10, display: EGLDisplay, attrs: IntArray): EGLConfig? {
            val num = IntArray(1)
            val configs = arrayOfNulls<EGLConfig>(1)
            if (!egl.eglChooseConfig(display, attrs, configs, 1, num) || num[0] == 0) return null
            return configs[0]
        }

        companion object {
            private const val EGL_OPENGL_ES2_BIT = 4
        }
    }
}
