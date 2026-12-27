package com.xfire.game.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object XFireColors {
    val ObsidianBg = Color(0xFF090D14)
    val PanelDark = Color(0xCC111824)
    val PanelSolid = Color(0xFF131B29)
    val PanelElevated = Color(0xFF1B2537)
    val BorderSubtle = Color(0xFF28354D)
    val EmberOrange = Color(0xFFFF5A1F)
    val SolarGold = Color(0xFFFFB800)
    val TacticalCyan = Color(0xFF00E5FF)
    val EmeraldHeal = Color(0xFF22C55E)
    val CrimsonAlert = Color(0xFFEF4444)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
}

private val XFireDarkColorScheme = darkColorScheme(
    primary = XFireColors.EmberOrange,
    secondary = XFireColors.TacticalCyan,
    tertiary = XFireColors.SolarGold,
    background = XFireColors.ObsidianBg,
    surface = XFireColors.PanelSolid,
    surfaceVariant = XFireColors.PanelElevated,
    onPrimary = Color.White,
    onSecondary = Color(0xFF041218),
    onBackground = XFireColors.TextPrimary,
    onSurface = XFireColors.TextPrimary,
    onSurfaceVariant = XFireColors.TextSecondary,
    error = XFireColors.CrimsonAlert,
)

@Composable
fun XFireTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = XFireDarkColorScheme,
        content = content,
    )
}

@Composable
fun XFireEmblemLogo(
    modifier: Modifier = Modifier,
    iconSize: Dp = 32.dp,
    showWordmark: Boolean = true,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.size(iconSize)) {
            val w = size.width
            val h = size.height
            val xPath = Path().apply {
                moveTo(w * 0.12f, h * 0.14f)
                lineTo(w * 0.36f, h * 0.14f)
                lineTo(w * 0.50f, h * 0.38f)
                lineTo(w * 0.64f, h * 0.14f)
                lineTo(w * 0.88f, h * 0.14f)
                lineTo(w * 0.60f, h * 0.50f)
                lineTo(w * 0.90f, h * 0.88f)
                lineTo(w * 0.64f, h * 0.88f)
                lineTo(w * 0.50f, h * 0.62f)
                lineTo(w * 0.36f, h * 0.88f)
                lineTo(w * 0.10f, h * 0.88f)
                lineTo(w * 0.40f, h * 0.50f)
                close()
            }
            drawPath(xPath, color = XFireColors.EmberOrange)
            val sparkPath = Path().apply {
                moveTo(w * 0.50f, h * 0.04f)
                lineTo(w * 0.58f, h * 0.22f)
                lineTo(w * 0.50f, h * 0.34f)
                lineTo(w * 0.42f, h * 0.22f)
                close()
            }
            drawPath(sparkPath, color = XFireColors.SolarGold)
        }
        if (showWordmark) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "X FIRE",
                color = XFireColors.TextPrimary,
                fontSize = (iconSize.value * 0.68f).sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
            )
        }
    }
}
