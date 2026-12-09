package com.rollthedice.ui

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * The "drop" of a theme change: the new look spreads as a growing circle from the element that was
 * tapped, over every window on screen (the main one and the open dialogs).
 *
 * Each window's content is a [host][themeRevealHost]. On a change, every host takes a picture of its
 * window (the main one adds the 3D scene, which is a surface of its own), the theme changes under
 * those pictures, and a hole in them grows from the tap until the new look shows everywhere.
 */
internal class ThemeReveal(private val scope: CoroutineScope) {
    internal class Host(val withScene: Boolean) {
        var window: Window? = null
        var origin = Offset.Zero
        var shot by mutableStateOf<Shot?>(null)
    }

    /** The old look of a host: its window (at [contentAt]) and, under it, the 3D scene at [sceneAt]. */
    internal class Shot(val content: ImageBitmap, val contentAt: Offset, val scene: ImageBitmap?, val sceneAt: Offset)

    private val hosts = mutableListOf<Host>()
    /** The 3D scene's surface, which the pictures of Compose content don't include. */
    var scene: SurfaceView? = null
    var center by mutableStateOf(Offset.Zero)
        private set
    val progress = Animatable(1f)
    /** True while a change spreads: colors that would fade to the new theme take it at once instead. */
    var instant by mutableStateOf(false)
        private set
    private var job: Job? = null

    /** Called as each new look starts to spread (the drop's sound). */
    var onDrop: (() -> Unit)? = null

    fun add(host: Host) { hosts += host }
    fun remove(host: Host) { hosts -= host }

    /** A change asked for while another one spreads: only the latest is kept. */
    private var pending: Pair<Offset, () -> Unit>? = null

    /**
     * Changes the theme by [apply], the new look spreading from [center] (in window pixels). Changes
     * asked for while one spreads don't start a drop of their own over it (pictures and a rebuilt
     * screen per tap would stutter): the latest of them waits and spreads once the current one ends.
     */
    fun change(center: Offset, apply: () -> Unit) {
        if (job?.isActive == true) { pending = center to apply; return }
        job = scope.launch {
            spread(center, apply)
            while (true) {
                val next = pending ?: break
                pending = null
                // Let the screen draw the finished look before it is pictured.
                withFrameNanos { }
                withFrameNanos { }
                spread(next.first, next.second)
            }
        }
    }

    /** True while the old look fades out evenly (see [crossfade]) instead of a circle growing in it. */
    var fading by mutableStateOf(false)
        private set

    /**
     * Changes the screen by [apply] (a new language) with the old look fading out evenly over the new
     * one in every window; returns once it has faded. While a theme change spreads, applies at once.
     */
    /** [crossfade] in the screen's own scope (it outlives the dialog that asked for it). */
    fun crossfadeSoon(apply: () -> Unit) { scope.launch { crossfade(apply) } }

    suspend fun crossfade(apply: () -> Unit) {
        if (job?.isActive == true) { apply(); return }
        // Only the main window: a dialog closing meanwhile mustn't be covered by a still picture of itself.
        val shots = hosts.filter { it.withScene }.map { h -> h to scope.async { runCatching { capture(h) }.getOrNull() } }.map { (h, s) -> h to s.await() }
        fading = true
        progress.snapTo(0f)
        shots.forEach { (h, s) -> h.shot = s }
        apply()
        try {
            delay(SETTLE_MS)
            withFrameNanos { }
            progress.animateTo(1f, tween(CROSSFADE_MS, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        } finally {
            shots.forEach { (h, _) -> h.shot = null }
            fading = false
        }
    }

    /** The current theme was chosen again: a change still waiting is dropped. */
    fun dropPending() { pending = null }

    private suspend fun spread(center: Offset, apply: () -> Unit) = coroutineScope {
        // All windows at once: each picture takes a moment.
        val shots = hosts.toList().map { h -> h to async { runCatching { capture(h) }.getOrNull() } }.map { (h, s) -> h to s.await() }
        this@ThemeReveal.center = center
        instant = true
        progress.snapTo(0f)
        shots.forEach { (h, s) -> h.shot = s }
        apply()
        try {
            // The new look is built under the pictures first (the whole screen recomposes and the
            // dice get new textures), so that work doesn't eat the first frames of the drop.
            delay(SETTLE_MS)
            withFrameNanos { }
            onDrop?.invoke()
            progress.animateTo(1f, tween(REVEAL_MS, easing = REVEAL_EASING))
        } finally {
            shots.forEach { (h, _) -> h.shot = null }
            instant = false
        }
    }

    private suspend fun capture(h: Host): Shot? {
        val window = h.window ?: return null
        val decor = window.peekDecorView()?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        val content = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        if (!copy { done -> PixelCopy.request(window, content, done, Handler(Looper.getMainLooper())) }) return null
        val contentAt = -h.origin
        val view = scene?.takeIf { h.withScene && it.isAttachedToWindow && it.width > 0 && it.height > 0 }
            ?: return Shot(content.asImageBitmap(), contentAt, null, Offset.Zero)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        if (!copy { done -> PixelCopy.request(view, bitmap, done, Handler(Looper.getMainLooper())) }) {
            return Shot(content.asImageBitmap(), contentAt, null, Offset.Zero)
        }
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        return Shot(content.asImageBitmap(), contentAt, bitmap.asImageBitmap(), Offset(at[0].toFloat(), at[1].toFloat()) - h.origin)
    }

    /** Runs a PixelCopy request and waits (briefly) for it to succeed. */
    private suspend fun copy(request: (PixelCopy.OnPixelCopyFinishedListener) -> Unit): Boolean =
        withTimeoutOrNull(COPY_WAIT_MS) {
            suspendCancellableCoroutine { c ->
                runCatching { request { result -> if (c.isActive) c.resume(result == PixelCopy.SUCCESS) } }
                    .onFailure { if (c.isActive) c.resume(false) }
            }
        } == true
}

private const val REVEAL_MS = 700
private const val CROSSFADE_MS = 360
private const val SETTLE_MS = 90L
/** Starts gently and slows down long at the end, so the circle seems to flow out rather than jump. */
private val REVEAL_EASING = CubicBezierEasing(0.35f, 0f, 0.15f, 1f)
/** The soft rim of the circle. */
private val FEATHER = 28.dp
private const val COPY_WAIT_MS = 1000L

internal val LocalThemeReveal = staticCompositionLocalOf<ThemeReveal?> { null }

/** Changes the theme with the drop effect from [center] where there is one, else at once. */
internal fun ThemeReveal?.revealTheme(center: Offset, apply: () -> Unit) {
    if (this == null) apply() else change(center, apply)
}

/** Where an element is, for a theme change to spread from its middle. */
internal class CenterRef {
    var value = Offset.Zero
}

internal fun Modifier.trackCenter(ref: CenterRef) = onGloballyPositioned { c: LayoutCoordinates -> ref.value = c.boundsInWindow().center }

/** The content of a window, which the drop of a theme change spreads over ([withScene]: it holds the 3D scene). */
@Composable
internal fun Modifier.themeRevealHost(withScene: Boolean = false): Modifier {
    val reveal = LocalThemeReveal.current ?: return this
    val view = LocalView.current
    val host = remember { ThemeReveal.Host(withScene) }
    host.window = (view.parent as? DialogWindowProvider)?.window ?: view.context.findActivity()?.window
    DisposableEffect(reveal, host) {
        reveal.add(host)
        onDispose { reveal.remove(host) }
    }
    return this
        .onGloballyPositioned { host.origin = it.positionInWindow() }
        .drawWithContent {
            drawContent()
            val shot = host.shot ?: return@drawWithContent
            val c = reveal.center - host.origin
            val far = max(
                max(c.getDistance(), (c - Offset(size.width, 0f)).getDistance()),
                max((c - Offset(0f, size.height)).getDistance(), (c - Offset(size.width, size.height)).getDistance()),
            )
            val feather = FEATHER.toPx()
            // The rim grows past the far corner too, so the old look is gone completely at the end.
            val r = (far + feather) * reveal.progress.value
            if (reveal.fading) {
                // An even fade: the old texts give way to the new ones in place.
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(Rect(Offset.Zero, size), Paint().apply { alpha = 1f - reveal.progress.value })
                    shot.scene?.let { drawImage(it, shot.sceneAt) }
                    drawImage(shot.content, shot.contentAt)
                    canvas.restore()
                }
                return@drawWithContent
            }
            // The old look in a layer of its own, with the circle cut out of it; its rim fades softly.
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(Offset.Zero, size), Paint())
                shot.scene?.let { drawImage(it, shot.sceneAt) }
                drawImage(shot.content, shot.contentAt)
                if (r > 0.5f) {
                    val solid = ((r - feather) / r).coerceIn(0f, 1f)
                    drawCircle(
                        Brush.radialGradient(0f to Color.Black, solid to Color.Black, 1f to Color.Transparent, center = c, radius = r),
                        radius = r,
                        center = c,
                        blendMode = BlendMode.DstOut,
                    )
                }
                canvas.restore()
            }
        }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}