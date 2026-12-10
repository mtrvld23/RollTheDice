package com.rollthedice.ui

import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rollthedice.R

private const val REPO_URL = "https://github.com/mtrvld23/RollTheDice"
private const val REPO_LABEL = "github.com/mtrvld23/RollTheDice"
private const val DEVELOPER = "mtrvld23"

/** The app icon (a die showing five) in the colours of the current theme. */
@Composable
fun AppIcon(theme: DiceTheme, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val corner = CornerRadius(s * 0.23f)
        drawRoundRect(theme.dieBody, size = Size(s, s), cornerRadius = corner)
        // A thin outline keeps a light die visible on a light background.
        drawRoundRect(theme.textMuted.copy(alpha = 0.35f), size = Size(s, s), cornerRadius = corner, style = Stroke(s * 0.04f))
        val r = s * 0.09f
        listOf(0.3f to 0.3f, 0.7f to 0.3f, 0.5f to 0.5f, 0.3f to 0.7f, 0.7f to 0.7f).forEach { (x, y) ->
            drawCircle(theme.diePip, r, Offset(s * x, s * y))
        }
    }
}

/** About the app: icon, name, version, developer, a link to the GitHub repository and the license. */
@Composable
fun AboutDialog(theme: DiceTheme, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    val uriHandler = LocalUriHandler.current
    DialogCard(theme, onDismiss) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            TossingAppIcon(theme)
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.app_name), color = theme.text, fontSize = 22.sp, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.about_tagline), color = theme.textMuted, fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.about_version, version), color = theme.textMuted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(22.dp))
        Caption(stringResource(R.string.about_developer), theme)
        Spacer(Modifier.height(4.dp))
        Text(DEVELOPER, color = theme.text, fontSize = 16.sp)
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, theme.textMuted.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                .clickable(role = Role.Button) { runCatching { uriHandler.openUri(REPO_URL) } }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.about_source), color = theme.text, fontSize = 15.sp)
                Text(REPO_LABEL, color = theme.accent, fontSize = 13.sp, maxLines = 1)
            }
            Spacer(Modifier.width(10.dp))
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = theme.textMuted, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.about_license), color = theme.textMuted, fontSize = 12.sp)
        Spacer(Modifier.height(20.dp))
        OutlineButton(stringResource(R.string.close), theme, onDismiss)
    }
}

private fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"

/**
 * The app icon of the About dialog: a tap tosses it like the dice of the theme sample. It hops up,
 * turns over and lands with a small bounce; more taps while it is in the air keep it up and spinning.
 */
@Composable
private fun TossingAppIcon(theme: DiceTheme) {
    val lift = remember { Animatable(0f) }
    val turn = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val description = stringResource(R.string.app_name)
    fun toss() {
        scope.launch {
            launch {
                turn.animateTo(turn.targetValue + TOSS_TURN, tween(TOSS_MS, easing = FastOutSlowInEasing))
                // Settled: the same face up, without a jump.
                turn.snapTo(turn.value % 360f)
            }
            lift.animateTo(1f, tween(TOSS_MS / 2, easing = LinearOutSlowInEasing))
            lift.animateTo(0f, tween(TOSS_MS / 2, easing = FastOutLinearInEasing))
            lift.animateTo(0.12f, tween(110, easing = LinearOutSlowInEasing))
            lift.animateTo(0f, tween(130, easing = FastOutLinearInEasing))
        }
    }
    AppIcon(
        theme,
        Modifier
            .size(64.dp)
            .graphicsLayer {
                translationY = -lift.value * TOSS_HEIGHT.toPx()
                rotationZ = turn.value
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = description,
                onClick = ::toss,
            ),
    )
}

private const val TOSS_MS = 760
private const val TOSS_TURN = 720f
private val TOSS_HEIGHT = 26.dp