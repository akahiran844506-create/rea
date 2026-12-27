package com.xfire.game.ui.hud

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backpack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GpsFixed
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import java.util.Locale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xfire.game.core.Vec2
import com.xfire.game.inventory.ConsumableKind
import com.xfire.game.inventory.WeaponSlotKind
import com.xfire.game.performance.GraphicsQualityPreset
import com.xfire.game.performance.PerformanceSnapshot
import com.xfire.game.settings.GameSettings
import com.xfire.game.simulation.GameMode
import com.xfire.game.simulation.MatchHudSnapshot
import com.xfire.game.simulation.MatchLifecyclePhase
import com.xfire.game.simulation.PlayerControlsState
import com.xfire.game.ui.MatchRewardsSummary
import com.xfire.game.ui.components.PerformanceTelemetryPill
import com.xfire.game.ui.components.TacticalPanel
import com.xfire.game.ui.components.XFireActionButton
import com.xfire.game.ui.theme.XFireColors
import com.xfire.game.world.SolaraIslandWorld
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
fun BattleRoyaleHud(
    hud: MatchHudSnapshot,
    world: SolaraIslandWorld,
    settings: GameSettings,
    perfSnapshot: PerformanceSnapshot,
    paused: Boolean,
    rewardsSummary: MatchRewardsSummary?,
    onControlsChanged: (PlayerControlsState) -> Unit,
    onLookDelta: (Float, Float) -> Unit,
    onJump: () -> Unit,
    onReload: () -> Unit,
    onPickup: () -> Unit,
    onSelectSlot: (WeaponSlotKind) -> Unit,
    onUseConsumable: (ConsumableKind) -> Unit,
    onTogglePause: () -> Unit,
    onFinishTraining: () -> Unit,
    onPlayAgain: () -> Unit,
    onExitToLobby: () -> Unit,
    onApplyGraphics: (GraphicsQualityPreset) -> Unit,
    onSetSensitivity: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var controls by remember { mutableStateOf(PlayerControlsState()) }
    var showFullMap by remember { mutableStateOf(false) }
    var showInventoryBag by remember { mutableStateOf(false) }

    fun pushControls(next: PlayerControlsState) {
        controls = next
        onControlsChanged(next)
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (!paused && rewardsSummary == null && hud.lifecycle == MatchLifecyclePhase.ACTIVE) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.56f)
                    .align(Alignment.CenterEnd)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            var prev = down.position
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val delta = change.position - prev
                                prev = change.position
                                onLookDelta(delta.x, delta.y)
                                change.consume()
                            }
                        }
                    },
            )
        }

        if (hud.lastDamageIndicatorSec > 0f || (!hud.insideSafeZone && hud.mode.hasSafeZone)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = if (!hud.insideSafeZone) 4.dp else 6.dp,
                        color = if (hud.lastDamageIndicatorSec > 0f) {
                            XFireColors.CrimsonAlert.copy(alpha = 0.55f)
                        } else {
                            Color(0x66A855F7)
                        },
                    ),
            )
        }

        CrosshairReticle(
            isAds = hud.isAds,
            hitmarkerActive = hud.hitmarkerTimerSec > 0f,
            modifier = Modifier.align(Alignment.Center),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    MinimapCard(
                        hud = hud,
                        world = world,
                        onClick = { showFullMap = true },
                    )
                    if (hud.mode.hasSafeZone) {
                        Surface(
                            color = Color(0xBA0B1018),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                if (!hud.insideSafeZone) XFireColors.CrimsonAlert else XFireColors.TacticalCyan.copy(alpha = 0.45f),
                            ),
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    text = "ZONE ${hud.safeZone.phaseNumber} · ${if (hud.safeZone.isShrinking) "CLOSING" else "HOLD"}",
                                    color = if (hud.safeZone.isShrinking) XFireColors.EmberOrange else XFireColors.TacticalCyan,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                Text(
                                    text = "${hud.safeZone.secondsRemaining.toInt()}s · ${if (hud.insideSafeZone) "SAFE" else "OUTSIDE STORM!"}",
                                    color = if (hud.insideSafeZone) XFireColors.TextPrimary else XFireColors.CrimsonAlert,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = Color(0xC40B1018),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, XFireColors.BorderSubtle),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatCounterChip(
                            label = if (hud.mode == GameMode.TRAINING) "TARGETS" else "ALIVE",
                            value = if (hud.mode == GameMode.TRAINING) "${hud.trainingTargetsHit}" else "${hud.aliveCount}",
                            color = XFireColors.EmberOrange,
                        )
                        if (hud.mode == GameMode.SURVIVAL) {
                            StatCounterChip("WAVE", "${hud.survivalWave}", XFireColors.TacticalCyan)
                        } else {
                            StatCounterChip("ELIMS", "${hud.playerKills}", XFireColors.SolarGold)
                        }
                        StatCounterChip("TIME", formatTime(hud.elapsedMatchSec.toInt()), XFireColors.TextPrimary)
                    }
                }

                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (settings.showPerformanceOverlay) {
                            PerformanceTelemetryPill(perf = perfSnapshot)
                        }
                        if (hud.mode == GameMode.TRAINING) {
                            Surface(
                                color = XFireColors.EmeraldHeal.copy(alpha = 0.25f),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, XFireColors.EmeraldHeal),
                                modifier = Modifier.clickable(onClick = onFinishTraining),
                            ) {
                                Text(
                                    text = "COMPLETE RANGE",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                        }
                        Surface(
                            color = Color(0xBA0B1018),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, XFireColors.BorderSubtle),
                            modifier = Modifier.clickable(onClick = onTogglePause),
                        ) {
                            Icon(
                                Icons.Rounded.Pause,
                                contentDescription = "Pause",
                                tint = XFireColors.TextPrimary,
                                modifier = Modifier.padding(7.dp).size(18.dp),
                            )
                        }
                    }

                    hud.killFeed.take(3).forEach { kf ->
                        Surface(
                            color = Color(0xAA0B1018),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = "${kf.killerName} [${kf.weaponName}] ${kf.victimName}",
                                color = if (kf.isStorm) Color(0xFFC084FC) else XFireColors.TextPrimary,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (hud.lifecycle == MatchLifecyclePhase.COUNTDOWN) {
                    Surface(
                        color = Color(0xD8090D14),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.5.dp, XFireColors.EmberOrange),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("DROPPING INTO SOLARA ARCHIPELAGO", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("${hud.countdownSec.toInt() + 1}", color = XFireColors.SolarGold, fontSize = 32.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }

                hud.statusToast?.let { toast ->
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, XFireColors.TacticalCyan.copy(alpha = 0.6f)),
                    ) {
                        Text(
                            text = toast,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                        )
                    }
                }

                hud.healState?.let { heal ->
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        color = Color(0xCC0B1018),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, XFireColors.EmeraldHeal),
                    ) {
                        Column(modifier = Modifier.width(190.dp).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Using ${heal.kind.displayName} (${String.format(Locale.US, "%.1f", heal.remainingSec)}s)", color = XFireColors.EmeraldHeal, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { 1f - (heal.remainingSec / heal.totalDurationSec).coerceIn(0f, 1f) },
                                color = XFireColors.EmeraldHeal,
                                modifier = Modifier.fillMaxWidth().height(5.dp),
                            )
                        }
                    }
                }
            }

            if (hud.lifecycle == MatchLifecyclePhase.SPECTATING) {
                Surface(
                    color = Color(0xD80B1018),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, XFireColors.TacticalCyan),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("SPECTATING: ${hud.spectatingCallsign ?: "Squadmate"}", color = XFireColors.TacticalCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Button(onClick = onExitToLobby) {
                            Text("Leave Match", fontSize = 11.sp)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        VirtualJoystick(
                            onMoveChanged = { vec, sprint ->
                                pushControls(controls.copy(moveStick = vec, sprintPressed = sprint))
                            },
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (hud.nearbyLootLabel != null) {
                                Surface(
                                    color = XFireColors.SolarGold,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.clickable(onClick = onPickup),
                                ) {
                                    Text(
                                        text = "PICKUP: ${hud.nearbyLootLabel}",
                                        color = Color.Black,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                HudSmallActionChip(
                                    label = "BAG",
                                    icon = Icons.Rounded.Backpack,
                                    active = showInventoryBag,
                                    onClick = { showInventoryBag = !showInventoryBag },
                                )
                                val quickHealKind = when {
                                    hud.medkitCount > 0 && hud.playerHealth < 85f -> ConsumableKind.MEDKIT
                                    hud.bandageCount > 0 && hud.playerHealth < 100f -> ConsumableKind.BANDAGE
                                    hud.shieldCellCount > 0 -> ConsumableKind.SHIELD_CELL
                                    else -> ConsumableKind.MEDKIT
                                }
                                val quickCount = when (quickHealKind) {
                                    ConsumableKind.MEDKIT -> hud.medkitCount
                                    ConsumableKind.BANDAGE -> hud.bandageCount
                                    ConsumableKind.SHIELD_CELL -> hud.shieldCellCount
                                }
                                HudSmallActionChip(
                                    label = "${quickHealKind.displayName.substringBefore(' ')} ($quickCount)",
                                    icon = Icons.Rounded.Favorite,
                                    active = quickCount > 0,
                                    onClick = { onUseConsumable(quickHealKind) },
                                )
                            }
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WeaponSlotPill(
                                title = hud.primaryWeaponName ?: "Empty Primary",
                                ammo = if (hud.activeSlot == WeaponSlotKind.PRIMARY) "${hud.activeMagAmmo}/${hud.activeReserveAmmo}" else "SLOT 1",
                                selected = hud.activeSlot == WeaponSlotKind.PRIMARY,
                                enabled = hud.primaryWeaponName != null,
                                onClick = { onSelectSlot(WeaponSlotKind.PRIMARY) },
                            )
                            WeaponSlotPill(
                                title = hud.secondaryWeaponName ?: "Pulse-P4",
                                ammo = if (hud.activeSlot == WeaponSlotKind.SECONDARY) "${hud.activeMagAmmo}/${hud.activeReserveAmmo}" else "SLOT 2",
                                selected = hud.activeSlot == WeaponSlotKind.SECONDARY,
                                enabled = true,
                                onClick = { onSelectSlot(WeaponSlotKind.SECONDARY) },
                            )
                            WeaponSlotPill(
                                title = "Blade",
                                ammo = "MELEE",
                                selected = hud.activeSlot == WeaponSlotKind.MELEE,
                                enabled = true,
                                onClick = { onSelectSlot(WeaponSlotKind.MELEE) },
                            )
                        }

                        Surface(
                            color = Color(0xC80B1018),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, XFireColors.BorderSubtle),
                        ) {
                            Column(modifier = Modifier.width(240.dp).padding(horizontal = 10.dp, vertical = 6.dp)) {
                                if (hud.isReloading) {
                                    LinearProgressIndicator(
                                        progress = { hud.reloadProgress },
                                        color = XFireColors.SolarGold,
                                        modifier = Modifier.fillMaxWidth().height(3.dp),
                                    )
                                    Spacer(modifier = Modifier.height(3.dp))
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("ARMOR Lv${hud.armorLevel}", color = XFireColors.TacticalCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    Text("${hud.playerArmor.toInt()}/${hud.playerMaxArmor.toInt()}", color = XFireColors.TacticalCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                                LinearProgressIndicator(
                                    progress = { (hud.playerArmor / hud.playerMaxArmor.coerceAtLeast(1f)).coerceIn(0f, 1f) },
                                    color = XFireColors.TacticalCyan,
                                    trackColor = Color(0xFF1E293B),
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("HEALTH", color = XFireColors.EmeraldHeal, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    Text("${hud.playerHealth.toInt()}/${hud.playerMaxHealth.toInt()}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                                LinearProgressIndicator(
                                    progress = { (hud.playerHealth / hud.playerMaxHealth).coerceIn(0f, 1f) },
                                    color = if (hud.playerHealth > 35f) XFireColors.EmeraldHeal else XFireColors.CrimsonAlert,
                                    trackColor = Color(0xFF1E293B),
                                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(3.dp)),
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HudCircleButton(
                                    label = "ADS",
                                    icon = Icons.Rounded.GpsFixed,
                                    active = controls.adsToggled,
                                    accent = XFireColors.TacticalCyan,
                                    onClick = { pushControls(controls.copy(adsToggled = !controls.adsToggled)) },
                                )
                                HudCircleButton(
                                    label = "RELOAD",
                                    icon = Icons.Rounded.Refresh,
                                    active = hud.isReloading,
                                    accent = XFireColors.SolarGold,
                                    onClick = onReload,
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HudCircleButton(
                                    label = if (controls.crouchToggled) "STAND" else "CROUCH",
                                    icon = Icons.Rounded.Shield,
                                    active = controls.crouchToggled,
                                    accent = Color(0xFFA855F7),
                                    onClick = { pushControls(controls.copy(crouchToggled = !controls.crouchToggled)) },
                                )
                                HudCircleButton(
                                    label = "JUMP",
                                    icon = Icons.Rounded.KeyboardArrowUp,
                                    active = false,
                                    accent = XFireColors.EmeraldHeal,
                                    onClick = onJump,
                                )
                            }
                        }

                        FireAndAimPad(
                            onFireStateChanged = { firing -> pushControls(controls.copy(fireHeld = firing)) },
                            onLookDelta = onLookDelta,
                        )
                    }
                }
            }
        }

        if (showInventoryBag) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable { showInventoryBag = false },
                contentAlignment = Alignment.Center,
            ) {
                TacticalPanel(
                    modifier = Modifier.width(360.dp).clickable(enabled = false) {},
                    contentPadding = PaddingValues(14.dp),
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("TACTICAL BACKPACK", color = XFireColors.SolarGold, fontSize = 13.sp, fontWeight = FontWeight.Black)
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = XFireColors.TextPrimary, modifier = Modifier.clickable { showInventoryBag = false })
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Armor Vest: Lv${hud.armorLevel} · Helmet: Lv${hud.helmetLevel} · Pack: Lv${hud.backpackLevel}", color = XFireColors.TextPrimary, fontSize = 11.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onUseConsumable(ConsumableKind.MEDKIT); showInventoryBag = false }, enabled = hud.medkitCount > 0) {
                            Text("Medkit (${hud.medkitCount})", fontSize = 10.sp)
                        }
                        Button(onClick = { onUseConsumable(ConsumableKind.BANDAGE); showInventoryBag = false }, enabled = hud.bandageCount > 0) {
                            Text("Bandage (${hud.bandageCount})", fontSize = 10.sp)
                        }
                        Button(onClick = { onUseConsumable(ConsumableKind.SHIELD_CELL); showInventoryBag = false }, enabled = hud.shieldCellCount > 0) {
                            Text("Cell (${hud.shieldCellCount})", fontSize = 10.sp)
                        }
                    }
                }
            }
        }

        if (showFullMap) {
            FullIslandMapOverlay(
                hud = hud,
                world = world,
                onDismiss = { showFullMap = false },
            )
        }

        if (paused && rewardsSummary == null) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xBB05080D)),
                contentAlignment = Alignment.Center,
            ) {
                TacticalPanel(modifier = Modifier.width(420.dp), contentPadding = PaddingValues(16.dp)) {
                    Text("MATCH PAUSED", color = XFireColors.TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Graphics Preset", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        GraphicsQualityPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = settings.graphicsPreset == preset,
                                onClick = { onApplyGraphics(preset) },
                                label = { Text(preset.label, fontSize = 10.sp) },
                            )
                        }
                    }
                    Text("Sensitivity: ${String.format(Locale.US, "%.2f", settings.lookSensitivity)}x", color = XFireColors.TextPrimary, fontSize = 11.sp)
                    Slider(value = settings.lookSensitivity, onValueChange = onSetSensitivity, valueRange = 0.3f..2.5f)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onExitToLobby, modifier = Modifier.weight(1f)) {
                            Text("Exit to Lobby")
                        }
                        Button(
                            onClick = onTogglePause,
                            colors = ButtonDefaults.buttonColors(containerColor = XFireColors.EmberOrange),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Resume")
                        }
                    }
                }
            }
        }

        if (rewardsSummary != null) {
            val out = rewardsSummary.outcome
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0xCC060910)),
                contentAlignment = Alignment.Center,
            ) {
                TacticalPanel(
                    modifier = Modifier.width(440.dp),
                    borderColor = if (out.victory) XFireColors.SolarGold else XFireColors.CrimsonAlert,
                    contentPadding = PaddingValues(18.dp),
                ) {
                    Text(
                        text = when {
                            out.isTraining -> "TRAINING SESSION COMPLETE"
                            out.victory -> "#1 BOOYAH · SOLARA VICTORY!"
                            else -> "ELIMINATED · RANK #${out.placement}/${out.totalContenders}"
                        },
                        color = if (out.victory) XFireColors.SolarGold else XFireColors.CrimsonAlert,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatCounterChip(
                            label = if (out.isTraining) "TARGETS" else "ELIMINATIONS",
                            value = "${if (out.isTraining) out.trainingTargetsDestroyed else out.eliminations}",
                            color = XFireColors.EmberOrange,
                        )
                        StatCounterChip("DAMAGE", "${out.damageDealt}", XFireColors.TacticalCyan)
                        StatCounterChip("SURVIVAL", formatTime(out.survivalSeconds), XFireColors.TextPrimary)
                        StatCounterChip("REWARD", "+${rewardsSummary.earnedXp} XP / +${rewardsSummary.earnedCredits} XC", XFireColors.SolarGold)
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onExitToLobby, modifier = Modifier.weight(1f)) {
                            Text("Return to Lobby")
                        }
                        XFireActionButton(
                            label = "PLAY AGAIN",
                            onClick = onPlayAgain,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VirtualJoystick(
    onMoveChanged: (Vec2, Boolean) -> Unit,
) {
    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    val maxRadiusPx = 115f

    Box(
        modifier = Modifier
            .size(118.dp)
            .clip(CircleShape)
            .background(Color(0x550B1018))
            .border(1.5.dp, Color.White.copy(alpha = 0.25f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val center = Offset(size.width / 2f, size.height / 2f)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            knobOffset = Offset.Zero
                            onMoveChanged(Vec2(), false)
                            break
                        }
                        val raw = change.position - center
                        val dist = sqrt(raw.x * raw.x + raw.y * raw.y)
                        val clamped = if (dist > maxRadiusPx) raw * (maxRadiusPx / dist) else raw
                        knobOffset = clamped
                        val normX = (clamped.x / maxRadiusPx).coerceIn(-1f, 1f)
                        val normY = (clamped.y / maxRadiusPx).coerceIn(-1f, 1f)
                        val sprint = normY < -0.78f
                        onMoveChanged(Vec2(normX, normY), sprint)
                        change.consume()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(knobOffset.x.roundToInt(), knobOffset.y.roundToInt()) }
                .size(46.dp)
                .clip(CircleShape)
                .background(XFireColors.EmberOrange.copy(alpha = 0.85f))
                .border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape),
        )
    }
}

@Composable
private fun FireAndAimPad(
    onFireStateChanged: (Boolean) -> Unit,
    onLookDelta: (Float, Float) -> Unit,
) {
    var firing by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(84.dp)
            .clip(CircleShape)
            .background(if (firing) XFireColors.SolarGold else XFireColors.EmberOrange)
            .border(2.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var prev = down.position
                    firing = true
                    onFireStateChanged(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            firing = false
                            onFireStateChanged(false)
                            break
                        }
                        val delta = change.position - prev
                        prev = change.position
                        onLookDelta(delta.x, delta.y)
                        change.consume()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("FIRE", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
    }
}

@Composable
private fun HudCircleButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Surface(
        color = if (active) accent.copy(alpha = 0.42f) else Color(0x990B1018),
        shape = CircleShape,
        border = BorderStroke(1.dp, if (active) accent else Color.White.copy(alpha = 0.35f)),
        modifier = Modifier.size(52.dp).clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(18.dp))
            Text(label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HudSmallActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (active) Color(0xBB162234) else Color(0x990B1018),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (active) XFireColors.TacticalCyan else XFireColors.BorderSubtle),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, contentDescription = label, tint = XFireColors.TextPrimary, modifier = Modifier.size(14.dp))
            Text(label, color = XFireColors.TextPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WeaponSlotPill(
    title: String,
    ammo: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        color = if (selected) XFireColors.EmberOrange.copy(alpha = 0.28f) else Color(0xAA0B1018),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (selected) XFireColors.EmberOrange else XFireColors.BorderSubtle),
        modifier = Modifier.width(86.dp).clickable(enabled = enabled, onClick = onClick),
    ) {
        Column(modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = if (enabled) Color.White else XFireColors.TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(ammo, color = if (selected) XFireColors.SolarGold else XFireColors.TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun CrosshairReticle(
    isAds: Boolean,
    hitmarkerActive: Boolean,
    modifier: Modifier = Modifier,
) {
    val gap = if (isAds) 4.dp else 9.dp
    Canvas(modifier = modifier.size(34.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val gPx = gap.toPx()
        val lenPx = 7.dp.toPx()
        val stroke = 2.dp.toPx()
        val color = if (hitmarkerActive) XFireColors.EmberOrange else Color.White.copy(alpha = 0.85f)
        drawLine(color, Offset(c.x - gPx - lenPx, c.y), Offset(c.x - gPx, c.y), stroke)
        drawLine(color, Offset(c.x + gPx, c.y), Offset(c.x + gPx + lenPx, c.y), stroke)
        drawLine(color, Offset(c.x, c.y - gPx - lenPx), Offset(c.x, c.y - gPx), stroke)
        drawLine(color, Offset(c.x, c.y + gPx), Offset(c.x, c.y + gPx + lenPx), stroke)
        drawCircle(color, radius = 1.6.dp.toPx(), center = c)
        if (hitmarkerActive) {
            val diag = 8.dp.toPx()
            drawLine(XFireColors.EmberOrange, Offset(c.x - diag, c.y - diag), Offset(c.x - 3f, c.y - 3f), stroke)
            drawLine(XFireColors.EmberOrange, Offset(c.x + 3f, c.y - 3f), Offset(c.x + diag, c.y - diag), stroke)
            drawLine(XFireColors.EmberOrange, Offset(c.x - diag, c.y + diag), Offset(c.x - 3f, c.y + 3f), stroke)
            drawLine(XFireColors.EmberOrange, Offset(c.x + 3f, c.y + 3f), Offset(c.x + diag, c.y + diag), stroke)
        }
    }
}

@Composable
private fun MinimapCard(
    hud: MatchHudSnapshot,
    world: SolaraIslandWorld,
    onClick: () -> Unit,
) {
    Surface(
        color = Color(0xCC0A111A),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.5.dp, XFireColors.TacticalCyan.copy(alpha = 0.55f)),
        modifier = Modifier.size(96.dp).clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                val halfWorld = world.data.worldHalfSize
                fun toMap(wx: Float, wz: Float): Offset {
                    val nx = ((wx + halfWorld) / (halfWorld * 2f)).coerceIn(0f, 1f)
                    val nz = ((wz + halfWorld) / (halfWorld * 2f)).coerceIn(0f, 1f)
                    return Offset(nx * size.width, nz * size.height)
                }

                drawCircle(color = Color(0xFF1E3A2F), radius = size.minDimension * 0.36f, center = center)
                if (hud.mode.hasSafeZone) {
                    val curC = toMap(hud.safeZone.currentCenter.x, hud.safeZone.currentCenter.z)
                    val curR = (hud.safeZone.currentRadius / (halfWorld * 2f)) * size.width
                    drawCircle(color = XFireColors.TacticalCyan, radius = curR, center = curC, style = Stroke(2f))
                    val nxtC = toMap(hud.safeZone.nextCenter.x, hud.safeZone.nextCenter.z)
                    val nxtR = (hud.safeZone.nextRadius / (halfWorld * 2f)) * size.width
                    drawCircle(
                        color = Color.White.copy(alpha = 0.7f),
                        radius = nxtR,
                        center = nxtC,
                        style = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))),
                    )
                }
                for (blip in hud.radarDots) {
                    val pt = toMap(blip.x, blip.z)
                    val col = when {
                        blip.isCrate -> XFireColors.SolarGold
                        blip.isAlly -> XFireColors.EmeraldHeal
                        else -> XFireColors.CrimsonAlert
                    }
                    drawCircle(color = col, radius = if (blip.isCrate) 2.2f else 3f, center = pt)
                }
                val pPt = toMap(hud.playerPos.x, hud.playerPos.z)
                val rad = hud.playerYawDeg * (Math.PI.toFloat() / 180f)
                val tip = Offset(pPt.x + sin(rad) * 7f, pPt.y - cos(rad) * 7f)
                drawLine(Color.White, pPt, tip, strokeWidth = 2.5f)
                drawCircle(color = XFireColors.EmberOrange, radius = 4f, center = pPt)
            }
            Text("MAP", color = XFireColors.TextSecondary, fontSize = 8.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp))
        }
    }
}

@Composable
private fun FullIslandMapOverlay(
    hud: MatchHudSnapshot,
    world: SolaraIslandWorld,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Color(0xC805080D)).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        TacticalPanel(modifier = Modifier.size(320.dp).clickable(enabled = false) {}, contentPadding = PaddingValues(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("SOLARA ARCHIPELAGO TACTICAL MAP", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Black)
                Icon(Icons.Rounded.Close, contentDescription = "Close Map", tint = Color.White, modifier = Modifier.clickable(onClick = onDismiss))
            }
            Spacer(modifier = Modifier.height(6.dp))
            Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0A2438), RoundedCornerShape(8.dp))) {
                Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                    val halfWorld = world.data.worldHalfSize
                    fun toMap(wx: Float, wz: Float): Offset {
                        val nx = ((wx + halfWorld) / (halfWorld * 2f)).coerceIn(0f, 1f)
                        val nz = ((wz + halfWorld) / (halfWorld * 2f)).coerceIn(0f, 1f)
                        return Offset(nx * size.width, nz * size.height)
                    }
                    drawCircle(color = Color(0xFF1F4E37), radius = size.minDimension * 0.37f, center = center)
                    for (poi in world.data.pois) {
                        val pt = toMap(poi.center.x, poi.center.z)
                        drawCircle(color = Color(poi.accentColorHex).copy(alpha = 0.7f), radius = 6f, center = pt)
                    }
                    if (hud.mode.hasSafeZone) {
                        val curC = toMap(hud.safeZone.currentCenter.x, hud.safeZone.currentCenter.z)
                        val curR = (hud.safeZone.currentRadius / (halfWorld * 2f)) * size.width
                        drawCircle(color = XFireColors.TacticalCyan, radius = curR, center = curC, style = Stroke(3f))
                    }
                    val pPt = toMap(hud.playerPos.x, hud.playerPos.z)
                    drawCircle(color = XFireColors.EmberOrange, radius = 6f, center = pPt)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "POIs: Coral Bay · Tideside Village · Helios Depot · Volcanic Crest · Verdant Canopy",
                color = XFireColors.TextSecondary,
                fontSize = 9.sp,
            )
        }
    }
}

@Composable
private fun StatCounterChip(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = XFireColors.TextSecondary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.Black)
    }
}

private fun formatTime(totalSeconds: Int): String {
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return "%02d:%02d".format(m, s)
}
