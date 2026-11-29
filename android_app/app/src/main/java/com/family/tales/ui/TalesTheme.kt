package com.family.tales.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object TalesColors {
    val NavyDeep = Color(0xFF1E3252)
    val NavySoft = Color(0xFF2D4770)
    val WarmGold = Color(0xFFE09F3E)
    val WarmGoldSoft = Color(0xFFFFF3DC)
    val CreamBg = Color(0xFFFAF6F0)
    val CardWhite = Color(0xFFFFFFFF)
    val InkPrimary = Color(0xFF1B2432)
    val InkSecondary = Color(0xFF5D6B7E)
    val DividerSoft = Color(0xFFE7DFD3)
    val SuccessGreen = Color(0xFF2D8A68)
}

private val TalesColorScheme = lightColorScheme(
    primary = TalesColors.NavyDeep,
    onPrimary = Color.White,
    primaryContainer = TalesColors.WarmGoldSoft,
    onPrimaryContainer = TalesColors.NavyDeep,
    secondary = TalesColors.WarmGold,
    onSecondary = TalesColors.NavyDeep,
    background = TalesColors.CreamBg,
    onBackground = TalesColors.InkPrimary,
    surface = TalesColors.CardWhite,
    onSurface = TalesColors.InkPrimary,
    surfaceVariant = Color(0xFFF1EAE0),
    onSurfaceVariant = TalesColors.InkSecondary,
)

@Composable
fun TalesTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = TalesColorScheme,
        content = content,
    )
}
