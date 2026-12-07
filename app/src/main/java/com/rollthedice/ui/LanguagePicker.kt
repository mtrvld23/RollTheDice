package com.rollthedice.ui

import androidx.appcompat.app.AppCompatDelegate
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
 * The language the UI is actually shown in. On first launch this is the system language
 * if supported; otherwise resources come from values/ (English).
 */
@Composable
fun currentLanguage(): AppLanguage = AppLanguages.forLanguage(LocalConfiguration.current.locales[0].language)

/**
 * Language selection via the per-app language API: Android 13+ stores it itself (and shows it
 * in the system app settings); on older versions AppCompat stores it.
 */
fun applyLanguage(language: AppLanguage) {
    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(language.tag))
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
    LaunchedEffect(picked) {
        if (picked) {
            delay(CLOSE_DELAY_MS)
            onDismiss()
        }
    }
    DialogCard(theme, onDismiss) {
        Caption(caption, theme)
        Spacer(Modifier.height(16.dp))
        Column(Modifier.verticalScroll(rememberScrollState())) {
            AppLanguages.all.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { lang ->
                        LanguageTile(lang, lang.tag == chosen, theme, Modifier.weight(1f)) {
                            if (picked) return@LanguageTile
                            picked = true
                            if (lang.tag != chosen) {
                                chosen = lang.tag
                                onSelect(lang)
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

private const val CLOSE_DELAY_MS = 280L

@Composable
private fun LanguageTile(lang: AppLanguage, selected: Boolean, theme: DiceTheme, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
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
