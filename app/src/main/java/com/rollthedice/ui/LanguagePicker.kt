package com.rollthedice.ui

import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.background
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.appcompat.app.AppCompatDelegate
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat

/**
 * The app language as Compose state: the single source of truth for the UI.
 *
 * `null` means "not chosen in this session": the UI follows the activity configuration, which at
 * startup already carries the stored per-app language (or the system language). Once the user picks
 * a language, it is set here synchronously on the main thread, so every text recomposes at once.
 * This matters below Android 13: there AppCompat swaps the resources but Compose is not told about
 * it, so without this state the UI would only update on the next unrelated recomposition.
 */
object AppLocale {
    var selected: AppLanguage? by mutableStateOf(null)
        private set

    /** Applies [language] in the UI right away and persists it through the per-app language API. */
    fun apply(language: AppLanguage) {
        selected = language
        // Android 13+ stores it itself (and shows it in the system app settings); on older versions
        // AppCompat stores it. MainActivity handles the resulting config change without recreation.
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
    }
}

/**
 * The language the UI is shown in. On first launch this is the system language if supported;
 * otherwise resources come from values/ (English).
 */
@Composable
fun currentLanguage(): AppLanguage =
    AppLocale.selected ?: AppLanguages.forLanguage(LocalConfiguration.current.locales[0].language)

fun applyLanguage(language: AppLanguage) = AppLocale.apply(language)

/**
 * Provides [LocalConfiguration], [LocalContext] resources and [LocalLayoutDirection] for the chosen
 * app language, so stringResource()/pluralStringResource() pick it up immediately on every API level.
 * Dialogs have their own window and composition locals, so each dialog wraps its content in this too.
 */
@Composable
fun LocalizedContent(content: @Composable () -> Unit) {
    val language = AppLocale.selected
    val baseContext = LocalContext.current
    val baseConfig = LocalConfiguration.current
    val baseDirection = LocalLayoutDirection.current
    // The provider is always present (even before a language is picked), so the first switch
    // doesn't change the composition structure and nothing below it (the 3D view) is recreated.
    val config = remember(baseConfig, language) {
        if (language == null) baseConfig else {
            val locale = Locale.forLanguageTag(language.tag)
            Configuration(baseConfig).apply {
                setLocale(locale)
                setLayoutDirection(locale)
            }
        }
    }
    val context = remember(baseContext, config) {
        if (config === baseConfig) baseContext else LocalizedContext(baseContext, config)
    }
    val direction = when {
        language == null -> baseDirection
        config.layoutDirection == View.LAYOUT_DIRECTION_RTL -> LayoutDirection.Rtl
        else -> LayoutDirection.Ltr
    }
    // The layout is designed for a fixed text size: the system font scale doesn't enlarge it.
    val baseDensity = LocalDensity.current
    val density = remember(baseDensity) { Density(baseDensity.density, 1f) }
    CompositionLocalProvider(
        LocalConfiguration provides config,
        LocalDensity provides density,
        LocalContext provides context,
        LocalLayoutDirection provides direction,
        content = content,
    )
}

/** Keeps the original (activity) context for everything except resources, which use [config]. */
private class LocalizedContext(base: Context, config: Configuration) : ContextWrapper(base) {
    private val localizedResources: Resources = base.createConfigurationContext(config).resources
    override fun getResources(): Resources = localizedResources
}
/**
 * Language picker: native language names as tiles in two columns.
 * The tapped tile is highlighted at once; the language is applied in place (MainActivity handles
 * locale changes without being recreated), so the texts behind switch live and the dialog
 * closes a moment later. The caption comes from the main screen, whose resources switch first.
 */
@Composable
fun LanguagePickerDialog(theme: DiceTheme, caption: String, selected: AppLanguage, onSelect: (AppLanguage) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember { mutableStateOf(selected.tag) }
    var picked by remember { mutableStateOf(false) }
    val reveal = LocalThemeReveal.current
    // The language chosen is applied once the dialog has folded away.
    var pending by remember { mutableStateOf<AppLanguage?>(null) }
    DialogCard(theme, onDismiss = {
        pending?.let { lang -> if (reveal != null) reveal.crossfadeSoon { onSelect(lang) } else onSelect(lang) }
        onDismiss()
    }) {
        val close = LocalDialogClose.current

        Caption(caption, theme)
        Spacer(Modifier.height(16.dp))
        val scroll = rememberScrollState()
        Column(Modifier.fadingEdges(scroll, vertical = true).verticalScroll(scroll)) {
            AppLanguages.all.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { lang ->
                        LanguageTile(lang, lang.tag == chosen, theme, Modifier.weight(1f)) {
                            if (picked) return@LanguageTile
                            picked = true
                            // The dialog folds away first, as it appeared but backwards, untouched by
                            // the new language; then the texts behind change over (the old ones fading
                            // out over the new ones).
                            close()
                            if (lang.tag != chosen) {
                                chosen = lang.tag
                                pending = lang
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}



@Composable
private fun LanguageTile(lang: AppLanguage, selected: Boolean, theme: DiceTheme, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    // The chosen language also gets a light fill, like the theme picked in the settings.
    val fill by animateColorAsState(theme.textMuted.copy(alpha = if (selected) 0.14f else 0f), tween(200), label = "languageFill")
    Box(
        modifier
            .clip(shape)
            .background(fill)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) theme.accent else theme.textMuted.copy(alpha = 0.25f),
                shape,
            )
            .clickable(onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 14.dp, horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            lang.nativeName,
            color = if (selected) theme.text else theme.textMuted,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
