package com.rollthedice.ui

import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import com.rollthedice.render.DiceSurfaceView
import com.rollthedice.render.DiceViewListener
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 3D die scene (a GLSurfaceView inside Compose). The dice are drawn below the top [topInset]
 * pixels, which the screen covers with its own block.
 *
 * A cover in the background colour lies over the scene whenever its picture isn't ready (while the
 * surface is (re)created), so the dice always appear smoothly. Other dice are put on the table in
 * place, see [DiceSurfaceView.morph].
 */
@Composable
fun DiceView(
    dice: List<DieType>,
    initialFaces: List<Int>?,
    theme: DiceTheme,
    digitFaces: Boolean,
    soundEnabled: Boolean,
    topInset: Int,
    /** What resting dice should show (the last results), if known. */
    restFaces: List<Int>?,
    /**
     * While the dice are being chosen: the dice to show instead of [dice] (they change in place, see
     * [DiceSurfaceView.morph]), with the screen covering [previewInset] pixels. Taps don't throw then.
     */
    preview: List<DieType>?,
    previewInset: Int,
    /** The preview's dice were cleared at once: they are swept off the table instead of fading. */
    sweep: Boolean,
    /** Body colors of the dice shown, in throw order (0: the theme's die color). */
    tints: List<Int>,
    /** Each increase plays the sound of a result landing (sound was just turned on). */
    soundSample: Int,
    /** Grows by one for each theme drop: its sound plays. */
    dropSound: Int = 0,
    onRollStarted: (Boolean) -> Unit,
    onImpact: (Float) -> Unit,
    onRollFinished: (List<DieRoll>) -> Unit,
    /** Dice were thrown while being chosen: not a roll of the history or the stats. */
    onFreeThrow: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val started by rememberUpdatedState(onRollStarted)
    val impact by rememberUpdatedState(onImpact)
    val finished by rememberUpdatedState(onRollFinished)
    val free by rememberUpdatedState(onFreeThrow)
    var glView by remember { mutableStateOf<DiceSurfaceView?>(null) }
    val cover = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()

    fun reveal() {
        scope.launch { if (cover.targetValue != 0f) cover.animateTo(0f, tween(COVER_FADE_IN)) }
    }

    Box(modifier) {
        AndroidView(
            // Clipped to its own bounds. Up to Android 10 a SurfaceView clears its place in the window
            // with drawColor(CLEAR), which clears the whole clip of the canvas it is drawn into: without
            // this clip that was the whole screen, so whatever had been drawn before the scene (the title
            // bar) vanished, while its buttons still took taps. Android 11+ punches only its own bounds.
            modifier = Modifier.matchParentSize().clipToBounds(),
            factory = { ctx ->
                DiceSurfaceView(ctx, dice, initialFaces).also { v ->
                    v.setTopInset(topInset)
                    v.onShown = { shown ->
                        if (shown) {
                            reveal()
                        } else {
                            scope.launch { cover.snapTo(1f) }
                        }
                    }
                    v.listener = object : DiceViewListener {
                        override fun onRollStarted(respin: Boolean) = started(respin)
                        override fun onImpact(strength: Float) = impact(strength)
                        override fun onRollFinished(results: List<DieRoll>) = finished(results)
                        override fun onFreeThrow() = free()
                    }
                    glView = v
                }
            },
            update = {
                it.setSceneColors(theme.sceneColors(), digitFaces)
                it.soundEnabled = soundEnabled
            },
        )
        if (cover.value > 0f) {
            Box(Modifier.matchParentSize().graphicsLayer { alpha = cover.value }.background(theme.background))
        }
    }

    // While dice are chosen, they change in place with the area.
    // They can be thrown there too, just for fun (not recorded); thrown dice stay where they fell
    // until other dice are chosen.
    var thrownPreview by remember { mutableStateOf<List<DieType>?>(null) }
    // Dice were thrown about while being chosen: once the panel goes, they are gathered back.
    var scattered by remember { mutableStateOf(false) }
    LaunchedEffect(glView, preview, previewInset) {
        val v = glView ?: return@LaunchedEffect
        v.recording = preview == null
        v.onPreviewThrow = { thrownPreview = preview; scattered = true }
        if (preview == null) { thrownPreview = null; return@LaunchedEffect }
        if (preview == thrownPreview) return@LaunchedEffect
        thrownPreview = null
        v.morph(preview, previewInset, null, sweep = sweep && preview.isEmpty())
    }

    // Otherwise the scene shows [dice], changing in place too: dice that stay glide to their places in
    // the area under the block above, new ones fall in, others fade out; resting dice turn to show the
    // last results.
    LaunchedEffect(glView, dice, preview, topInset, restFaces) {
        val v = glView ?: return@LaunchedEffect
        if (preview != null) return@LaunchedEffect
        v.morph(dice, topInset, restFaces, gather = scattered)
        scattered = false
    }

    // After the dice changes above, so the new dice get their colors too.
    LaunchedEffect(glView, tints) { glView?.setTints(tints) }

    LaunchedEffect(glView, dropSound) {
        if (dropSound > 0) glView?.playDropSound()
    }
    LaunchedEffect(glView, soundSample) {
        if (soundSample > 0) glView?.playSoundSample()
    }


    // The drop of a theme change takes a picture of the scene too.
    val themeReveal = LocalThemeReveal.current
    DisposableEffect(themeReveal, glView) {
        val v = glView
        themeReveal?.scene = v
        onDispose { if (themeReveal?.scene === v) themeReveal?.scene = null }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val view = glView
    DisposableEffect(lifecycleOwner, view) {
        if (view == null) return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // The GL thread (and with it the physics) runs only while the app is in front;
                // a roll in flight continues from where it stopped.
                Lifecycle.Event.ON_RESUME -> {
                    view.onResume()
                    // Never leave the scene covered if the system didn't report a new frame.
                    scope.launch { delay(REVEAL_TIMEOUT_MS); reveal() }
                }
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                // Sounds are held only while the app is visible.
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

private const val COVER_FADE_IN = 260
private const val REVEAL_TIMEOUT_MS = 700L
