package com.xfire.game.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xfire.game.progression.ProgressionCatalog
import com.xfire.game.ui.AppCoordinatorUiState
import com.xfire.game.ui.GameDestination
import com.xfire.game.ui.components.PerformanceTelemetryPill
import com.xfire.game.ui.components.StatBarRow
import com.xfire.game.ui.components.TacticalPanel
import com.xfire.game.ui.components.XFireActionButton
import com.xfire.game.ui.theme.XFireColors
import com.xfire.game.ui.theme.XFireEmblemLogo

@Composable
fun MainMenuScreen(
    state: AppCoordinatorUiState,
    onNavigate: (GameDestination) -> Unit,
    onQuickPlay: () -> Unit,
    onDismissCrashNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val operative = ProgressionCatalog.operativeById(state.progression.selectedOperativeId)
    val claimableMissions = ProgressionCatalog.missions.count { m ->
        (state.progression.missionProgress[m.id] ?: 0) >= m.targetCount &&
            m.id !in state.progression.claimedMissionIds
    }
    val claimableRewards = ProgressionCatalog.rewardTiers.count { t ->
        state.progression.level >= t.level && t.level !in state.progression.claimedRewardLevels
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(Color(0xD8090D14), Color(0x55090D14), Color(0xCC090D14)),
                ),
            )
            .safeDrawingPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                XFireEmblemLogo(iconSize = 30.dp)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.settings.showPerformanceOverlay) {
                        PerformanceTelemetryPill(perf = state.perfSnapshot)
                    }
                    Surface(
                        color = XFireColors.PanelDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, XFireColors.BorderSubtle),
                        modifier = Modifier.clickable { onNavigate(GameDestination.PROFILE_SETTINGS) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.Person, contentDescription = "Profile", tint = XFireColors.TacticalCyan, modifier = Modifier.size(16.dp))
                            Text(
                                text = "${state.profile.callsign} · LV ${state.progression.level}",
                                color = XFireColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Surface(
                        color = Color(0xCC291D0B),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, XFireColors.SolarGold.copy(alpha = 0.55f)),
                    ) {
                        Text(
                            text = "${state.progression.credits} XC",
                            color = XFireColors.SolarGold,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    Surface(
                        color = XFireColors.PanelDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, XFireColors.BorderSubtle),
                        modifier = Modifier.clickable { onNavigate(GameDestination.PROFILE_SETTINGS) },
                    ) {
                        Icon(
                            Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = XFireColors.TextPrimary,
                            modifier = Modifier.padding(7.dp).size(18.dp),
                        )
                    }
                }
            }

            if (state.pendingCrashRecovery != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Surface(
                    color = Color(0xDD3F1515),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, XFireColors.CrimsonAlert),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Recovered safely after previous error (${state.pendingCrashRecovery.exceptionType}). Switched to Low 4GB-safe preset.",
                            color = XFireColors.TextPrimary,
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissCrashNotice) {
                            Text("OK", color = XFireColors.SolarGold, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                TacticalPanel(
                    modifier = Modifier.weight(1.05f).fillMaxHeight(),
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        ) {
                            Text(
                                text = "SOLARA ARCHIPELAGO",
                                color = XFireColors.TacticalCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.5.sp,
                            )
                            Text(
                                text = operative.name,
                                color = XFireColors.TextPrimary,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Black,
                            )
                            Text(
                                text = "${operative.roleTitle} · ${operative.passiveBonusLabel}",
                                color = XFireColors.SolarGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            StatBarRow(
                                label = "Rank: ${state.progression.rankTitle}",
                                value = state.progression.xpIntoCurrentLevel.toFloat(),
                                maxValue = state.progression.xpRequiredPerLevel.toFloat(),
                                valueLabel = "${state.progression.xpIntoCurrentLevel}/${state.progression.xpRequiredPerLevel} XP",
                                barColor = XFireColors.TacticalCyan,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Active Mode: ${state.selectedMode.title}",
                                color = XFireColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = state.selectedMode.subtitle,
                                color = XFireColors.TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        XFireActionButton(
                            label = "PLAY NOW",
                            subtitle = "Enter 3D Battle Lobby",
                            icon = Icons.Rounded.PlayArrow,
                            accentColor = XFireColors.EmberOrange,
                            onClick = onQuickPlay,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1.35f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MenuTileCard(
                            title = "3D Lobby",
                            subtitle = "Squad, Mode & Drop",
                            icon = Icons.Rounded.Groups,
                            accent = XFireColors.EmberOrange,
                            onClick = { onNavigate(GameDestination.LOBBY) },
                            modifier = Modifier.weight(1f),
                        )
                        MenuTileCard(
                            title = "Operatives",
                            subtitle = "${state.progression.unlockedOperativeIds.size}/3 Unlocked · Skins",
                            icon = Icons.Rounded.Shield,
                            accent = XFireColors.TacticalCyan,
                            onClick = { onNavigate(GameDestination.OPERATIVES) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MenuTileCard(
                            title = "Inventory & Armory",
                            subtitle = "6 Weapons & Finishes",
                            icon = Icons.Rounded.Inventory2,
                            accent = Color(0xFF38BDF8),
                            onClick = { onNavigate(GameDestination.ARMORY) },
                            modifier = Modifier.weight(1f),
                        )
                        MenuTileCard(
                            title = "Missions",
                            subtitle = if (claimableMissions > 0) "$claimableMissions Ready to Claim!" else "Daily & Career Ops",
                            icon = Icons.AutoMirrored.Rounded.Assignment,
                            accent = if (claimableMissions > 0) XFireColors.EmeraldHeal else XFireColors.SolarGold,
                            onClick = { onNavigate(GameDestination.MISSIONS_REWARDS) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MenuTileCard(
                            title = "Rewards Pass",
                            subtitle = if (claimableRewards > 0) "$claimableRewards Tier Reward Ready!" else "7 Supply Tiers",
                            icon = Icons.Rounded.CardGiftcard,
                            accent = if (claimableRewards > 0) XFireColors.EmeraldHeal else Color(0xFFA855F7),
                            onClick = { onNavigate(GameDestination.MISSIONS_REWARDS) },
                            modifier = Modifier.weight(1f),
                        )
                        MenuTileCard(
                            title = "Profile & Settings",
                            subtitle = "${state.settings.graphicsPreset.label} · ${state.settings.fpsTarget.fps} FPS · ${state.settings.weatherCondition.label}",
                            icon = Icons.Rounded.Settings,
                            accent = Color(0xFF94A3B8),
                            onClick = { onNavigate(GameDestination.PROFILE_SETTINGS) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuTileCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        color = XFireColors.PanelDark,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                color = accent.copy(alpha = 0.16f),
                shape = RoundedCornerShape(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = accent,
                    modifier = Modifier.padding(8.dp).size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = XFireColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = XFireColors.TextSecondary,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
