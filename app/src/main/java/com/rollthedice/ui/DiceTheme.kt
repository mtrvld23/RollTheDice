package com.rollthedice.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.rollthedice.R
import com.rollthedice.render.DiceSceneColors

/** Theme group in the Settings palette. */
enum class ThemeGroup { DARK, MID, LIGHT }

/** Color theme: UI + die (body = the theme's tonal container, pips = its "on" color). */
data class DiceTheme(
    val id: String,
    @StringRes val nameRes: Int,
    val background: Color,
    val surface: Color,
    val text: Color,
    val textMuted: Color,
    val accent: Color,
    val dieBody: Color,
    val diePip: Color,
    val shadow: Color,
    val shadowAlpha: Float,
    val isDark: Boolean,
    val group: ThemeGroup,
) {
    fun sceneColors() = DiceSceneColors(
        background = background.toArgb(),
        body = dieBody.toArgb(),
        pip = diePip.toArgb(),
        shadow = shadow.toArgb(),
        shadowAlpha = shadowAlpha,
    )
}

object DiceThemes {
    val all = listOf(
        DiceTheme(
            "graphite", R.string.theme_graphite,
            background = Color(0xFF16171A), surface = Color(0xFF202226),
            text = Color(0xFFEDEDED), textMuted = Color(0xFF8A8D93), accent = Color(0xFFFFFFFF),
            dieBody = Color(0xFFE4E4E7), diePip = Color(0xFF2A2B2F),
            shadow = Color(0xFF000000), shadowAlpha = 0.42f, isDark = true, group = ThemeGroup.DARK,
        ),
        DiceTheme(
            "snow", R.string.theme_snow,
            background = Color(0xFFF3F2EF), surface = Color(0xFFFFFFFF),
            text = Color(0xFF1B1B1D), textMuted = Color(0xFF8C8C90), accent = Color(0xFF1B1B1D),
            dieBody = Color(0xFFFFFFFF), diePip = Color(0xFF2E2E31),
            shadow = Color(0xFF3A3530), shadowAlpha = 0.16f, isDark = false, group = ThemeGroup.LIGHT,
        ),
        DiceTheme(
            "midnight", R.string.theme_midnight,
            background = Color(0xFF0F1626), surface = Color(0xFF18223A),
            text = Color(0xFFE6E9F2), textMuted = Color(0xFF7D88A6), accent = Color(0xFFE9C46A),
            dieBody = Color(0xFF34426A), diePip = Color(0xFFF2D48A),
            shadow = Color(0xFF000000), shadowAlpha = 0.4f, isDark = true, group = ThemeGroup.DARK,
        ),
        DiceTheme(
            "mint", R.string.theme_mint,
            background = Color(0xFFE4EFEA), surface = Color(0xFFF3F8F5),
            text = Color(0xFF1F3A33), textMuted = Color(0xFF6E8B82), accent = Color(0xFF2A9D8F),
            dieBody = Color(0xFFBDE7DD), diePip = Color(0xFF0E4A40),
            shadow = Color(0xFF1F3A33), shadowAlpha = 0.18f, isDark = false, group = ThemeGroup.LIGHT,
        ),
        DiceTheme(
            "coral", R.string.theme_coral,
            background = Color(0xFFFBEDE7), surface = Color(0xFFFFF7F3),
            text = Color(0xFF3B2420), textMuted = Color(0xFFA07C73), accent = Color(0xFFE76F51),
            dieBody = Color(0xFFFFD9CD), diePip = Color(0xFF6B2412),
            shadow = Color(0xFF5A2A1E), shadowAlpha = 0.18f, isDark = false, group = ThemeGroup.LIGHT,
        ),
        DiceTheme(
            "felt", R.string.theme_felt,
            background = Color(0xFF0F3D2E), surface = Color(0xFF15503D),
            text = Color(0xFFF1EDE3), textMuted = Color(0xFF9BBFAF), accent = Color(0xFFF1EDE3),
            dieBody = Color(0xFFEDE8DC), diePip = Color(0xFF15503D),
            shadow = Color(0xFF000000), shadowAlpha = 0.36f, isDark = true, group = ThemeGroup.DARK,
        ),
        // Mid-tones: medium-light background, light text (primary text contrast ≥ 4.5:1).
        DiceTheme(
            "slate", R.string.theme_slate,
            background = Color(0xFF56606E), surface = Color(0xFF626D7C),
            text = Color(0xFFF2F4F7), textMuted = Color(0xFFC3CAD4), accent = Color(0xFFB9D5F3),
            dieBody = Color(0xFFCBD7E6), diePip = Color(0xFF2B394B),
            shadow = Color(0xFF1A2029), shadowAlpha = 0.34f, isDark = true, group = ThemeGroup.MID,
        ),
        DiceTheme(
            "lavender", R.string.theme_lavender,
            background = Color(0xFF6E6484), surface = Color(0xFF7A7091),
            text = Color(0xFFF6F2FB), textMuted = Color(0xFFD5CDE2), accent = Color(0xFFE6D6FF),
            dieBody = Color(0xFFDDD0F3), diePip = Color(0xFF3D3157),
            shadow = Color(0xFF231C30), shadowAlpha = 0.34f, isDark = true, group = ThemeGroup.MID,
        ),
        DiceTheme(
            "sand", R.string.theme_sand,
            background = Color(0xFF7D6E5A), surface = Color(0xFF897A66),
            text = Color(0xFFFCF7EF), textMuted = Color(0xFFE2D7C6), accent = Color(0xFFF4DAA8),
            dieBody = Color(0xFFF2E4C9), diePip = Color(0xFF5A4630),
            shadow = Color(0xFF2B2117), shadowAlpha = 0.34f, isDark = true, group = ThemeGroup.MID,
        ),
    )

    /** Themes by group in display order: dark, mid-tone, light. */
    val byGroup: List<List<DiceTheme>> get() = ThemeGroup.entries.map { g -> all.filter { it.group == g } }

    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all.first()
}
