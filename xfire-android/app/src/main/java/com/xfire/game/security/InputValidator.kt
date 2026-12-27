package com.xfire.game.security

import com.xfire.game.core.GameError
import com.xfire.game.core.GameResult
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object InputValidator {
    private val CALLSIGN_PATTERN = Regex("^[A-Za-z0-9_\\- ]{3,16}$")
    private val ROOM_CODE_PATTERN = Regex("^[A-Z0-9]{4,10}$")

    fun validateCallsign(raw: String): GameResult<String> {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        if (trimmed.length < 3 || trimmed.length > 16) {
            return GameResult.Err(
                GameError.Validation("Callsign must be 3 to 16 characters."),
            )
        }
        if (!CALLSIGN_PATTERN.matches(trimmed)) {
            return GameResult.Err(
                GameError.Validation("Use letters, numbers, spaces, '-' or '_' only."),
            )
        }
        return GameResult.Ok(trimmed)
    }

    fun validateRoomCode(raw: String): GameResult<String> {
        val normalized = raw.trim().uppercase()
        if (!ROOM_CODE_PATTERN.matches(normalized)) {
            return GameResult.Err(
                GameError.Validation("Room code must be 4 to 10 alphanumeric characters."),
            )
        }
        return GameResult.Ok(normalized)
    }

    fun validateMultiplayerEndpoint(rawUrl: String): GameResult<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return GameResult.Err(GameError.Validation("Server endpoint cannot be empty."))
        }
        val normalizedForParse = when {
            trimmed.startsWith("wss://", ignoreCase = true) -> "https://" + trimmed.substring(6)
            trimmed.startsWith("ws://", ignoreCase = true) ->
                return GameResult.Err(
                    GameError.Security("Cleartext ws:// is disabled; use secure wss:// or https://."),
                )
            else -> trimmed
        }
        val parsed = normalizedForParse.toHttpUrlOrNull()
            ?: return GameResult.Err(GameError.Validation("Invalid server URL format."))
        if (!parsed.isHttps) {
            return GameResult.Err(
                GameError.Security("Only encrypted TLS (wss:// or https://) endpoints are permitted."),
            )
        }
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) {
            return GameResult.Err(
                GameError.Security("Embedded URL credentials are not permitted."),
            )
        }
        val output = if (trimmed.startsWith("https://", ignoreCase = true)) {
            "wss://" + trimmed.substring(8)
        } else {
            trimmed
        }
        return GameResult.Ok(output)
    }
}
