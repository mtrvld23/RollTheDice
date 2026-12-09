package com.rollthedice.ui

import androidx.annotation.StringRes
import com.rollthedice.R
import com.rollthedice.game.GameEvent
import com.rollthedice.game.Rank

/**
 * Bridges game logic (text-free keys) and localized strings.
 * The logic in game/ stays pure and testable; texts live in res/values-xx.
 */
@StringRes
fun rankTitleRes(rank: Rank): Int = when (rank.key) {
    "novice" -> R.string.rank_novice
    "amateur" -> R.string.rank_amateur
    "player" -> R.string.rank_player
    "connoisseur" -> R.string.rank_connoisseur
    "master" -> R.string.rank_master
    "veteran" -> R.string.rank_veteran
    "expert" -> R.string.rank_expert
    "grandmaster" -> R.string.rank_grandmaster
    "legend" -> R.string.rank_legend
    "lord" -> R.string.rank_lord
    else -> R.string.rank_god
}

@StringRes
fun achievementTitleRes(event: GameEvent): Int = when (event) {
    GameEvent.MAX_FACE -> R.string.ach_max_title
    GameEvent.MIN_FACE -> R.string.ach_min_title
    GameEvent.DOUBLE -> R.string.ach_double_title
    GameEvent.TRIPLE -> R.string.ach_triple_title
    GameEvent.QUAD -> R.string.ach_quad_title
    GameEvent.LADDER -> R.string.ach_ladder_title
    GameEvent.FULL_SET -> R.string.ach_full_set_title
    GameEvent.OPPOSITES -> R.string.ach_opposites_title
    GameEvent.RESPIN -> R.string.ach_respin_title
    GameEvent.SET_JACKPOT -> R.string.ach_set_jackpot_title
    GameEvent.SET_UNISON -> R.string.ach_set_unison_title
    GameEvent.SET_STRAIGHT -> R.string.ach_set_straight_title
    GameEvent.SET_FULL_TABLE -> R.string.ach_set_full_table_title
    GameEvent.SET_BIG_HAND -> R.string.ach_set_big_hand_title
}

@StringRes
fun achievementDescRes(event: GameEvent): Int = when (event) {
    GameEvent.MAX_FACE -> R.string.ach_max_desc
    GameEvent.MIN_FACE -> R.string.ach_min_desc
    GameEvent.DOUBLE -> R.string.ach_double_desc
    GameEvent.TRIPLE -> R.string.ach_triple_desc
    GameEvent.QUAD -> R.string.ach_quad_desc
    GameEvent.LADDER -> R.string.ach_ladder_desc
    GameEvent.FULL_SET -> R.string.ach_full_set_desc
    GameEvent.OPPOSITES -> R.string.ach_opposites_desc
    GameEvent.RESPIN -> R.string.ach_respin_desc
    GameEvent.SET_JACKPOT -> R.string.ach_set_jackpot_desc
    GameEvent.SET_UNISON -> R.string.ach_set_unison_desc
    GameEvent.SET_STRAIGHT -> R.string.ach_set_straight_desc
    GameEvent.SET_FULL_TABLE -> R.string.ach_set_full_table_desc
    GameEvent.SET_BIG_HAND -> R.string.ach_set_big_hand_desc
}

/** UI language: BCP 47 tag, short button label and native name. */
data class AppLanguage(val tag: String, val code: String, val nativeName: String)

object AppLanguages {
    val all = listOf(
        AppLanguage("ru", "RU", "Русский"),
        AppLanguage("en", "EN", "English"),
        AppLanguage("de", "DE", "Deutsch"),
        AppLanguage("fr", "FR", "Français"),
        AppLanguage("es", "ES", "Español"),
        AppLanguage("it", "IT", "Italiano"),
        AppLanguage("ar", "AR", "العربية"),
        AppLanguage("hi", "HI", "हिन्दी"),
        AppLanguage("zh-CN", "ZH", "中文"),
        AppLanguage("ko", "KO", "한국어"),
        AppLanguage("ja", "JA", "日本語"),
    )

    /** A supported language for the locale, otherwise English. */
    fun forLanguage(language: String): AppLanguage =
        all.firstOrNull { it.tag.substringBefore('-') == language } ?: all[1]
}
