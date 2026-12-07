package com.rollthedice.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.MilitaryTech
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import com.rollthedice.game.Rank

/** A distinct icon per rank, from a sprout for a novice up to the sun for the top rank. */
fun rankIcon(rank: Rank): ImageVector = when (rank.key) {
    "novice" -> Icons.Rounded.Eco
    "amateur" -> Icons.Rounded.Casino
    "player" -> Icons.Rounded.SportsEsports
    "connoisseur" -> Icons.Rounded.School
    "master" -> Icons.Rounded.Star
    "veteran" -> Icons.Rounded.Shield
    "expert" -> Icons.Rounded.Bolt
    "grandmaster" -> Icons.Rounded.MilitaryTech
    "legend" -> Icons.Rounded.AutoAwesome
    "lord" -> Icons.Rounded.Diamond
    else -> Icons.Rounded.WbSunny
}
