package com.rollthedice.render

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.SurfaceHolder
import com.rollthedice.audio.SoundManager
import com.rollthedice.engine.DiceScene
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

/** Callbacks to the main thread. */
interface DiceViewListener {
    fun onRollStarted(respin: Boolean)
    /** A die hit the floor, a wall or another die; [strength] is the impact speed. */
    fun onImpact(strength: Float) {}
    /** Results of all dice, in the order they were given to [DiceSurfaceView.setDice]. */
    fun onRollFinished(results: List<DieRoll>)
    /** Dice were thrown just for fun (while being chosen): nothing of it is recorded. */
    fun onFreeThrow() {}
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
    private val renderer: DiceRenderer

    /** Sound is created when attached to a window and released when detached. */
    @Volatile private var sound: SoundManager? = null

    var soundEnabled: Boolean = true
        set(value) { field = value; sound?.enabled = value }

    /** Plays the sound of a result landing in the history, to show that sound is on. */
    fun playSoundSample() {
        sound?.playPlace(preview = true)
    }

    /** The drop of a new theme spreading over the screen. */
    fun playDropSound() {
        sound?.playDrop()
    }


    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(MultisampleConfigChooser())
        // Keep textures and shaders while the app is in the background: rebuilding them on return
        // shows an empty viewport for a moment. The system may still drop the context under
        // memory pressure; onSurfaceCreated then rebuilds it.
        preserveEGLContextOnPause = true
        scene.listener = object : DiceScene.Listener {
            override fun onImpact(strength: Float, withDie: Boolean) {
                sound?.playImpact(strength, withDie)
                main.post { listener?.onImpact(strength) }
            }

            override fun onFinished(results: List<DieRoll>) {
                // Whether the throw counts was decided as it started: a throw from the picker never
                // reaches the history or the stats, even if the picker closes while the dice still roll.
                if (!throwCounts) return
                // The result lands in the history: one soft tap, for a die or a whole set.
                sound?.playPlace()
                main.post { listener?.onRollFinished(results) }
            }
        }
        renderer = DiceRenderer(scene) { animating ->
            renderMode = if (animating) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
        }
        renderer.frameStats = (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
        // The GL thread hasn't started yet, so the dice can be set right here.
        renderer.setDice(initialDice, initialFaces)
        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10, config: EGLConfig) = renderer.onSurfaceCreated(gl, config)
            override fun onSurfaceChanged(gl: GL10, width: Int, height: Int) = renderer.onSurfaceChanged(gl, width, height)
            override fun onDrawFrame(gl: GL10) {
                renderer.onDrawFrame(gl)
                if (announceFrame) {
                    announceFrame = false
                    main.post { onShown?.invoke(true) }
                }
            }
        })
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    /**
     * Main thread: `false` when the drawing surface is gone (the app left the screen), `true` once
     * the first frame is drawn on a new one. The screen covers the scene in between and fades it in,
     * so the empty surface of a returning app never flashes.
     */
    var onShown: ((Boolean) -> Unit)? = null
    @Volatile private var announceFrame = false

    override fun surfaceCreated(holder: SurfaceHolder) {
        announceFrame = true
        super.surfaceCreated(holder)
        requestRender()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        onShown?.invoke(false)
        super.surfaceDestroyed(holder)
    }

    private var currentDice = initialDice

    /** Switch the dice (from the main thread). They rest showing [faces]; [onShown] reports the first frame. */
    fun setDice(dice: List<DieType>, faces: List<Int>?) {
        if (dice == currentDice) return
        currentDice = dice
        // Announced from the GL thread, so a frame already being drawn with the old dice doesn't count.
        queueEvent { renderer.setDice(dice, faces); announceFrame = true }
        requestRender()
    }

    private var lastInset = 0

    /** False while the dice are being chosen: a tap doesn't throw them. */
    @Volatile var interactive = true

    /**
     * False while the dice are being chosen: they can be thrown just for fun, but the throw isn't
     * reported (no history, no result sound).
     */
    @Volatile var recording = true

    /** Whether the dice rolling now were thrown while [recording]. */
    @Volatile private var throwCounts = true

    /** Called (on the main thread) when dice are thrown while not [recording]. */
    var onPreviewThrow: (() -> Unit)? = null

    /**
     * Changes the dice in place (from the main thread), the screen covering [inset] pixels at the top:
     * see [DiceRenderer.morph]. [faces]: what resting dice should show, if known.
     */
    /** Body colors of the dice in throw order (0: the theme's die color). */
    fun setTints(tints: List<Int>) {
        queueEvent { renderer.setTints(tints) }
        requestRender()
    }

    fun morph(dice: List<DieType>, inset: Int, faces: List<Int>?, sweep: Boolean = false, gather: Boolean = false) {
        currentDice = dice
        lastInset = inset
        queueEvent { renderer.morph(dice, inset, faces, sweep, gather) }
        requestRender()
    }

    /** Pixels at the top covered by the screen (from the main thread); the dice stay below them. */
    fun setTopInset(px: Int) {
        if (px == lastInset) return
        lastInset = px
        queueEvent { renderer.setTopInset(px) }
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
        if (event.actionMasked == MotionEvent.ACTION_DOWN && interactive) {
            val x = event.x
            val y = event.y
            queueEvent {
                if (renderer.hitTest(x, y)) {
                    val counts = recording
                    // A throw from the picker over a counted one still rolling makes it a free throw too.
                    throwCounts = counts
                    val respin = scene.throwAll()
                    if (renderer.frameStats) android.util.Log.d("DiceFrames", "throw respin=$respin")
                    sound?.playThrow()
                    renderMode = RENDERMODE_CONTINUOUSLY
                    if (counts) main.post { listener?.onRollStarted(respin) } else main.post { onPreviewThrow?.invoke(); listener?.onFreeThrow() }
                }
            }
        }
        return true
    }

    /** Bumped whenever the sounds are released, so a load that finishes afterwards is dropped. */
    private var soundGeneration = 0
    private var soundLoading = false
    private var wantSound = false
    private val soundHandler = Handler(Looper.getMainLooper())

    /**
     * The app is visible: load the sounds. The sound pool is created on its own thread: the audio
     * service can be slow to answer (for example right after the phone leaves a power-saving
     * state), and the screen must not wait for it. The dice roll silently until it is ready.
     */
    fun onStart() {
        wantSound = true
        if (sound != null || soundLoading || !isAttachedToWindow) return
        val generation = soundGeneration
        soundLoading = true
        val app = context.applicationContext
        Thread({
            val created = try { SoundManager(app) } catch (_: RuntimeException) { null }
            soundHandler.post {
                soundLoading = false
                if (generation == soundGeneration && isAttachedToWindow) {
                    created?.enabled = soundEnabled
                    sound = created
                } else {
                    created?.release()
                    // The app came back while the stale load was running: load again.
                    if (wantSound && sound == null) onStart()
                }
            }
        }, "sfx-init").start()
    }

    /** The app went to the background: release the sound pool and its thread until it returns. */
    fun onStop() {
        wantSound = false
        soundGeneration++
        sound?.release()
        sound = null
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        onStart()
    }

    override fun onDetachedFromWindow() {
        onStop()
        // Results that arrive after the view is gone must not reach the screen that owned it.
        main.removeCallbacksAndMessages(null)
        listener = null
        onShown = null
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
