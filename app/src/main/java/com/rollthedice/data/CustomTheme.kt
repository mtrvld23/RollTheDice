package com.rollthedice.data

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * A color theme made by the user from three colors; the rest of the theme is derived from them.
 * @param group 0 = dark, 1 = mid-tone, 2 = light (the Settings group it was made in)
 * @param background, accent, die colors as ARGB
 * @param name the user's name, or null for the default "Custom N"
 */
data class CustomTheme(
    val id: String,
    val group: Int,
    val background: Int,
    val accent: Int,
    val die: Int,
    val name: String? = null,
) {
    fun encode(): String =
        listOf(id, group.toString(), hex(background), hex(accent), hex(die), encodeName(name)).joinToString(",")

    companion object {
        const val ID_PREFIX = "custom_"

        fun decode(s: String): CustomTheme? {
            val p = s.split(',')
            if (p.size !in 5..6 || !p[0].startsWith(ID_PREFIX)) return null
            val group = p[1].toIntOrNull()?.takeIf { it in 0..2 } ?: return null
            val colors = p.subList(2, 5).map { parseHex(it) ?: return null }
            return CustomTheme(p[0], group, colors[0], colors[1], colors[2], decodeName(p.getOrNull(5)))
        }

        fun decodeList(s: String?): List<CustomTheme> =
            (s ?: "").split(';').filter { it.isNotBlank() }.mapNotNull { decode(it) }.distinctBy { it.id }

        fun encodeList(list: List<CustomTheme>): String = list.joinToString(";") { it.encode() }
    }
}

/**
 * The user's changes to a built-in theme: a new name and/or its own three colors
 * (then the theme is derived from them like a custom one).
 */
data class ThemeOverride(
    val id: String,
    val name: String? = null,
    val background: Int? = null,
    val accent: Int? = null,
    val die: Int? = null,
) {
    val hasColors: Boolean get() = background != null && accent != null && die != null

    fun encode(): String = listOf(
        id, encodeName(name),
        background?.let(::hex) ?: "", accent?.let(::hex) ?: "", die?.let(::hex) ?: "",
    ).joinToString(",")

    companion object {
        fun decode(s: String): ThemeOverride? {
            val p = s.split(',')
            if (p.size != 5 || p[0].isBlank()) return null
            return ThemeOverride(p[0], decodeName(p[1]), parseHex(p[2]), parseHex(p[3]), parseHex(p[4]))
        }

        fun decodeMap(s: String?): Map<String, ThemeOverride> =
            (s ?: "").split(';').filter { it.isNotBlank() }.mapNotNull { decode(it) }.associateBy { it.id }

        fun encodeMap(map: Map<String, ThemeOverride>): String = map.values.joinToString(";") { it.encode() }
    }
}

private fun hex(c: Int) = "%08X".format(c)
private fun parseHex(s: String): Int? = if (s.isEmpty()) null else s.toLongOrNull(16)?.toInt()
private fun encodeName(name: String?) = name?.let { URLEncoder.encode(it, "UTF-8") } ?: ""
private fun decodeName(s: String?): String? =
    s?.takeIf { it.isNotEmpty() }?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }?.takeIf { it.isNotBlank() }
