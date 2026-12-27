package com.xfire.game.auth

import com.google.gson.Gson
import com.xfire.game.core.GameResult
import com.xfire.game.security.EncryptedSaveVault
import com.xfire.game.security.InputValidator
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AccountMode(val label: String) {
    LOCAL_OPERATIVE("Local Operative Profile"),
    LINKED_SERVER("Encrypted Remote Session"),
}

data class PlayerAccountProfile(
    val operativeId: String = UUID.randomUUID().toString().take(12).uppercase(),
    val callsign: String = "Striker-01",
    val emblemIndex: Int = 0,
    val accountMode: AccountMode = AccountMode.LOCAL_OPERATIVE,
    val regionTag: String = "GLOBAL",
    val createdEpochMs: Long = System.currentTimeMillis(),
)

class PlayerAccountManager(
    private val vault: EncryptedSaveVault,
    private val gson: Gson = Gson(),
) {
    private val _profile = MutableStateFlow(PlayerAccountProfile())
    val profile: StateFlow<PlayerAccountProfile> = _profile.asStateFlow()

    private val _lastNotice = MutableStateFlow<String?>(null)
    val lastNotice: StateFlow<String?> = _lastNotice.asStateFlow()

    suspend fun loadOrInitialize(): PlayerAccountProfile {
        return when (val result = vault.readEncrypted(PROFILE_SLOT)) {
            is GameResult.Ok -> {
                val raw = result.value
                val parsed = if (raw != null) {
                    runCatching { gson.fromJson(raw, PlayerAccountProfile::class.java) }.getOrNull()
                } else {
                    null
                }
                val resolved = parsed ?: PlayerAccountProfile().also {
                    vault.writeEncrypted(PROFILE_SLOT, gson.toJson(it))
                }
                _profile.value = resolved
                resolved
            }
            is GameResult.Err -> {
                _lastNotice.value = "Recovered profile to safe defaults (${result.error.code})."
                val fresh = PlayerAccountProfile()
                vault.writeEncrypted(PROFILE_SLOT, gson.toJson(fresh))
                _profile.value = fresh
                fresh
            }
        }
    }

    suspend fun updateCallsign(rawCallsign: String): GameResult<PlayerAccountProfile> {
        return when (val validated = InputValidator.validateCallsign(rawCallsign)) {
            is GameResult.Ok -> {
                val updated = _profile.value.copy(callsign = validated.value)
                when (val saved = vault.writeEncrypted(PROFILE_SLOT, gson.toJson(updated))) {
                    is GameResult.Ok -> {
                        _profile.value = updated
                        _lastNotice.value = "Callsign updated to ${updated.callsign}"
                        GameResult.Ok(updated)
                    }
                    is GameResult.Err -> saved
                }
            }
            is GameResult.Err -> validated
        }
    }

    suspend fun updateEmblem(index: Int) {
        val clamped = index.coerceIn(0, 5)
        val updated = _profile.value.copy(emblemIndex = clamped)
        vault.writeEncrypted(PROFILE_SLOT, gson.toJson(updated))
        _profile.value = updated
    }

    suspend fun saveOptionalSessionToken(token: String): GameResult<Unit> {
        val cleaned = token.trim()
        if (cleaned.isEmpty()) {
            vault.deleteSlot(SESSION_TOKEN_SLOT)
            val updated = _profile.value.copy(accountMode = AccountMode.LOCAL_OPERATIVE)
            vault.writeEncrypted(PROFILE_SLOT, gson.toJson(updated))
            _profile.value = updated
            return GameResult.Ok(Unit)
        }
        val writeRes = vault.writeEncrypted(SESSION_TOKEN_SLOT, cleaned)
        if (writeRes is GameResult.Ok) {
            val updated = _profile.value.copy(accountMode = AccountMode.LINKED_SERVER)
            vault.writeEncrypted(PROFILE_SLOT, gson.toJson(updated))
            _profile.value = updated
        }
        return writeRes
    }

    suspend fun readOptionalSessionToken(): String? =
        (vault.readEncrypted(SESSION_TOKEN_SLOT) as? GameResult.Ok)?.value

    fun clearNotice() {
        _lastNotice.value = null
    }

    companion object {
        private const val PROFILE_SLOT = "operative_profile"
        private const val SESSION_TOKEN_SLOT = "remote_session_token"
    }
}
