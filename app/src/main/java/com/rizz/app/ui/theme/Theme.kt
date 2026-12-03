package com.rizz.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ObsidianBg = Color(0xFF0A0A0E)
val SurfaceDark = Color(0xFF14141B)
val CardElevated = Color(0xFF1D1D26)
val LuxuryGold = Color(0xFFE5B85C)
val CrimsonAccent = Color(0xFFD93848)
val TextPrimary = Color(0xFFF5F5F7)
val TextMuted = Color(0xFF8E8E9E)

private val RizzColorScheme = darkColorScheme(
    primary = LuxuryGold,
    secondary = CrimsonAccent,
    background = ObsidianBg,
    surface = SurfaceDark,
    onPrimary = ObsidianBg,
    onBackground = TextPrimary,
    onSurface = TextPrimary
)

@Composable
fun RizzTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RizzColorScheme,
        content = content
    )
}