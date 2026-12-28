package com.ferry.transfer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class FerryColors(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val border: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val track: Color,
    val segment: Color,
    val segOn: Color,
    val sheet: Color,
    val overlay: Color,
    val warn: Color,
    val warnSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val toastBg: Color,
    val toastText: Color,
)

val LightFerryColors = FerryColors(
    dark = false,
    bg = Color(0xFFF7F7F5),
    card = Color(0xFFF1F1EF),
    border = Color(0xFFE4E4E1),
    text = Color(0xFF1B1B1B),
    text2 = Color(0xFF6B6B68),
    text3 = Color(0xFF8F8F8B),
    accent = Color(0xFF0E6F6B),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE2EFEE),
    track = Color(0xFFDFDFDB),
    segment = Color(0xFFE5E5E1),
    segOn = Color(0xFFFFFFFF),
    sheet = Color(0xFFFAFAF8),
    overlay = Color(0x52000000),
    warn = Color(0xFF946200),
    warnSoft = Color(0xFFFBF1D6),
    danger = Color(0xFFB3261E),
    dangerSoft = Color(0xFFF9E7E4),
    toastBg = Color(0xFF2C2C2A),
    toastText = Color(0xFFFFFFFF),
)

val DarkFerryColors = FerryColors(
    dark = true,
    bg = Color(0xFF141413),
    card = Color(0xFF222220),
    border = Color(0xFF343432),
    text = Color(0xFFF2F2F0),
    text2 = Color(0xFFA3A39F),
    text3 = Color(0xFF7D7D79),
    accent = Color(0xFF3FA9A2),
    onAccent = Color(0xFF06201E),
    accentSoft = Color(0xFF173735),
    track = Color(0xFF3B3B38),
    segment = Color(0xFF2C2C2A),
    segOn = Color(0xFF3D3D3A),
    sheet = Color(0xFF1D1D1B),
    overlay = Color(0x94000000),
    warn = Color(0xFFE0B252),
    warnSoft = Color(0xFF352B12),
    danger = Color(0xFFF07C71),
    dangerSoft = Color(0xFF3A201D),
    toastBg = Color(0xFFF2F2F0),
    toastText = Color(0xFF1B1B1B),
)

val LocalFerryColors = staticCompositionLocalOf { LightFerryColors }

object FerryTheme {
    val colors: FerryColors
        @Composable get() = LocalFerryColors.current
}

@Composable
fun FerryTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (darkTheme) DarkFerryColors else LightFerryColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.bg,
            onBackground = colors.text,
            surface = colors.sheet,
            onSurface = colors.text,
            surfaceVariant = colors.card,
            onSurfaceVariant = colors.text2,
            outline = colors.border,
            error = colors.danger,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.bg,
            onBackground = colors.text,
            surface = colors.sheet,
            onSurface = colors.text,
            surfaceVariant = colors.card,
            onSurfaceVariant = colors.text2,
            outline = colors.border,
            error = colors.danger,
        )
    }
    CompositionLocalProvider(LocalFerryColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}