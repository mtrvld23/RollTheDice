package com.rollthedice.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.rollthedice.engine.DieType
import com.rollthedice.render.DiceSurfaceView
import com.rollthedice.render.DiceViewListener

/** 3D die scene (a GLSurfaceView inside Compose). */
@Composable
fun DiceView(
    die: DieType,
    initialFace: Int,
    theme: DiceTheme,
    digitFaces: Boolean,
    soundEnabled: Boolean,
    hapticsEnabled: Boolean,
    onRollStarted: (Boolean) -> Unit,
    onRollFinished: (DieType, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val started by rememberUpdatedState(onRollStarted)
    val finished by rememberUpdatedState(onRollFinished)
    var glView by remember { mutableStateOf<DiceSurfaceView?>(null) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            DiceSurfaceView(ctx, die, initialFace).also { v ->
                v.listener = object : DiceViewListener {
                    override fun onRollStarted(respin: Boolean) = started(respin)
                    override fun onRollFinished(die: DieType, value: Int) = finished(die, value)
                }
                glView = v
            }
        },
        update = {
            it.setSceneColors(theme.sceneColors(), digitFaces)
            it.soundEnabled = soundEnabled
            it.hapticsEnabled = hapticsEnabled
            it.setDie(die, initialFace)
        },
    )

    val lifecycleOwner = LocalLifecycleOwner.current
    val view = glView
    DisposableEffect(lifecycleOwner, view) {
        if (view == null) return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}
