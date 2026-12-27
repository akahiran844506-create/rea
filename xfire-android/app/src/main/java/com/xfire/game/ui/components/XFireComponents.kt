package com.xfire.game.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xfire.game.performance.PerformanceSnapshot
import com.xfire.game.ui.theme.XFireColors
import java.util.Locale

@Composable
fun XFireActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    accentColor: Color = XFireColors.EmberOrange,
    enabled: Boolean = true,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (enabled) 0.25f else 0.08f)),
        colors = ButtonDefaults.buttonColors(
            containerColor = accentColor,
            disabledContainerColor = Color(0xFF334155),
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = label.uppercase(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
fun TacticalPanel(
    modifier: Modifier = Modifier,
    borderColor: Color = XFireColors.BorderSubtle,
    backgroundColor: Color = XFireColors.PanelDark,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        color = backgroundColor,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(contentPadding),
            content = content,
        )
    }
}

@Composable
fun StatBarRow(
    label: String,
    value: Float,
    maxValue: Float,
    valueLabel: String,
    barColor: Color,
    modifier: Modifier = Modifier,
) {
    val fraction = (value / maxValue.coerceAtLeast(1f)).coerceIn(0f, 1f)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, color = XFireColors.TextSecondary, fontSize = 11.sp)
            Text(text = valueLabel, color = XFireColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(modifier = Modifier.height(3.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF0F172A)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(barColor),
            )
        }
    }
}

@Composable
fun PerformanceTelemetryPill(
    perf: PerformanceSnapshot,
    modifier: Modifier = Modifier,
) {
    val fpsColor = when {
        perf.fps >= 50f -> XFireColors.EmeraldHeal
        perf.fps >= 32f -> XFireColors.SolarGold
        else -> XFireColors.CrimsonAlert
    }
    Surface(
        modifier = modifier,
        color = Color(0xBB090D14),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, XFireColors.BorderSubtle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${perf.fps.toInt()} FPS (${String.format(Locale.US, "%.1f", perf.frameTimeMs)}ms)",
                color = fpsColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "${perf.usedHeapMb}/${perf.maxHeapMb}MB",
                color = if (perf.lowMemoryWarning) XFireColors.CrimsonAlert else XFireColors.TextSecondary,
                fontSize = 10.sp,
            )
            Text(
                text = "${perf.renderWidthPx}x${perf.renderHeightPx} · ${perf.drawCalls}dc",
                color = XFireColors.TextSecondary,
                fontSize = 10.sp,
            )
        }
    }
}
