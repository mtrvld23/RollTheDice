package com.rollthedice.ui

import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.composed
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A one-line text field drawn as a light strip with the text (no outline, no accent): the style of
 * every field where the user types a name. [onDone] runs on the keyboard's Done key.
 */
@Composable
internal fun LightField(
    value: TextFieldValue,
    onValue: (TextFieldValue) -> Unit,
    placeholder: String,
    theme: DiceTheme,
    modifier: Modifier = Modifier,
    height: Dp = 48.dp,
    fontSize: TextUnit = 16.sp,
    maxLength: Int = 40,
    onDone: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (focused) FocusedField.bounds = null } }
    BasicTextField(
        value = value,
        onValueChange = { if (it.text.length <= maxLength) onValue(it) },
        singleLine = true,
        textStyle = TextStyle(color = theme.text, fontSize = fontSize, fontWeight = FontWeight.Medium),
        cursorBrush = SolidColor(theme.text),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier
            .onGloballyPositioned { if (focused) FocusedField.bounds = it.boundsInWindow() }
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) FocusedField.bounds = null
            },
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(height)
                    .clip(RoundedCornerShape(12.dp))
                    .background(theme.textMuted.copy(alpha = 0.1f))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.text.isEmpty()) Text(placeholder, color = theme.textMuted, fontSize = fontSize, maxLines = 1)
                inner()
            }
        },
    )
}

/**
 * Runs an action only once the keyboard is gone: it is put away first, then the action (which may fold
 * the screen around the field) runs, so the two don't move at the same time. Without a keyboard the
 * action runs at once.
 */
@Composable
internal fun rememberKeyboardFirst(): (() -> Unit) -> Unit {
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    return remember(ime, density, keyboard, focus, scope) {
        { action ->
            if (ime.getBottom(density) == 0) {
                focus.clearFocus()
                action()
            } else {
                keyboard?.hide()
                scope.launch {
                    withTimeoutOrNull(KEYBOARD_WAIT_MS) { snapshotFlow { ime.getBottom(density) }.first { it == 0 } }
                    focus.clearFocus()
                    action()
                }
            }
        }
    }
}

private const val KEYBOARD_WAIT_MS = 700L

/** Waits until the keyboard is gone (at most [KEYBOARD_WAIT_MS]). */
private suspend fun awaitKeyboardGone(ime: WindowInsets, density: androidx.compose.ui.unit.Density) {
    withTimeoutOrNull(KEYBOARD_WAIT_MS) { snapshotFlow { ime.getBottom(density) }.first { it == 0 } }
}

/** Where the field being typed in is on screen (in its window), if one is. */
private object FocusedField {
    var bounds: Rect? = null
}

/**
 * A tap anywhere outside the field being typed in puts the keyboard away (and takes the focus off the
 * field; what was typed stays). It only looks at taps: what was tapped still gets them, and a drag or a
 * scroll doesn't count.
 */
internal fun Modifier.keyboardAwayOnTapOutside(): Modifier = composed {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val hiding = remember { arrayOfNulls<Job>(1) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { origin = it.positionInWindow() }
        .pointerInput(keyboard, focus) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // A new touch stops a hide on its way (the field may be tapped again meanwhile).
                hiding[0]?.cancel()
                val field = FocusedField.bounds ?: return@awaitEachGesture
                if (field.contains(down.position + origin)) return@awaitEachGesture
                val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
                if ((up.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                // The keyboard slides away first; the field loses the focus only once it is gone.
                // Taking the focus at once would cut the keyboard's input short, and the system then
                // drops it in one frame instead of sliding it down.
                keyboard?.hide()
                hiding[0] = scope.launch { awaitKeyboardGone(ime, density); focus.clearFocus() }
            }
        }
}