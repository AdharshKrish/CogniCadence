package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalReaderPalette = staticCompositionLocalOf {
    readerPaletteFor(ReaderThemeMode.OBSIDIAN_OLED)
}

private val OledColorScheme = darkColorScheme(
    primary = AmberLuminous,
    onPrimary = Color(0xFF140D02),
    primaryContainer = Color(0xFF332106),
    onPrimaryContainer = AmberSoft,
    secondary = CyberCyan,
    onSecondary = Color(0xFF021926),
    secondaryContainer = Color(0xFF0A2A3B),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = EmeraldSignal,
    onTertiary = Color(0xFF032116),
    background = OledBackground,
    onBackground = OledInk,
    surface = OledSurface,
    onSurface = OledInk,
    surfaceVariant = OledSurfaceContainer,
    onSurfaceVariant = OledInkSecondary,
    surfaceContainerLowest = OledBackground,
    surfaceContainerLow = OledSurface,
    surfaceContainer = OledSurfaceContainer,
    surfaceContainerHigh = OledSurfaceElevated,
    surfaceContainerHighest = Color(0xFF222B3D),
    outline = OledOutline,
    outlineVariant = Color(0xFF1B2331),
    error = RoseAlert,
    onError = Color(0xFF2B0606)
)

private val PaperColorScheme = lightColorScheme(
    primary = PaperAccent,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF6DFC1),
    onPrimaryContainer = Color(0xFF3D2000),
    secondary = Color(0xFF0369A1),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD6ECF8),
    onSecondaryContainer = Color(0xFF082F49),
    tertiary = Color(0xFF0F766E),
    onTertiary = Color(0xFFFFFFFF),
    background = PaperBackground,
    onBackground = PaperInk,
    surface = PaperSurface,
    onSurface = PaperInk,
    surfaceVariant = PaperSurfaceContainer,
    onSurfaceVariant = PaperInkSecondary,
    surfaceContainerLowest = PaperSurfaceElevated,
    surfaceContainerLow = PaperBackground,
    surfaceContainer = PaperSurface,
    surfaceContainerHigh = PaperSurfaceContainer,
    surfaceContainerHighest = Color(0xFFDFD5BE),
    outline = PaperOutline,
    outlineVariant = Color(0xFFE0D7C3),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF)
)

private val SlateColorScheme = darkColorScheme(
    primary = CyberCyan,
    onPrimary = Color(0xFF031926),
    primaryContainer = Color(0xFF0E3449),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = AmberSoft,
    onSecondary = Color(0xFF1E1302),
    secondaryContainer = Color(0xFF362409),
    onSecondaryContainer = AmberSoft,
    tertiary = EmeraldSignal,
    onTertiary = Color(0xFF032116),
    background = SlateBackground,
    onBackground = SlateInk,
    surface = SlateSurface,
    onSurface = SlateInk,
    surfaceVariant = SlateSurfaceContainer,
    onSurfaceVariant = SlateInkSecondary,
    surfaceContainerLowest = Color(0xFF0D1118),
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurfaceContainer,
    surfaceContainerHigh = SlateSurfaceElevated,
    surfaceContainerHighest = Color(0xFF303E54),
    outline = SlateOutline,
    outlineVariant = Color(0xFF263244),
    error = RoseAlert,
    onError = Color(0xFF2B0606)
)

@Composable
fun CadenceTheme(
    themeMode: ReaderThemeMode = ReaderThemeMode.OBSIDIAN_OLED,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        ReaderThemeMode.OBSIDIAN_OLED -> OledColorScheme
        ReaderThemeMode.WARM_PAPER -> PaperColorScheme
        ReaderThemeMode.NORDIC_SLATE -> SlateColorScheme
    }
    val readerPalette = readerPaletteFor(themeMode)

    CompositionLocalProvider(LocalReaderPalette provides readerPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CadenceTypography,
            content = content
        )
    }
}
