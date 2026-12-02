package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Brand & Studio Accents
val AmberLuminous = Color(0xFFF5A623)
val AmberSoft = Color(0xFFFFC45C)
val AmberDark = Color(0xFFB4690E)
val CyberCyan = Color(0xFF38BDF8)
val CyberCyanMuted = Color(0xFF0EA5E9)
val EmeraldSignal = Color(0xFF34D399)
val RoseAlert = Color(0xFFF87171)

// Obsidian OLED Palette (Default for Galaxy S26 AMOLED)
val OledBackground = Color(0xFF000000)
val OledSurface = Color(0xFF0B0F17)
val OledSurfaceContainer = Color(0xFF121722)
val OledSurfaceElevated = Color(0xFF1A2130)
val OledOutline = Color(0xFF283244)
val OledInk = Color(0xFFE8E4DC)
val OledInkSecondary = Color(0xFF94A3B8)
val OledInkDimmed = Color(0xFF566173)
val OledCodeBg = Color(0xFF0D131F)

// Warm Paper Palette (Daytime E-Reader Comfort)
val PaperBackground = Color(0xFFF6F1E7)
val PaperSurface = Color(0xFFEEE7D8)
val PaperSurfaceContainer = Color(0xFFE7DEC9)
val PaperSurfaceElevated = Color(0xFFFDFBF6)
val PaperOutline = Color(0xFFD2C7B0)
val PaperInk = Color(0xFF1F1C18)
val PaperInkSecondary = Color(0xFF5E564B)
val PaperInkDimmed = Color(0xFF968C7D)
val PaperCodeBg = Color(0xFFE9E2D2)
val PaperAccent = Color(0xFFC26D08)

// Nordic Slate Palette (Low-Glare Technical Mode)
val SlateBackground = Color(0xFF121720)
val SlateSurface = Color(0xFF18202C)
val SlateSurfaceContainer = Color(0xFF1F2937)
val SlateSurfaceElevated = Color(0xFF273345)
val SlateOutline = Color(0xFF36455A)
val SlateInk = Color(0xFFE2E8F0)
val SlateInkSecondary = Color(0xFF94A3B8)
val SlateInkDimmed = Color(0xFF5E6D82)
val SlateCodeBg = Color(0xFF0F141C)

enum class ReaderThemeMode(val displayName: String) {
    OBSIDIAN_OLED("Obsidian OLED"),
    WARM_PAPER("Warm Paper"),
    NORDIC_SLATE("Nordic Slate")
}

data class ReaderPalette(
    val mode: ReaderThemeMode,
    val isDark: Boolean,
    val canvasBackground: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val outline: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkDimmed: Color,
    val accent: Color,
    val secondaryAccent: Color,
    val sentenceHighlightBg: Color,
    val wordHighlightBg: Color,
    val wordHighlightInk: Color,
    val codeBackground: Color,
    val codeInk: Color
)

fun readerPaletteFor(mode: ReaderThemeMode): ReaderPalette = when (mode) {
    ReaderThemeMode.OBSIDIAN_OLED -> ReaderPalette(
        mode = mode,
        isDark = true,
        canvasBackground = OledBackground,
        surface = OledSurfaceContainer,
        surfaceElevated = OledSurfaceElevated,
        outline = OledOutline,
        inkPrimary = OledInk,
        inkSecondary = OledInkSecondary,
        inkDimmed = OledInkDimmed,
        accent = AmberLuminous,
        secondaryAccent = CyberCyan,
        sentenceHighlightBg = AmberLuminous.copy(alpha = 0.11f),
        wordHighlightBg = AmberLuminous.copy(alpha = 0.34f),
        wordHighlightInk = Color(0xFFFFFAF0),
        codeBackground = OledCodeBg,
        codeInk = Color(0xFFBAE6FD)
    )

    ReaderThemeMode.WARM_PAPER -> ReaderPalette(
        mode = mode,
        isDark = false,
        canvasBackground = PaperBackground,
        surface = PaperSurface,
        surfaceElevated = PaperSurfaceElevated,
        outline = PaperOutline,
        inkPrimary = PaperInk,
        inkSecondary = PaperInkSecondary,
        inkDimmed = PaperInkDimmed,
        accent = PaperAccent,
        secondaryAccent = Color(0xFF0369A1),
        sentenceHighlightBg = PaperAccent.copy(alpha = 0.11f),
        wordHighlightBg = PaperAccent.copy(alpha = 0.30f),
        wordHighlightInk = Color(0xFF14110D),
        codeBackground = PaperCodeBg,
        codeInk = Color(0xFF1E3A5F)
    )

    ReaderThemeMode.NORDIC_SLATE -> ReaderPalette(
        mode = mode,
        isDark = true,
        canvasBackground = SlateBackground,
        surface = SlateSurfaceContainer,
        surfaceElevated = SlateSurfaceElevated,
        outline = SlateOutline,
        inkPrimary = SlateInk,
        inkSecondary = SlateInkSecondary,
        inkDimmed = SlateInkDimmed,
        accent = CyberCyan,
        secondaryAccent = AmberSoft,
        sentenceHighlightBg = CyberCyan.copy(alpha = 0.12f),
        wordHighlightBg = CyberCyan.copy(alpha = 0.32f),
        wordHighlightInk = Color(0xFFFFFFFF),
        codeBackground = SlateCodeBg,
        codeInk = Color(0xFF7DD3FC)
    )
}
