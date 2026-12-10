package com.rollthedice.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.rollthedice.R
import com.rollthedice.data.CustomTheme
import com.rollthedice.data.Settings
import com.rollthedice.render.DiceSceneColors
import com.rollthedice.render.pipColorFor

/** Theme group in the Settings palette. */
enum class ThemeGroup { DARK, MID, LIGHT }

/** Color theme: UI + die (body = the theme's tonal container, pips = its "on" color). */
data class DiceTheme(
    val id: String,
    @param:StringRes val nameRes: Int,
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
    /** For a theme the user made: its number in the list (shown as its name); 0 for the built-in ones. */
    val customNumber: Int = 0,
    /** The name the user gave the theme, if any. */
    val customName: String? = null,
) {
    val isCustom: Boolean get() = customNumber > 0

    /** The black, grey and white themes: one per group, they can't be deleted. */
    val isDefault: Boolean get() = id in DiceThemes.defaultIds.values

    fun sceneColors() = DiceSceneColors(
        background = background.toArgb(),
        body = dieBody.toArgb(),
        pip = diePip.toArgb(),
        shadow = shadow.toArgb(),
        shadowAlpha = shadowAlpha,
        lightTheme = group == ThemeGroup.LIGHT,
    )
}

/** Background, accent and die color of a built-in theme. */
private class Colors(bg: Long, accent: Long, die: Long) {
    val bg = Color(bg)
    val accent = Color(accent)
    val die = Color(die)
}

/** A built-in theme: its id, name and colors. */
private class BuiltIn(val id: String, @param:StringRes val nameRes: Int, val colors: Colors)

/**
 * The colors a group offers (built-in themes combine them, the theme editor offers them all). Each
 * row is shown in the order of the rainbow: the neutral color first, then red, orange, yellow,
 * green, teal, blue, purple and pink.
 */
private class Pool(backgrounds: List<Long>, accents: List<Long>, dice: List<Long>) {
    val backgrounds = byHue(backgrounds)
    val accents = byHue(accents)
    val dice = byHue(dice)
}

private fun byHue(colors: List<Long>) = colors.sortedBy { hueOrder(it) }

/** Where a color goes in a row: first a nearly grey one, else by its hue (reds just under 360 count as 0). */
private fun hueOrder(argb: Long): Float {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val d = max - min
    // Near greys first, from white to black.
    if (max == 0f || d / max < 0.12f) return -1000f - (r + g + b)
    val h = when (max) {
        r -> 60f * (((g - b) / d) % 6f)
        g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }.let { if (it < 0f) it + 360f else it }
    return if (h >= 345f) h - 360f else h
}

object DiceThemes {
    // First of all: the built-in themes below already take their die colors from it.
    /**
     * Colors a die of a set can have, the same twelve hues in every group, each in the group's own
     * shade (bright on dark themes, pale on mid-tones, deep on light ones), so a die keeps its hue when
     * the theme changes: red, orange, yellow, green, teal, aqua, blue, violet, grape, pink, brown, grey,
     * then white, dark grey and black (added later, so the saved indices of the others stay).
     * A set stores the index. Shades follow the Excalidraw palette (Open Color).
     */
    private val diePalettes: Map<ThemeGroup, List<Long>> = mapOf(
        ThemeGroup.DARK to listOf(
            0xFFD78082, 0xFFDDA577, 0xFFE1C879, 0xFF74B285, 0xFF5EAE9C, 0xFF63B7C4,
            0xFF799AD3, 0xFFA38FD7, 0xFFC181D1, 0xFFD8819F, 0xFFB19683, 0xFFCDCED2,
            0xFFFFFFFF, 0xFF55585E, 0xFF1B1B1D,
        ),
        ThemeGroup.MID to listOf(
            0xFFFFADAD, 0xFFFFC994, 0xFFFFE89A, 0xFFB5E8B0, 0xFF9EE6D2, 0xFFA5E4F2,
            0xFFADC8FF, 0xFFC8B8FF, 0xFFEBB5F5, 0xFFFFB3D2, 0xFFD9BFA6, 0xFFCBCDD2,
            0xFFFFFFFF, 0xFF55585E, 0xFF1B1B1D,
        ),
        ThemeGroup.LIGHT to listOf(
            0xFFC64B4B, 0xFFC7632D, 0xFFCC9F24, 0xFF408D4E, 0xFF1E7D60, 0xFF288795,
            0xFF3270A9, 0xFF7258C2, 0xFF9049A2, 0xFFAA3D63, 0xFF7D665F, 0xFF9A9DA4,
            0xFFFFFFFF, 0xFF55585E, 0xFF1B1B1D,
        ),
    )

    private val pools: Map<ThemeGroup, Pool> = mapOf(
        // Deep, nearly black backgrounds with a tint; bright accents and saturated dice.
        ThemeGroup.DARK to Pool(
            backgrounds = listOf(0xFF131315, 0xFF0F1A33, 0xFF1F1330, 0xFF0E2427, 0xFF0F2518, 0xFF2A1214, 0xFF2A1B0F, 0xFF1A1A26),
            accents = listOf(0xFFFFFFFF, 0xFFE6CD70, 0xFFE5A66C, 0xFFE98C84, 0xFFED9CC7, 0xFFC4AAF0, 0xFF90B4EB, 0xFF63C4CA, 0xFF77C795),
            dice = listOf(0xFFFFFFFF, 0xFFCDCED2, 0xFF55585E, 0xFF1B1B1D, 0xFFDDC579, 0xFFD8A076, 0xFFCD7A75, 0xFFD68BAF, 0xFFA68DD1, 0xFF7894CC, 0xFF66B2B5, 0xFF6FA987),
        ),
        // Medium backgrounds with white text: deep enough for white text to stand out clearly (at least
        // 7.5:1); pale accents and light dice keep them readable.
        ThemeGroup.MID to Pool(
            backgrounds = listOf(0xFF4E5156, 0xFF3C5172, 0xFF6A3D5C, 0xFF2F5E63, 0xFF365A41, 0xFF763A38, 0xFF764829, 0xFF58446C, 0xFF635722),
            accents = listOf(0xFFFFFFFF, 0xFFFFDDB8, 0xFFB8F1F0, 0xFFFFF2B0, 0xFFFFC6E5, 0xFFFFD2CC, 0xFFCDF3D6, 0xFFD3E2FF, 0xFFE8D9FF),
            dice = listOf(0xFFFFFFFF, 0xFFCBCDD2, 0xFF55585E, 0xFF1B1B1D, 0xFFF7C08A, 0xFFF2A9CF, 0xFF9FDCDC, 0xFFF4E08A, 0xFFF5ABA2, 0xFFAEE0BA, 0xFFAFC8F2, 0xFFD1BBF2),
        ),
        // Pale tinted backgrounds; deep accents and saturated dice.
        ThemeGroup.LIGHT to Pool(
            backgrounds = listOf(0xFFF5F5F3, 0xFFDFF3F2, 0xFFFCEDDD, 0xFFEFE7F8, 0xFFF9E6F0, 0xFFE4EDFA, 0xFFE5F2E7, 0xFFFAF3D6, 0xFFFBE8E6),
            accents = listOf(0xFF1B1B1D, 0xFF962B5A, 0xFF335C9A, 0xFF12675D, 0xFF684790, 0xFF9D5D2B, 0xFF3A713D, 0xFF9D3A34, 0xFF756115),
            dice = listOf(0xFFFFFFFF, 0xFF9A9DA4, 0xFF55585E, 0xFF1B1B1D, 0xFF39938A, 0xFFD58E57, 0xFF8662B6, 0xFFBC3768, 0xFF4875BD, 0xFF539256, 0xFFD3B03C, 0xFFC75B54),
        ),
    )

    /** The default theme of each group: black, grey and white. */
    val defaultIds: Map<ThemeGroup, String> = mapOf(ThemeGroup.DARK to "black", ThemeGroup.MID to "grey", ThemeGroup.LIGHT to "white")

    /** Per group: the plain default theme, then three that combine colors of different hues. */
    private val builtIns: Map<ThemeGroup, List<BuiltIn>> = mapOf(
        ThemeGroup.DARK to listOf(
            BuiltIn("black", R.string.theme_black, Colors(0xFF131315, 0xFFFFFFFF, 0xFFCDCED2)),
            // The three combinations of the mid-tone group, in the dark group's shades.
            BuiltIn("dark_midnight", R.string.theme_denim, Colors(0xFF0F1A33, 0xFFE5A66C, 0xFFD8A076)),
            BuiltIn("dark_sunset", R.string.theme_heather, Colors(0xFF1F1330, 0xFF63C4CA, 0xFFD68BAF)),
            BuiltIn("dark_aurora", R.string.theme_lagoon, Colors(0xFF0E2427, 0xFFE6CD70, 0xFF66B2B5)),
        ),
        ThemeGroup.MID to listOf(
            BuiltIn("grey", R.string.theme_grey, Colors(0xFF4E5156, 0xFFFFFFFF, 0xFFCBCDD2)),
            BuiltIn("mid_denim", R.string.theme_denim, Colors(0xFF3C5172, 0xFFFFDDB8, 0xFFF7C08A)),
            BuiltIn("mid_heather", R.string.theme_heather, Colors(0xFF6A3D5C, 0xFFB8F1F0, 0xFFF2A9CF)),
            BuiltIn("mid_lagoon", R.string.theme_lagoon, Colors(0xFF2F5E63, 0xFFFFF2B0, 0xFF9FDCDC)),
        ),
        ThemeGroup.LIGHT to listOf(
            BuiltIn("white", R.string.theme_white, Colors(0xFFF5F5F3, 0xFF1B1B1D, 0xFFFFFFFF)),
            // The three combinations of the mid-tone group, in the light group's shades.
            BuiltIn("light_peach", R.string.theme_denim, Colors(0xFFE4EDFA, 0xFF9D5D2B, 0xFFD58E57)),
            BuiltIn("light_lilac", R.string.theme_heather, Colors(0xFFEFE7F8, 0xFF12675D, 0xFFBC3768)),
            BuiltIn("light_mint", R.string.theme_lagoon, Colors(0xFFDFF3F2, 0xFF756115, 0xFF39938A)),
        ),
    )

    /** Every built-in theme: per group the default one, then its three color combinations. */
    val all: List<DiceTheme> = ThemeGroup.entries.flatMap { g ->
        builtIns.getValue(g).map { b -> derive(b.id, g, b.colors.bg, b.colors.accent, inPalette(g, b.colors.die)).copy(nameRes = b.nameRes) }
    }

    /** Themes of earlier versions, mapped to the closest current one. */
    private val legacyIds = mapOf(
        "graphite" to "black", "midnight" to "dark_midnight", "felt" to "dark_aurora",
        "slate" to "grey", "lavender" to "mid_heather", "sand" to "mid_denim",
        "snow" to "white", "mint" to "light_mint", "coral" to "light_peach",
        // One-color themes of the 2.0.2 test builds.
        "dark_red" to "dark_sunset", "dark_orange" to "dark_sunset", "dark_yellow" to "dark_midnight",
        "dark_green" to "dark_aurora", "dark_blue" to "dark_midnight", "dark_purple" to "dark_sunset",
        "mid_red" to "mid_heather", "mid_orange" to "mid_denim", "mid_yellow" to "mid_lagoon",
        "mid_green" to "mid_lagoon", "mid_blue" to "mid_denim", "mid_purple" to "mid_heather",
        "light_red" to "light_peach", "light_orange" to "light_peach", "light_yellow" to "light_peach",
        "light_green" to "light_mint", "light_blue" to "light_lilac", "light_purple" to "light_lilac",
    )
    /**
     * The themes to show: built-in ones (without the deleted ones, with the user's names and colors)
     * followed by the user's own. The default theme of each group is always there.
     */
    fun visible(settings: Settings?): List<DiceTheme> {
        if (settings == null) return all
        val builtIn = all.filter { it.isDefault || it.id !in settings.hiddenThemes }.map { t ->
            val o = settings.themeOverrides[t.id] ?: return@map t
            val base = if (o.hasColors) derive(t.id, t.group, Color(o.background!!), Color(o.accent!!), Color(o.die!!)).copy(nameRes = t.nameRes) else t
            base.copy(customName = o.name)
        }
        return builtIn + settings.customThemes.mapIndexed { i, c -> fromCustom(c, i + 1) }
    }

    fun byId(id: String, themes: List<DiceTheme>): DiceTheme {
        val key = legacyIds[id] ?: id
        return themes.firstOrNull { it.id == key } ?: themes.firstOrNull() ?: all.first()
    }

    /**
     * The theme to select in [group]: the one picked there most recently that still exists (and is
     * not [except]), or the group's default one.
     */
    fun lastIn(group: ThemeGroup, themes: List<DiceTheme>, lastThemes: Map<Int, List<String>>, except: String? = null): DiceTheme {
        val inGroup = themes.filter { it.group == group && it.id != except }
        return lastThemes[group.ordinal].orEmpty().firstNotNullOfOrNull { id -> inGroup.firstOrNull { it.id == id } }
            ?: inGroup.firstOrNull { it.isDefault } ?: inGroup.firstOrNull() ?: all.first { it.id == defaultIds.getValue(group) }
    }

    /**
     * Builds a whole theme from the three colors chosen: text, surface, pips and shadow follow from
     * the background and die colors, and the accent and muted text are nudged until they read well
     * on the background.
     */
    fun derive(id: String, group: ThemeGroup, background: Color, accent: Color, die: Color, number: Int = 0): DiceTheme {
        val lightText = background.luminance() < 0.35f
        val ink = if (lightText) Color.White else Color.Black
        val text = if (lightText) lerp(Color(0xFFF7F6F3), background, 0.04f) else lerp(Color(0xFF1B1B1D), background, 0.1f)
        val surface = when (group) {
            ThemeGroup.LIGHT -> lerp(background, Color.White, 0.6f)
            else -> lerp(background, Color.White, 0.07f)
        }
        // Mid-tone backgrounds sit closest to both black and white, so their muted text and accents
        // need a larger margin to stay clear.
        val mid = group == ThemeGroup.MID
        val muted = towards(lerp(text, background, if (mid) 0.3f else 0.4f), ink, background, if (mid) MID_MUTED_CONTRAST else MUTED_CONTRAST)
        // Pips of the die's own hue, dark or light (white on light themes for warm to turquoise dice).
        val pip = Color(pipColorFor(die.toArgb(), group == ThemeGroup.LIGHT))
        return DiceTheme(
            id, R.string.theme_custom,
            background = background, surface = surface,
            text = text, textMuted = muted, accent = towards(accent, ink, background, if (mid) MID_ACCENT_CONTRAST else ACCENT_CONTRAST),
            dieBody = die, diePip = pip,
            shadow = lerp(background, Color.Black, 0.8f),
            shadowAlpha = when (group) { ThemeGroup.DARK -> 0.4f; ThemeGroup.MID -> 0.34f; ThemeGroup.LIGHT -> 0.18f },
            isDark = lightText, group = group, customNumber = number,
        )
    }

    private const val MUTED_CONTRAST = 3.6f
    private const val ACCENT_CONTRAST = 3.2f
    private const val MID_MUTED_CONTRAST = 4.8f
    private const val MID_ACCENT_CONTRAST = 4.5f

    /** Moves [c] towards [ink] in small steps until its contrast with [bg] is at least [min]. */
    private fun towards(c: Color, ink: Color, bg: Color, min: Float): Color {
        var out = c
        var t = 0f
        while (contrast(out, bg) < min && t < 1f) {
            t += 0.05f
            out = lerp(c, ink, t)
        }
        return out
    }

    /** WCAG contrast ratio of two colors. */
    fun contrast(a: Color, b: Color): Float {
        val la = a.luminance() + 0.05f
        val lb = b.luminance() + 0.05f
        return if (la > lb) la / lb else lb / la
    }

    fun fromCustom(c: CustomTheme, number: Int) =
        derive(c.id, ThemeGroup.entries[c.group], Color(c.background), Color(c.accent), Color(c.die), number).copy(customName = c.name)

    /**
     * The order the set palette is shown in: the neutral colors first, from white to black (white,
     * grey, dark grey, black), then the hues and brown. Indices into [diePalette].
     */
    val diePaletteOrder: List<Int> = listOf(12, 11, 13, 14, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)

    /** The die colors of [group] for the dice of a set (see [diePalettes]). */
    fun diePalette(group: ThemeGroup): List<Color> = diePalettes.getValue(group).map { Color(it) }

    /** Body colors (ARGB, 0 for the theme's own) of dice with palette [indices] (−1: the theme's own). */
    fun tints(indices: List<Int>?, group: ThemeGroup): List<Int> {
        if (indices == null) return emptyList()
        val p = diePalettes.getValue(group)
        return indices.map { i -> p.getOrNull(i)?.toInt() ?: 0 }
    }

    /** Colors offered in the theme editor of [group]: those of its built-in themes. */
    fun backgrounds(group: ThemeGroup) = pools.getValue(group).backgrounds.map { Color(it) }
    fun accents(group: ThemeGroup) = pools.getValue(group).accents.map { Color(it) }
    /** The die colors of the theme editor: the same as for the dice of sets, in the same order. */
    fun dice(group: ThemeGroup) = diePalette(group).let { p -> diePaletteOrder.map { p[it] } }

    /** The color of [group]'s die palette nearest to [c] (built-in themes use the palette's colors). */
    private fun inPalette(group: ThemeGroup, c: Color): Color {
        // The same hue first (an orange die stays orange), then the nearest in lightness.
        fun hsv(x: Color) = FloatArray(3).also { android.graphics.Color.colorToHSV(x.toArgb(), it) }
        val h = hsv(c)
        val grey = h[1] < 0.12f
        fun d(a: Color): Float {
            val o = hsv(a)
            if ((o[1] < 0.12f) != grey) return Float.MAX_VALUE
            val dh = if (grey) 0f else minOf(kotlin.math.abs(o[0] - h[0]), 360f - kotlin.math.abs(o[0] - h[0])) / 180f
            return dh * 4f + kotlin.math.abs(a.luminance() - c.luminance())
        }
        return diePalette(group).minBy { d(it) }
    }
}

