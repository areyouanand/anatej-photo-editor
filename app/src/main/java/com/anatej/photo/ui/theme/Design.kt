package com.anatej.photo.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Single, cohesive darkroom palette used across the app. */
object Pal {
    val Bg = Color(0xFF0B0C0F)
    val Surface = Color(0xFF14161C)
    val Surface2 = Color(0xFF1B1E26)
    val Surface3 = Color(0xFF232732)
    val Line = Color(0xFF2B303C)
    val Text = Color(0xFFF4F2EC)
    val TextDim = Color(0xFF9AA0AD)
    val Accent = Color(0xFFF1A45C)
    val AccentInk = Color(0xFF1C1207)
    val AccentSoft = Color(0xFF3B2A18)
    val Good = Color(0xFF7BD898)
    val Danger = Color(0xFFFF6E6E)
    val Scrim = Color(0xCC000000)
}

private val AnatejScheme = darkColorScheme(
    primary = Pal.Accent,
    onPrimary = Pal.AccentInk,
    secondary = Pal.Accent,
    onSecondary = Pal.AccentInk,
    background = Pal.Bg,
    onBackground = Pal.Text,
    surface = Pal.Surface,
    onSurface = Pal.Text,
    surfaceVariant = Pal.Surface2,
    onSurfaceVariant = Pal.TextDim,
    outline = Pal.Line,
    error = Pal.Danger,
    onError = Pal.AccentInk
)

private val AnatejType = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.6).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 31.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 17.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 9.5.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.9.sp
    )
)

@Composable
fun AnatejTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AnatejScheme,
        typography = AnatejType,
        content = content
    )
}
