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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.inventory.WeaponSlotKind
import com.xfire.game.performance.FpsTarget
import com.xfire.game.performance.GraphicsQualityPreset
import com.xfire.game.performance.ResolutionScaleOption
import com.xfire.game.progression.ProgressionCatalog
import java.util.Locale
import com.xfire.game.settings.TimeOfDay
import com.xfire.game.settings.WeatherCondition
import com.xfire.game.ui.AppCoordinatorUiState
import com.xfire.game.ui.components.StatBarRow
import com.xfire.game.ui.components.TacticalPanel
import com.xfire.game.ui.theme.XFireColors

@Composable
private fun ScreenHeader(
    title: String,
    credits: Int,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                color = XFireColors.PanelDark,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, XFireColors.BorderSubtle),
                modifier = Modifier.clickable(onClick = onBack),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = XFireColors.TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("BACK", color = XFireColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(title, color = XFireColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
        }
        Surface(
            color = Color(0xCC291D0B),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, XFireColors.SolarGold.copy(alpha = 0.55f)),
        ) {
            Text(
                text = "$credits XC",
                color = XFireColors.SolarGold,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
fun OperativesScreen(
    state: AppCoordinatorUiState,
    onBack: () -> Unit,
    onSelectOrUnlockOperative: (String) -> Unit,
    onSelectOrUnlockSkin: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0x99090D14))
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        ScreenHeader("OPERATIVES & TACTICAL SKINS", state.progression.credits, onBack)
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TacticalPanel(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Text("X FIRE OPERATIVES", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProgressionCatalog.operatives.forEach { op ->
                        val unlocked = op.id in state.progression.unlockedOperativeIds
                        val selected = op.id == state.progression.selectedOperativeId
                        Surface(
                            color = if (selected) Color(op.primaryColorHex).copy(alpha = 0.18f) else XFireColors.PanelElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (selected) Color(op.primaryColorHex) else XFireColors.BorderSubtle),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${op.name} · ${op.roleTitle}", color = XFireColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(op.passiveBonusLabel, color = XFireColors.SolarGold, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Text(op.bio, color = XFireColors.TextSecondary, fontSize = 10.sp)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = { onSelectOrUnlockOperative(op.id) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) XFireColors.EmeraldHeal else XFireColors.EmberOrange,
                                    ),
                                ) {
                                    Text(
                                        text = when {
                                            selected -> "ACTIVE"
                                            unlocked -> "EQUIP"
                                            else -> "${op.unlockCostCredits} XC"
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            TacticalPanel(modifier = Modifier.weight(0.95f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Text("ARMOR SKINS (LIVE 3D PREVIEW)", color = XFireColors.SolarGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProgressionCatalog.skins.forEach { skin ->
                        val unlocked = skin.id in state.progression.unlockedSkinIds
                        val selected = skin.id == state.progression.selectedSkinId
                        Surface(
                            color = if (selected) Color(skin.trimColorHex).copy(alpha = 0.2f) else XFireColors.PanelElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (selected) Color(skin.trimColorHex) else XFireColors.BorderSubtle),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .background(Color(skin.armorColorHex), RoundedCornerShape(6.dp)),
                                    )
                                    Column {
                                        Text(skin.name, color = XFireColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text(if (unlocked) "Unlocked" else "${skin.unlockCostCredits} XC", color = XFireColors.TextSecondary, fontSize = 10.sp)
                                    }
                                }
                                Button(onClick = { onSelectOrUnlockSkin(skin.id) }) {
                                    Text(
                                        text = when {
                                            selected -> "EQUIPPED"
                                            unlocked -> "EQUIP"
                                            else -> "UNLOCK"
                                        },
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArmoryScreen(
    state: AppCoordinatorUiState,
    onBack: () -> Unit,
    onSelectPrimaryWeapon: (String) -> Unit,
    onSelectOrUnlockFinish: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xBB090D14))
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        ScreenHeader("INVENTORY & ARMORY", state.progression.credits, onBack)
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TacticalPanel(modifier = Modifier.weight(1.15f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Text("X FIRE ARSENAL (PRIMARY DROP LOADOUT)", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WeaponCatalog.allWeapons.forEach { w ->
                        val isPrimarySelected = w.id == state.progression.preferredPrimaryWeaponId
                        Surface(
                            color = if (isPrimarySelected) Color(w.accentColorHex).copy(alpha = 0.16f) else XFireColors.PanelElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (isPrimarySelected) Color(w.accentColorHex) else XFireColors.BorderSubtle),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${w.name} (${w.categoryLabel})", color = XFireColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        Text("${w.ammoType.label} · Mag ${w.magazineSize} · ${w.description}", color = XFireColors.TextSecondary, fontSize = 10.sp)
                                    }
                                    if (w.slotKind == WeaponSlotKind.PRIMARY) {
                                        Button(onClick = { onSelectPrimaryWeapon(w.id) }) {
                                            Text(if (isPrimarySelected) "EQUIPPED" else "SELECT", fontSize = 10.sp)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(modifier = Modifier.weight(1f)) {
                                        StatBarRow("Damage", w.damagePerPellet * w.pelletsPerShot, 90f, "${(w.damagePerPellet * w.pelletsPerShot).toInt()}", XFireColors.EmberOrange)
                                    }
                                    Box(modifier = Modifier.weight(1f)) {
                                        StatBarRow("Range", w.effectiveRangeMeters, 240f, "${w.effectiveRangeMeters.toInt()}m", XFireColors.TacticalCyan)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            TacticalPanel(modifier = Modifier.weight(0.85f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Text("WEAPON FINISHES", color = XFireColors.SolarGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProgressionCatalog.weaponFinishes.forEach { fin ->
                        val unlocked = fin.id in state.progression.unlockedWeaponFinishIds
                        val selected = fin.id == state.progression.selectedWeaponFinishId
                        Surface(
                            color = if (selected) Color(fin.accentColorHex).copy(alpha = 0.2f) else XFireColors.PanelElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (selected) Color(fin.accentColorHex) else XFireColors.BorderSubtle),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(fin.name, color = XFireColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(if (unlocked) "Unlocked" else "${fin.unlockCostCredits} XC", color = XFireColors.TextSecondary, fontSize = 10.sp)
                                }
                                Button(onClick = { onSelectOrUnlockFinish(fin.id) }) {
                                    Text(if (selected) "EQUIPPED" else if (unlocked) "EQUIP" else "UNLOCK", fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MissionsAndRewardsScreen(
    state: AppCoordinatorUiState,
    onBack: () -> Unit,
    onClaimMission: (String) -> Unit,
    onClaimRewardTier: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xD8090D14))
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        ScreenHeader("MISSIONS & SUPPLY PASS", state.progression.credits, onBack)
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TacticalPanel(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Text("OPERATIONAL MISSIONS", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProgressionCatalog.missions.forEach { m ->
                        val cur = (state.progression.missionProgress[m.id] ?: 0).coerceAtMost(m.targetCount)
                        val claimed = m.id in state.progression.claimedMissionIds
                        val ready = cur >= m.targetCount && !claimed
                        Surface(
                            color = XFireColors.PanelElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (ready) XFireColors.EmeraldHeal else XFireColors.BorderSubtle),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(m.title, color = XFireColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(m.description, color = XFireColors.TextSecondary, fontSize = 10.sp)
                                    Spacer(modifier = Modifier.height(4.dp))
                                    StatBarRow(
                                        label = "Reward: +${m.rewardXp} XP · +${m.rewardCredits} XC",
                                        value = cur.toFloat(),
                                        maxValue = m.targetCount.toFloat(),
                                        valueLabel = "$cur / ${m.targetCount}",
                                        barColor = if (ready) XFireColors.EmeraldHeal else XFireColors.EmberOrange,
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = { onClaimMission(m.id) },
                                    enabled = ready,
                                ) {
                                    Text(if (claimed) "CLAIMED" else if (ready) "CLAIM" else "ACTIVE", fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }

            TacticalPanel(modifier = Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Text("SUPPLY PASS REWARDS (CURRENT LEVEL ${state.progression.level})", color = XFireColors.SolarGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProgressionCatalog.rewardTiers.forEach { tier ->
                        val reached = state.progression.level >= tier.level
                        val claimed = tier.level in state.progression.claimedRewardLevels
                        val ready = reached && !claimed
                        Surface(
                            color = XFireColors.PanelElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (ready) XFireColors.SolarGold else XFireColors.BorderSubtle),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Tier ${tier.level} · ${tier.title}", color = XFireColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(tier.rewardLabel, color = XFireColors.SolarGold, fontSize = 11.sp)
                                }
                                Button(onClick = { onClaimRewardTier(tier.level) }, enabled = ready) {
                                    Text(if (claimed) "CLAIMED" else if (ready) "CLAIM" else "LV ${tier.level}", fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileAndSettingsScreen(
    state: AppCoordinatorUiState,
    onBack: () -> Unit,
    onUpdateCallsign: (String) -> Unit,
    onApplyGraphics: (GraphicsQualityPreset) -> Unit,
    onSetFps: (FpsTarget) -> Unit,
    onSetResolutionScale: (ResolutionScaleOption) -> Unit,
    onSetBatterySaver: (Boolean) -> Unit,
    onSetTelemetry: (Boolean) -> Unit,
    onSetWeather: (WeatherCondition) -> Unit,
    onSetTimeOfDay: (TimeOfDay) -> Unit,
    onSetSensitivity: (Float) -> Unit,
    onSetInvertY: (Boolean) -> Unit,
    onSetAutoPickup: (Boolean) -> Unit,
    onSetMasterVolume: (Float) -> Unit,
    onSetMusicVolume: (Float) -> Unit,
    onSetSfxVolume: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var callsignDraft by remember(state.profile.callsign) { mutableStateOf(state.profile.callsign) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xDC090D14))
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        ScreenHeader("OPERATIVE PROFILE & SETTINGS", state.progression.credits, onBack)
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TacticalPanel(modifier = Modifier.weight(0.9f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("OPERATIVE IDENTITY", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("UID: ${state.profile.operativeId} · ${state.profile.accountMode.label}", color = XFireColors.TextSecondary, fontSize = 10.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = callsignDraft,
                            onValueChange = { callsignDraft = it },
                            label = { Text("Callsign") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = { onUpdateCallsign(callsignDraft) }) {
                            Text("Save")
                        }
                    }

                    Text("COMBAT RECORD", color = XFireColors.SolarGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Rank: ${state.progression.rankTitle} (Level ${state.progression.level})", color = XFireColors.TextPrimary, fontSize = 12.sp)
                    Text(
                        "Matches: ${state.progression.matchesPlayed} · Wins: ${state.progression.victories} · Eliminations: ${state.progression.totalEliminations}",
                        color = XFireColors.TextSecondary,
                        fontSize = 11.sp,
                    )
                    Text(
                        "Damage Dealt: ${state.progression.totalDamageDealt} · Training Targets: ${state.progression.trainingTargetsHit}",
                        color = XFireColors.TextSecondary,
                        fontSize = 11.sp,
                    )

                    state.memoryBudget?.let { mb ->
                        Text("4GB RAM OPTIMIZATION", color = XFireColors.EmeraldHeal, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "Detected: ${mb.totalRamMb}MB RAM (${mb.tier.label}) · Recommended: ${mb.recommendedGraphics.label}",
                            color = XFireColors.TextSecondary,
                            fontSize = 10.sp,
                        )
                    }

                    Text("CONTROLS & AUDIO", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text("Look Sensitivity: ${String.format(Locale.US, "%.2f", state.settings.lookSensitivity)}x", color = XFireColors.TextPrimary, fontSize = 11.sp)
                    Slider(
                        value = state.settings.lookSensitivity,
                        onValueChange = onSetSensitivity,
                        valueRange = 0.3f..2.5f,
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Invert Look Y", color = XFireColors.TextPrimary, fontSize = 12.sp)
                        Switch(checked = state.settings.invertLookY, onCheckedChange = onSetInvertY)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-Pickup Loot & Upgrades", color = XFireColors.TextPrimary, fontSize = 12.sp)
                        Switch(checked = state.settings.autoPickupLoot, onCheckedChange = onSetAutoPickup)
                    }
                    Text("Master Volume (${(state.settings.masterVolume * 100).toInt()}%)", color = XFireColors.TextPrimary, fontSize = 11.sp)
                    Slider(value = state.settings.masterVolume, onValueChange = onSetMasterVolume, valueRange = 0f..1f)
                    Text("Music (${(state.settings.musicVolume * 100).toInt()}%) · SFX (${(state.settings.sfxVolume * 100).toInt()}%)", color = XFireColors.TextPrimary, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Slider(value = state.settings.musicVolume, onValueChange = onSetMusicVolume, modifier = Modifier.weight(1f))
                        Slider(value = state.settings.sfxVolume, onValueChange = onSetSfxVolume, modifier = Modifier.weight(1f))
                    }
                }
            }

            TacticalPanel(modifier = Modifier.weight(1.1f).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("GRAPHICS QUALITY PRESET", color = XFireColors.EmberOrange, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GraphicsQualityPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = state.settings.graphicsPreset == preset,
                                onClick = { onApplyGraphics(preset) },
                                label = { Text(preset.label, fontSize = 11.sp) },
                            )
                        }
                    }
                    Text(state.settings.graphicsPreset.description, color = XFireColors.TextSecondary, fontSize = 10.sp)

                    Text("FRAME RATE TARGET", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FpsTarget.entries.forEach { target ->
                            FilterChip(
                                selected = state.settings.fpsTarget == target,
                                onClick = { onSetFps(target) },
                                label = { Text("${target.fps} FPS", fontSize = 11.sp) },
                            )
                        }
                    }

                    Text("RENDER RESOLUTION SCALE", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ResolutionScaleOption.entries.forEach { scaleOpt ->
                            FilterChip(
                                selected = state.settings.resolutionScale == scaleOpt,
                                onClick = { onSetResolutionScale(scaleOpt) },
                                label = { Text("${(scaleOpt.scale * 100).toInt()}%", fontSize = 11.sp) },
                            )
                        }
                    }

                    Text("ISLAND TIME & WEATHER", color = XFireColors.SolarGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TimeOfDay.entries.forEach { tod ->
                            FilterChip(
                                selected = state.settings.timeOfDay == tod,
                                onClick = { onSetTimeOfDay(tod) },
                                label = { Text(tod.label, fontSize = 10.sp) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WeatherCondition.entries.forEach { weather ->
                            FilterChip(
                                selected = state.settings.weatherCondition == weather,
                                onClick = { onSetWeather(weather) },
                                label = { Text(weather.label, fontSize = 10.sp) },
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Battery-Conscious Menu Cap (30 FPS)", color = XFireColors.TextPrimary, fontSize = 12.sp)
                        Switch(checked = state.settings.batterySaverInMenus, onCheckedChange = onSetBatterySaver)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Show Live FPS & RAM Telemetry HUD", color = XFireColors.TextPrimary, fontSize = 12.sp)
                        Switch(checked = state.settings.showPerformanceOverlay, onCheckedChange = onSetTelemetry)
                    }
                }
            }
        }
    }
}
