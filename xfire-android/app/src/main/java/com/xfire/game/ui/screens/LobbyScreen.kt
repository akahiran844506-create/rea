package com.xfire.game.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.network.ConnectionStatus
import com.xfire.game.progression.ProgressionCatalog
import com.xfire.game.simulation.GameMode
import com.xfire.game.ui.AppCoordinatorUiState
import com.xfire.game.ui.GameDestination
import com.xfire.game.ui.components.TacticalPanel
import com.xfire.game.ui.components.XFireActionButton
import com.xfire.game.ui.theme.XFireColors

@Composable
fun LobbyScreen(
    state: AppCoordinatorUiState,
    onBack: () -> Unit,
    onNavigate: (GameDestination) -> Unit,
    onSelectMode: (GameMode) -> Unit,
    onDeploy: () -> Unit,
    onRotateLobbyCharacter: (Float) -> Unit,
    onConnectMp: (String) -> Unit,
    onCreateRoom: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onDisconnectMp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMultiplayerDialog by remember { mutableStateOf(false) }
    var serverUrlDraft by remember(state.settings.multiplayerServerUrl) {
        mutableStateOf(state.settings.multiplayerServerUrl)
    }
    var roomCodeDraft by remember { mutableStateOf("") }

    val operative = ProgressionCatalog.operativeById(state.progression.selectedOperativeId)
    val skin = ProgressionCatalog.skinById(state.progression.selectedSkinId)
    val weapon = WeaponCatalog.byId(state.progression.preferredPrimaryWeaponId)

    Box(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                            Text("MENU", color = XFireColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Text("3D DROP LOBBY", color = XFireColors.TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = XFireColors.PanelDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, XFireColors.TacticalCyan.copy(alpha = 0.55f)),
                        modifier = Modifier.clickable { showMultiplayerDialog = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.Public, contentDescription = "Matchmaking", tint = XFireColors.TacticalCyan, modifier = Modifier.size(15.dp))
                            Text(
                                text = when (state.mpStatus) {
                                    ConnectionStatus.CONNECTED -> "ROOM ${state.mpRoom.roomCode.ifBlank { "READY" }} (${state.mpRoom.latencyMs}ms)"
                                    ConnectionStatus.CONNECTING, ConnectionStatus.RECONNECTING -> state.mpStatus.label
                                    else -> "ONLINE RELAY"
                                },
                                color = XFireColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Surface(
                        color = XFireColors.PanelDark,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, XFireColors.BorderSubtle),
                        modifier = Modifier.clickable { onNavigate(GameDestination.OPERATIVES) },
                    ) {
                        Text(
                            text = "CUSTOMIZE",
                            color = XFireColors.SolarGold,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                TacticalPanel(
                    modifier = Modifier.width(245.dp).fillMaxHeight(),
                    contentPadding = PaddingValues(10.dp),
                ) {
                    Text("GAME MODE", color = XFireColors.TacticalCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GameMode.entries.forEach { mode ->
                            val selected = mode == state.selectedMode
                            Surface(
                                color = if (selected) XFireColors.EmberOrange.copy(alpha = 0.22f) else Color(0x99101722),
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) XFireColors.EmberOrange else XFireColors.BorderSubtle,
                                ),
                                modifier = Modifier.fillMaxWidth().clickable { onSelectMode(mode) },
                            ) {
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = mode.title,
                                            color = XFireColors.TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = if (mode.requiresInternet) "ONLINE" else "OFFLINE",
                                            color = if (mode.requiresInternet) XFireColors.TacticalCyan else XFireColors.EmeraldHeal,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                        )
                                    }
                                    Text(
                                        text = mode.subtitle,
                                        color = XFireColors.TextSecondary,
                                        fontSize = 10.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures { _, dragAmount ->
                                onRotateLobbyCharacter(dragAmount)
                            }
                        },
                ) {
                    Surface(
                        color = Color(0x88090D14),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                    ) {
                        Text(
                            text = "SWIPE TO ROTATE 3D OPERATIVE",
                            color = XFireColors.TextSecondary,
                            fontSize = 10.sp,
                            letterSpacing = 1.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }

                TacticalPanel(
                    modifier = Modifier.width(235.dp).fillMaxHeight(),
                    contentPadding = PaddingValues(10.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Text("SQUAD & LOADOUT", color = XFireColors.SolarGold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(6.dp))
                            SquadRow("${state.profile.callsign} (YOU)", operative.name, isHuman = true)
                            if (state.selectedMode == GameMode.TEAM_4V4) {
                                SquadRow("[AI] Wingman-1", "KAIRO · Bot", isHuman = false)
                                SquadRow("[AI] Wingman-2", "NYX · Bot", isHuman = false)
                                SquadRow("[AI] Wingman-3", "VEX · Bot", isHuman = false)
                            } else if (state.selectedMode == GameMode.MULTIPLAYER) {
                                if (state.mpRoom.players.isEmpty()) {
                                    Text("No online players in room yet.", color = XFireColors.TextSecondary, fontSize = 10.sp)
                                } else {
                                    state.mpRoom.players.take(3).forEach { rp ->
                                        SquadRow(rp.callsign, "Remote Player", isHuman = true)
                                    }
                                }
                            } else {
                                Text(
                                    text = if (state.selectedMode == GameMode.TRAINING) {
                                        "Solo Firing Range · All weapons at range racks"
                                    } else {
                                        "Solo Drop vs labeled [AI] combatants"
                                    },
                                    color = XFireColors.TextSecondary,
                                    fontSize = 10.sp,
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Text("EQUIPPED GEAR", color = XFireColors.TacticalCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("Skin: ${skin.name}", color = XFireColors.TextPrimary, fontSize = 11.sp)
                            Text("Drop Rifle: ${weapon.name}", color = XFireColors.TextPrimary, fontSize = 11.sp)
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        XFireActionButton(
                            label = if (state.selectedMode == GameMode.TRAINING) "ENTER RANGE" else "DEPLOY",
                            subtitle = state.selectedMode.title,
                            icon = Icons.Rounded.PlayArrow,
                            accentColor = if (state.selectedMode == GameMode.MULTIPLAYER && state.mpStatus != ConnectionStatus.CONNECTED) {
                                Color(0xFF475569)
                            } else {
                                XFireColors.EmberOrange
                            },
                            onClick = {
                                if (state.selectedMode == GameMode.MULTIPLAYER && state.mpStatus != ConnectionStatus.CONNECTED) {
                                    showMultiplayerDialog = true
                                } else {
                                    onDeploy()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (showMultiplayerDialog) {
        AlertDialog(
            onDismissRequest = { showMultiplayerDialog = false },
            containerColor = XFireColors.PanelSolid,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = XFireColors.TacticalCyan)
                    Text("Online Multiplayer Relay", color = XFireColors.TextPrimary, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Status: ${state.mpStatus.label}",
                        color = if (state.mpStatus == ConnectionStatus.CONNECTED) XFireColors.EmeraldHeal else XFireColors.SolarGold,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "X FIRE requires a live TLS WebSocket relay (wss://) for real online multiplayer and never fakes AI bots as human players.",
                        color = XFireColors.TextSecondary,
                        fontSize = 11.sp,
                    )
                    state.mpError?.let { err ->
                        Text(err, color = XFireColors.CrimsonAlert, fontSize = 11.sp)
                    }
                    OutlinedTextField(
                        value = serverUrlDraft,
                        onValueChange = { serverUrlDraft = it },
                        label = { Text("Relay Endpoint (wss://...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onConnectMp(serverUrlDraft) }) {
                            Text("Connect")
                        }
                        if (state.mpStatus == ConnectionStatus.CONNECTED) {
                            OutlinedButton(onClick = onDisconnectMp) {
                                Text("Disconnect")
                            }
                        }
                    }
                    if (state.mpStatus == ConnectionStatus.CONNECTED) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedTextField(
                                value = roomCodeDraft,
                                onValueChange = { roomCodeDraft = it.uppercase() },
                                label = { Text("Room Code") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                            Button(onClick = { onJoinRoom(roomCodeDraft) }) {
                                Text("Join")
                            }
                            Button(onClick = onCreateRoom) {
                                Text("Create")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMultiplayerDialog = false }) {
                    Text("Close", color = XFireColors.TacticalCyan)
                }
            },
        )
    }
}

@Composable
private fun SquadRow(name: String, role: String, isHuman: Boolean) {
    Surface(
        color = Color(0x88162030),
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(
                    imageVector = if (isHuman) Icons.Rounded.Bolt else Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = if (isHuman) XFireColors.EmberOrange else XFireColors.TacticalCyan,
                    modifier = Modifier.size(14.dp),
                )
                Text(name, color = XFireColors.TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(role, color = XFireColors.TextSecondary, fontSize = 10.sp)
        }
    }
}
