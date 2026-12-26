package com.rea.stream.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val StreamRed = Color(0xFFFF0033)
val StreamBackground = Color(0xFF0F0F0F)
val StreamSurface = Color(0xFF181818)
val StreamSurfaceElevated = Color(0xFF272727)
val StreamTextPrimary = Color(0xFFF1F1F1)
val StreamTextSecondary = Color(0xFFAAAAAA)
val StreamOutline = Color(0xFF2E2E2E)

private val StreamDarkColors = darkColorScheme(
    primary = StreamRed,
    onPrimary = Color.White,
    secondary = StreamTextPrimary,
    onSecondary = StreamBackground,
    background = StreamBackground,
    onBackground = StreamTextPrimary,
    surface = StreamSurface,
    onSurface = StreamTextPrimary,
    surfaceVariant = StreamSurfaceElevated,
    onSurfaceVariant = StreamTextSecondary,
    outline = StreamOutline,
)

private val StreamTypography = Typography(
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        lineHeight = 16.sp,
    ),
)

@Composable
fun StreamTubeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StreamDarkColors,
        typography = StreamTypography,
        content = content,
    )
}
