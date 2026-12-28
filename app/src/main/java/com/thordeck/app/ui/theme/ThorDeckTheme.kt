package com.thordeck.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object OledColors {
    // True black & low-luminance warm charcoal matte surfaces for OLED longevity
    val TrueBlack = Color(0xFF000000)
    val BarSurface = Color(0xFF0D0F13)
    val TileSurface = Color(0xFF12151B)
    val EmptyTileSurface = Color(0xFF090A0D)
    val TileBorder = Color(0xFF232730)
    val TextPrimary = Color(0xFFF3F4F6)
    val TextSecondary = Color(0xFF949AA6)

    // Classic Super Famicom / New 3DS Retro Rainbow button accents (OLED-tuned)
    val RetroRed = Color(0xFFEF4756)
    val RetroYellow = Color(0xFFF5C242)
    val RetroGreen = Color(0xFF34C77B)
    val RetroBlue = Color(0xFF4A90F5)
    val RetroSilver = Color(0xFFA6AEBC)

    val RetroRainbow = listOf(RetroRed, RetroYellow, RetroGreen, RetroBlue)
}

private val OledDarkColorScheme = darkColorScheme(
    primary = OledColors.RetroGreen,
    onPrimary = Color(0xFF042213),
    primaryContainer = Color(0xFF123022),
    onPrimaryContainer = Color(0xFFA6F4C5),
    secondary = OledColors.RetroBlue,
    onSecondary = Color(0xFF061B3A),
    secondaryContainer = Color(0xFF142642),
    onSecondaryContainer = Color(0xFFC7E0FF),
    tertiary = OledColors.RetroYellow,
    onTertiary = Color(0xFF2E2000),
    background = OledColors.TrueBlack,
    onBackground = OledColors.TextPrimary,
    surface = OledColors.BarSurface,
    onSurface = OledColors.TextPrimary,
    surfaceVariant = OledColors.TileSurface,
    onSurfaceVariant = OledColors.TextSecondary,
    outline = Color(0xFF363C4A),
    outlineVariant = OledColors.TileBorder,
    error = OledColors.RetroRed,
    onError = Color(0xFF3A070D)
)

@Composable
fun ThorDeckTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OledDarkColorScheme,
        content = content
    )
}
