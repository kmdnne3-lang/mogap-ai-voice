package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = StudioCyan,
    onPrimary = Color(0xFF04131A),
    primaryContainer = Color(0xFF0C3442),
    onPrimaryContainer = Color(0xFFA5F3FC),
    secondary = StudioViolet,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFF281C4D),
    onSecondaryContainer = Color(0xFFDDD6FE),
    tertiary = StudioGold,
    onTertiary = Color(0xFF1F1400),
    tertiaryContainer = Color(0xFF3E2B07),
    onTertiaryContainer = Color(0xFFFDE68A),
    background = StudioObsidian,
    onBackground = StudioOnDark,
    surface = StudioSurface,
    onSurface = StudioOnDark,
    surfaceVariant = StudioSurfaceHigh,
    onSurfaceVariant = StudioOnDarkMuted,
    surfaceContainerLowest = StudioObsidian,
    surfaceContainerLow = Color(0xFF0C111C),
    surfaceContainer = StudioSurface,
    surfaceContainerHigh = StudioSurfaceHigh,
    surfaceContainerHighest = StudioSurfaceHighest,
    outline = StudioOutline,
    outlineVariant = StudioOutlineSoft,
    error = StudioRose,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF4C0D1D),
    onErrorContainer = Color(0xFFFFD6DF)
)

private val LightColorScheme = lightColorScheme(
    primary = LightCyan,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCFFAFE),
    onPrimaryContainer = Color(0xFF083344),
    secondary = LightViolet,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDE9FE),
    onSecondaryContainer = Color(0xFF2E1065),
    tertiary = LightGold,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = LightCanvas,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightOnSurfaceMuted,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8FAFC),
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = LightSurfaceHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineSoft,
    error = LightRose,
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE4E6),
    onErrorContainer = Color(0xFF881337)
)

val MogapShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

data class StudioExtras(
    val success: Color,
    val warning: Color,
    val isDark: Boolean
)

val LocalStudioExtras = staticCompositionLocalOf {
    StudioExtras(success = StudioEmerald, warning = StudioGold, isDark = true)
}

@Composable
fun MogapVoiceTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extras = if (darkTheme) {
        StudioExtras(success = StudioEmerald, warning = StudioGold, isDark = true)
    } else {
        StudioExtras(success = LightEmerald, warning = LightGold, isDark = false)
    }

    CompositionLocalProvider(LocalStudioExtras provides extras) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MogapTypography,
            shapes = MogapShapes,
            content = content
        )
    }
}
