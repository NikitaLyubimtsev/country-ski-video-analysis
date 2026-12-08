package com.skicoach.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

val Lime = Color(0xFFB8F53D)
val LimeDim = Color(0xFF8FC42A)
val Ice = Color(0xFF6EE7F9)
val Ink = Color(0xFF0E1116)
val CardBg = Color(0xFF171D25)
val CardAlt = Color(0xFF1F2731)
val TextPrimary = Color(0xFFE9EFF6)
val TextMuted = Color(0xFF93A1B0)
val Danger = Color(0xFFFF6B6B)
val Warn = Color(0xFFFFB35C)
val Success = Color(0xFF7BE495)

private val SkiColors = darkColorScheme(
    primary = Lime,
    onPrimary = Color(0xFF14200A),
    primaryContainer = Color(0xFF2C3D12),
    onPrimaryContainer = Color(0xFFD9FFA0),
    secondary = Ice,
    onSecondary = Color(0xFF00252B),
    secondaryContainer = Color(0xFF0E3A42),
    onSecondaryContainer = Color(0xFFB7F5FF),
    tertiary = Warn,
    onTertiary = Color(0xFF2B1600),
    background = Ink,
    onBackground = TextPrimary,
    surface = Ink,
    onSurface = TextPrimary,
    surfaceVariant = CardBg,
    onSurfaceVariant = TextMuted,
    outline = Color(0xFF3A4552),
    outlineVariant = Color(0xFF28323D),
    error = Danger,
    onError = Color(0xFF2B0000),
)

private val SkiTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.4.sp,
    ),
)

private val SkiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun SkiCoachTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SkiColors,
        typography = SkiTypography,
        shapes = SkiShapes,
        content = content,
    )
}
