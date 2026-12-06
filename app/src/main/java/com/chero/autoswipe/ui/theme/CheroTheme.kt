package com.chero.autoswipe.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Pure Monochrome on White surface & ink tokens
val CheroBg = Color(0xFFFFFFFF)
val CheroSurface = Color(0xFFF4F5F7)
val CheroSurfaceHigh = Color(0xFFEBEEF2)
val CheroOutline = Color(0xFFE4E7EC)
val CheroOutlineStrong = Color(0xFFD0D5DD)
val CheroInkPrimary = Color(0xFF14161A)
val CheroInkSecondary = Color(0xFF555B66) // 6.8:1 contrast on #FFFFFF
val CheroInkMuted = Color(0xFF6B7280)     // 4.8:1 contrast on #FFFFFF

// Semantic tokens strictly reserved for live service status indicators
val StatusActive = Color(0xFF15803D)
val StatusTimer = Color(0xFFB45309)
val StatusCooldown = Color(0xFF0369A1)
val StatusOff = Color(0xFFB91C1C)

private val CheroLightScheme = lightColorScheme(
    primary = CheroInkPrimary,
    onPrimary = CheroBg,
    primaryContainer = CheroSurfaceHigh,
    onPrimaryContainer = CheroInkPrimary,
    secondary = CheroInkSecondary,
    onSecondary = CheroBg,
    secondaryContainer = CheroSurfaceHigh,
    onSecondaryContainer = CheroInkPrimary,
    tertiary = CheroInkSecondary,
    onTertiary = CheroBg,
    background = CheroBg,
    onBackground = CheroInkPrimary,
    surface = CheroBg,
    onSurface = CheroInkPrimary,
    surfaceVariant = CheroSurface,
    onSurfaceVariant = CheroInkSecondary,
    outline = CheroOutlineStrong,
    outlineVariant = CheroOutline,
    error = StatusOff,
    onError = CheroBg
)

@Composable
fun CheroTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = CheroLightScheme,
        typography = CheroTypography,
        content = content
    )
}
