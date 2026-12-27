package com.xfire.game.network

import com.google.gson.Gson
import com.xfire.game.core.GameError
import com.xfire.game.core.GameResult
import com.xfire.game.security.InputValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

enum class ConnectionStatus(val label: String) {
    OFFLINE_LOCAL("Offline Local Mode"),
    CONNECTING("Connecting to Match Relay"),
    CONNECTED("Connected (Authoritative Sync Ready)"),
    RECONNECTING("Reconnecting"),
    ERROR("Connection Failed"),
}

data class RemotePlayerSnapshot(
    val uid: String,
    val callsign: String,
    val teamId: Int,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawDeg: Float,
    val health: Float,
    val alive: Boolean,
)

data class RoomStateSnapshot(
    val roomCode: String = "",
    val hostUid: String = "",
    val players: List<RemotePlayerSnapshot> = emptyList(),
    val matchStarted: Boolean = false,
    val latencyMs: Int = 0,
)

data class NetworkPacket(
    val type: String,
    val roomCode: String = "",
    val uid: String = "",
    val callsign: String = "",
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
    val yawDeg: Float = 0f,
    val health: Float = 100f,
    val sentEpochMs: Long = 0L,
    val players: List<RemotePlayerSnapshot>? = null,
    val matchStarted: Boolean? = null,
    val error: String? = null,
)

interface MultiplayerTransport {
    val status: StateFlow<ConnectionStatus>
    val roomState: StateFlow<RoomStateSnapshot>
    val lastError: StateFlow<String?>

    fun connect(endpointUrl: String, uid: String, callsign: String, sessionToken: String?): GameResult<Unit>
    fun createRoom(uid: String, callsign: String): GameResult<Unit>
    fun joinRoom(roomCode: String, uid: String, callsign: String): GameResult<Unit>
    fun sendPlayerState(uid: String, callsign: String, x: Float, y: Float, z: Float, yawDeg: Float, health: Float)
    fun disconnect()
}

class WebSocketMultiplayerTransport(
    private val okHttpClient: OkHttpClient,
    private val gson: Gson = Gson(),
) : MultiplayerTransport {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _status = MutableStateFlow(ConnectionStatus.OFFLINE_LOCAL)
    override val status: StateFlow<ConnectionStatus> = _status.asStateFlow()

    private val _roomState = MutableStateFlow(RoomStateSnapshot())
    override val roomState: StateFlow<RoomStateSnapshot> = _roomState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private var activeSocket: WebSocket? = null
    private var activeUrl: String = ""
    private var activeUid: String = ""
    private var activeCallsign: String = ""
    private var activeToken: String? = null
    private var manualDisconnect = false
    private var reconnectAttempt = 0
    private var reconnectJob: Job? = null

    override fun connect(
        endpointUrl: String,
        uid: String,
        callsign: String,
        sessionToken: String?,
    ): GameResult<Unit> {
        val validatedUrl = when (val res = InputValidator.validateMultiplayerEndpoint(endpointUrl)) {
            is GameResult.Ok -> res.value
            is GameResult.Err -> {
                _lastError.value = res.error.message
                _status.value = ConnectionStatus.ERROR
                return res
            }
        }
        manualDisconnect = false
        reconnectAttempt = 0
        reconnectJob?.cancel()
        activeUrl = validatedUrl
        activeUid = uid
        activeCallsign = callsign
        activeToken = sessionToken
        openSocket()
        return GameResult.Ok(Unit)
    }

    private fun openSocket() {
        activeSocket?.cancel()
        _lastError.value = null
        _status.value = if (reconnectAttempt == 0) {
            ConnectionStatus.CONNECTING
        } else {
            ConnectionStatus.RECONNECTING
        }
        val reqBuilder = Request.Builder().url(activeUrl)
        activeToken?.takeIf { it.isNotBlank() }?.let { token ->
            reqBuilder.addHeader("Authorization", "Bearer $token")
        }
        activeSocket = okHttpClient.newWebSocket(reqBuilder.build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempt = 0
                _status.value = ConnectionStatus.CONNECTED
                _lastError.value = null
                sendPacket(
                    NetworkPacket(
                        type = "HELLO",
                        uid = activeUid,
                        callsign = activeCallsign,
                        sentEpochMs = System.currentTimeMillis(),
                    ),
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncoming(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!manualDisconnect) {
                    scheduleReconnect("Server closed connection ($code)")
                } else {
                    _status.value = ConnectionStatus.OFFLINE_LOCAL
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (!manualDisconnect) {
                    scheduleReconnect(t.message ?: "Network unreachable")
                }
            }
        })
    }

    private fun scheduleReconnect(reason: String) {
        if (reconnectAttempt >= MAX_RECONNECT_ATTEMPTS || activeUrl.isBlank()) {
            _status.value = ConnectionStatus.ERROR
            _lastError.value = "$reason — switch to Offline Practice or verify wss:// server."
            return
        }
        reconnectAttempt += 1
        _status.value = ConnectionStatus.RECONNECTING
        _lastError.value = "Reconnecting ($reconnectAttempt/$MAX_RECONNECT_ATTEMPTS): $reason"
        val backoffMs = (1000L shl (reconnectAttempt - 1)).coerceAtMost(8000L)
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(backoffMs)
            if (!manualDisconnect) {
                openSocket()
            }
        }
    }

    override fun createRoom(uid: String, callsign: String): GameResult<Unit> {
        if (_status.value != ConnectionStatus.CONNECTED) {
            return GameResult.Err(GameError.Network("Connect to a live wss:// server before creating a room."))
        }
        sendPacket(
            NetworkPacket(
                type = "CREATE_ROOM",
                uid = uid,
                callsign = callsign,
                sentEpochMs = System.currentTimeMillis(),
            ),
        )
        return GameResult.Ok(Unit)
    }

    override fun joinRoom(roomCode: String, uid: String, callsign: String): GameResult<Unit> {
        if (_status.value != ConnectionStatus.CONNECTED) {
            return GameResult.Err(GameError.Network("Connect to a live wss:// server before joining a room."))
        }
        val codeRes = InputValidator.validateRoomCode(roomCode)
        if (codeRes is GameResult.Err) return codeRes
        val cleanCode = (codeRes as GameResult.Ok).value
        sendPacket(
            NetworkPacket(
                type = "JOIN_ROOM",
                roomCode = cleanCode,
                uid = uid,
                callsign = callsign,
                sentEpochMs = System.currentTimeMillis(),
            ),
        )
        return GameResult.Ok(Unit)
    }

    override fun sendPlayerState(
        uid: String,
        callsign: String,
        x: Float,
        y: Float,
        z: Float,
        yawDeg: Float,
        health: Float,
    ) {
        if (_status.value != ConnectionStatus.CONNECTED) return
        sendPacket(
            NetworkPacket(
                type = "PLAYER_STATE",
                roomCode = _roomState.value.roomCode,
                uid = uid,
                callsign = callsign,
                x = x,
                y = y,
                z = z,
                yawDeg = yawDeg,
                health = health,
                sentEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    override fun disconnect() {
        manualDisconnect = true
        reconnectJob?.cancel()
        activeSocket?.close(1000, "Client left")
        activeSocket = null
        _status.value = ConnectionStatus.OFFLINE_LOCAL
        _roomState.value = RoomStateSnapshot()
    }

    private fun sendPacket(packet: NetworkPacket) {
        activeSocket?.send(gson.toJson(packet))
    }

    internal fun handleIncoming(rawJson: String) {
        val packet = runCatching { gson.fromJson(rawJson, NetworkPacket::class.java) }.getOrNull() ?: return
        when (packet.type) {
            "ROOM_STATE", "MATCH_SNAPSHOT" -> {
                val rtt = if (packet.sentEpochMs > 0L) {
                    (System.currentTimeMillis() - packet.sentEpochMs).toInt().coerceIn(1, 999)
                } else {
                    _roomState.value.latencyMs
                }
                _roomState.value = _roomState.value.copy(
                    roomCode = packet.roomCode.ifBlank { _roomState.value.roomCode },
                    players = packet.players ?: _roomState.value.players,
                    matchStarted = packet.matchStarted ?: _roomState.value.matchStarted,
                    latencyMs = rtt,
                )
            }
            "ERROR" -> {
                _lastError.value = packet.error ?: "Server rejected request"
            }
        }
    }

    companion object {
        private const val MAX_RECONNECT_ATTEMPTS = 4
    }
}
