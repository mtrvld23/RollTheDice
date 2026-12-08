package com.rollthedice.render

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import com.rollthedice.audio.SoundManager
import com.rollthedice.engine.DiceScene
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay

/** Callbacks to the main thread. */
interface DiceViewListener {
    fun onRollStarted(respin: Boolean)
    /** Results of all dice, in the order they were given to [DiceSurfaceView.setDice]. */
    fun onRollFinished(results: List<DieRoll>)
}

@SuppressLint("ViewConstructor")
class DiceSurfaceView(
    context: Context,
    initialDice: List<DieType>,
    initialFaces: List<Int>?,
) : GLSurfaceView(context) {

    var listener: DiceViewListener? = null

    private val main = Handler(Looper.getMainLooper())
    private val scene = DiceScene()
    /** Main-thread time of the last haptic tap, to keep many dice from buzzing nonstop. */
    @Volatile private var lastHapticMs = 0L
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
        scene.listener = object : DiceScene.Listener {
            override fun onImpact(strength: Float) {
                sound?.playImpact(strength)
                if (strength > 4f && hapticsEnabled) main.post {
                    val now = android.os.SystemClock.uptimeMillis()
                    if (now - lastHapticMs > HAPTIC_GAP_MS) {
                        lastHapticMs = now
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                }
            }

            override fun onFinished(results: List<DieRoll>) {
                main.post {
                    if (hapticsEnabled) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    listener?.onRollFinished(results)
                }
            }
        }
        renderer = DiceRenderer(scene) { animating ->
            renderMode = if (animating) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
        }
        renderer.frameStats = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        // The GL thread hasn't started yet, so the dice can be set right here.
        renderer.setDice(initialDice, initialFaces)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    private var currentDice = initialDice

    /** Switch the dice (from the main thread). They rest showing [faces]. */
    fun setDice(dice: List<DieType>, faces: List<Int>?) {
        if (dice == currentDice) return
        currentDice = dice
        queueEvent { renderer.setDice(dice, faces) }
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
                    val respin = scene.throwAll()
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

    private companion object {
        const val HAPTIC_GAP_MS = 70L
    }
}
