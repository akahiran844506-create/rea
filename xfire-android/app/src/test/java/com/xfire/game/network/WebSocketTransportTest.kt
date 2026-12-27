package com.xfire.game.network

import com.xfire.game.core.GameResult
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSocketTransportTest {
    @Test
    fun transportRejectsCleartextWsAndOfflineRoomActions() {
        val transport = WebSocketMultiplayerTransport(OkHttpClient())
        assertEquals(ConnectionStatus.OFFLINE_LOCAL, transport.status.value)

        val badUrl = transport.connect("ws://insecure.example.com", "UID1", "Striker-01", null)
        assertTrue(badUrl is GameResult.Err)
        assertEquals(ConnectionStatus.ERROR, transport.status.value)

        val offlineCreate = transport.createRoom("UID1", "Striker-01")
        assertTrue(offlineCreate is GameResult.Err)

        val offlineJoin = transport.joinRoom("ABCD", "UID1", "Striker-01")
        assertTrue(offlineJoin is GameResult.Err)
    }

    @Test
    fun incomingSnapshotUpdatesRoomPlayersAndMatchStatus() {
        val transport = WebSocketMultiplayerTransport(OkHttpClient())
        val payload = """
            {
              "type": "ROOM_STATE",
              "roomCode": "XF77",
              "matchStarted": true,
              "players": [
                {"uid":"U1","callsign":"VexPlayer","teamId":0,"x":10.0,"y":3.0,"z":-5.0,"yawDeg":45.0,"health":95.0,"alive":true}
              ]
            }
        """.trimIndent()
        transport.handleIncoming(payload)

        assertEquals("XF77", transport.roomState.value.roomCode)
        assertTrue(transport.roomState.value.matchStarted)
        assertEquals(1, transport.roomState.value.players.size)
        assertEquals("VexPlayer", transport.roomState.value.players.first().callsign)
    }
}
