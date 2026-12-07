package com.chero.autoswipe.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.chero.autoswipe.data.AppThemeMode

// Static monochrome fallback tokens (Android 8-11 or when Dynamic Color is turned off)
val CheroBg = Color(0xFFFFFFFF)
val CheroSurface = Color(0xFFF4F5F7)
val CheroSurfaceHigh = Color(0xFFEBEEF2)
val CheroOutline = Color(0xFFE4E7EC)
val CheroOutlineStrong = Color(0xFFD0D5DD)
val CheroInkPrimary = Color(0xFF14161A)
val CheroInkSecondary = Color(0xFF555B66) // 6.8:1 contrast on #FFFFFF
val CheroInkMuted = Color(0xFF6B7280)     // 4.8:1 contrast on #FFFFFF

// Dark monochrome fallback tokens
private val CheroDarkBg = Color(0xFF111318)
private val CheroDarkSurfaceLow = Color(0xFF191C22)
private val CheroDarkSurface = Color(0xFF20242C)
private val CheroDarkSurfaceHigh = Color(0xFF2A2F3A)
private val CheroDarkSurfaceHighest = Color(0xFF343B48)
private val CheroDarkOutline = Color(0xFF2E3440)
private val CheroDarkOutlineStrong = Color(0xFF475061)
private val CheroDarkInkPrimary = Color(0xFFF2F4F7)
private val CheroDarkInkSecondary = Color(0xFFB4BCC9) // 8.9:1 contrast on #111318

// Light semantic tokens (kept exported for compatibility where referenced)
val StatusActive = Color(0xFF15803D)
val StatusTimer = Color(0xFFB45309)
val StatusCooldown = Color(0xFF0369A1)
val StatusOff = Color(0xFFB91C1C)

@Immutable
data class CheroSemanticColors(
    val active: Color,
    val timer: Color,
    val cooldown: Color,
    val off: Color,
    val scrim: Color
)

private val LightSemanticColors = CheroSemanticColors(
    active = StatusActive,
    timer = StatusTimer,
    cooldown = StatusCooldown,
    off = StatusOff,
    scrim = Color(0x8014161A)
)

private val DarkSemanticColors = CheroSemanticColors(
    active = Color(0xFF4ADE80),
    timer = Color(0xFFFBBF24),
    cooldown = Color(0xFF38BDF8),
    off = Color(0xFFF87171),
    scrim = Color(0xA6000000)
)

val LocalCheroSemanticColors = staticCompositionLocalOf { LightSemanticColors }

val MaterialTheme.cheroSemanticColors: CheroSemanticColors
    @Composable
    @ReadOnlyComposable
    get() = LocalCheroSemanticColors.current

private val CheroMonochromeLightScheme = lightColorScheme(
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
    tertiaryContainer = CheroSurfaceHigh,
    onTertiaryContainer = CheroInkPrimary,
    background = CheroBg,
    onBackground = CheroInkPrimary,
    surface = CheroBg,
    onSurface = CheroInkPrimary,
    surfaceVariant = CheroSurface,
    onSurfaceVariant = CheroInkSecondary,
    surfaceContainerLowest = CheroBg,
    surfaceContainerLow = CheroSurface,
    surfaceContainer = CheroSurface,
    surfaceContainerHigh = CheroSurfaceHigh,
    surfaceContainerHighest = Color(0xFFE2E6EC),
    outline = CheroOutlineStrong,
    outlineVariant = CheroOutline,
    inverseSurface = CheroInkPrimary,
    inverseOnSurface = CheroBg,
    inversePrimary = Color(0xFFE5E7EB),
    error = StatusOff,
    onError = CheroBg,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D)
)

private val CheroMonochromeDarkScheme = darkColorScheme(
    primary = CheroDarkInkPrimary,
    onPrimary = CheroDarkBg,
    primaryContainer = CheroDarkSurfaceHigh,
    onPrimaryContainer = CheroDarkInkPrimary,
    secondary = CheroDarkInkSecondary,
    onSecondary = CheroDarkBg,
    secondaryContainer = CheroDarkSurfaceHigh,
    onSecondaryContainer = CheroDarkInkPrimary,
    tertiary = CheroDarkInkSecondary,
    onTertiary = CheroDarkBg,
    tertiaryContainer = CheroDarkSurfaceHigh,
    onTertiaryContainer = CheroDarkInkPrimary,
    background = CheroDarkBg,
    onBackground = CheroDarkInkPrimary,
    surface = CheroDarkBg,
    onSurface = CheroDarkInkPrimary,
    surfaceVariant = CheroDarkSurface,
    onSurfaceVariant = CheroDarkInkSecondary,
    surfaceContainerLowest = Color(0xFF0C0E12),
    surfaceContainerLow = CheroDarkSurfaceLow,
    surfaceContainer = CheroDarkSurface,
    surfaceContainerHigh = CheroDarkSurfaceHigh,
    surfaceContainerHighest = CheroDarkSurfaceHighest,
    outline = CheroDarkOutlineStrong,
    outlineVariant = CheroDarkOutline,
    inverseSurface = CheroDarkInkPrimary,
    inverseOnSurface = CheroDarkBg,
    inversePrimary = CheroInkPrimary,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1515),
    onErrorContainer = Color(0xFFFEE2E2)
)

@Composable
fun resolveCheroDarkTheme(themeMode: AppThemeMode): Boolean {
    return when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
}

fun supportsDynamicColor(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

@Composable
fun CheroTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val darkTheme = resolveCheroDarkTheme(themeMode)
    val context = LocalContext.current

    val colorScheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> CheroMonochromeDarkScheme
        else -> CheroMonochromeLightScheme
    }

    val semanticColors = if (darkTheme) DarkSemanticColors else LightSemanticColors

    CompositionLocalProvider(LocalCheroSemanticColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CheroTypography,
            content = content
        )
    }
}
