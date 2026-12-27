package com.xfire.game.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xfire.game.ui.theme.XFireColors
import com.xfire.game.ui.theme.XFireEmblemLogo

@Composable
fun LoadingScreen(
    progress: Float,
    statusText: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(XFireColors.ObsidianBg, Color(0xFF101828), XFireColors.ObsidianBg),
                ),
            )
            .padding(24.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 520.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            XFireEmblemLogo(iconSize = 52.dp)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "SOLARA ARCHIPELAGO · TACTICAL BATTLE ROYALE",
                color = XFireColors.TacticalCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            )
            Spacer(modifier = Modifier.height(28.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = XFireColors.EmberOrange,
                trackColor = XFireColors.PanelElevated,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = statusText, color = XFireColors.TextSecondary, fontSize = 12.sp)
                Text(
                    text = "${(progress * 100).toInt()}%",
                    color = XFireColors.SolarGold,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = "TIP: Cross the Twin Bridges or flank via Helios Depot containers to secure Mk2 armor.",
            color = XFireColors.TextSecondary,
            fontSize = 11.sp,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}
