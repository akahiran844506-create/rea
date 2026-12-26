package com.rea.agent.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rea.agent.model.SecretSlot
import com.rea.agent.model.StoredSecretSummary
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

data class EncryptedPayload(
    val ivBase64: String,
    val ciphertextBase64: String,
) {
    fun serialize(): String = "$FORMAT_VERSION:$ivBase64:$ciphertextBase64"

    companion object {
        private const val FORMAT_VERSION = "v1"

        fun parse(encoded: String): EncryptedPayload? {
            val parts = encoded.split(':')
            if (parts.size != 3 || parts[0] != FORMAT_VERSION) return null
            if (parts[1].isEmpty() || parts[2].isEmpty()) return null
            return EncryptedPayload(ivBase64 = parts[1], ciphertextBase64 = parts[2])
        }
    }
}

interface ApiKeyCipher {
    fun encrypt(plainText: String, associatedData: ByteArray): EncryptedPayload
    fun decrypt(payload: EncryptedPayload, associatedData: ByteArray): String
}

class AndroidKeystoreAeadCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : ApiKeyCipher {

    override fun encrypt(plainText: String, associatedData: ByteArray): EncryptedPayload {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        cipher.updateAAD(associatedData)
        val ciphertext = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        val iv = cipher.iv
        return EncryptedPayload(
            ivBase64 = iv.toByteString().base64(),
            ciphertextBase64 = ciphertext.toByteString().base64(),
        )
    }

    override fun decrypt(payload: EncryptedPayload, associatedData: ByteArray): String {
        val iv = payload.ivBase64.decodeBase64()?.toByteArray()
            ?: throw GeneralSecurityException("Malformed IV encoding")
        val ciphertext = payload.ciphertextBase64.decodeBase64()?.toByteArray()
            ?: throw GeneralSecurityException("Malformed ciphertext encoding")
        val secretKey = getExistingSecretKey()
            ?: throw GeneralSecurityException("Keystore key missing for $keyAlias")
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        cipher.updateAAD(associatedData)
        val plainBytes = cipher.doFinal(ciphertext)
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    private fun getExistingSecretKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val entry = keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry
        return entry?.secretKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "rea.agent.keystore.aes256gcm.v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_SIZE_BITS = 256
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}

object SecretMasker {
    fun mask(rawSecret: String): String {
        val trimmed = rawSecret.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.length <= 6 -> "••••${trimmed.takeLast(2)}"
            trimmed.length <= 10 -> "••••${trimmed.takeLast(3)}"
            else -> "${trimmed.take(4)}••••${trimmed.takeLast(4)}"
        }
    }

    fun redactFromText(message: String, secret: String?): String {
        if (secret.isNullOrBlank()) return message
        return message.replace(secret, "[REDACTED]")
    }
}

sealed interface SecretReadResult {
    data class Found(val plainText: String) : SecretReadResult
    data object Missing : SecretReadResult
    data class Corrupted(val reason: String) : SecretReadResult
}

class SecureApiKeyVault(
    private val dataStore: DataStore<Preferences>,
    private val cipher: ApiKeyCipher,
    private val nowEpochMs: () -> Long = { System.currentTimeMillis() },
) {
    val summaries: Flow<Map<SecretSlot, StoredSecretSummary>> = dataStore.data.map { prefs ->
        buildMap {
            for (slot in SecretSlot.entries) {
                val encoded = prefs[cipherKey(slot)]
                if (!encoded.isNullOrBlank()) {
                    val hint = prefs[hintKey(slot)].orEmpty().ifBlank { "••••" }
                    val updatedAt = prefs[updatedKey(slot)] ?: 0L
                    val parsedValid = EncryptedPayload.parse(encoded) != null
                    put(
                        slot,
                        StoredSecretSummary(
                            slot = slot,
                            maskedHint = hint,
                            updatedAtEpochMs = updatedAt,
                            isCorrupted = !parsedValid,
                        ),
                    )
                }
            }
        }
    }

    suspend fun saveSecret(slot: SecretSlot, rawValue: String) {
        val cleaned = rawValue.trim()
        require(cleaned.isNotEmpty()) { "Secret value must not be blank" }
        val payload = withContext(Dispatchers.IO) {
            cipher.encrypt(
                plainText = cleaned,
                associatedData = slot.storageKey.toByteArray(StandardCharsets.UTF_8),
            )
        }
        val hint = SecretMasker.mask(cleaned)
        val timestamp = nowEpochMs()
        dataStore.edit { prefs ->
            prefs[cipherKey(slot)] = payload.serialize()
            prefs[hintKey(slot)] = hint
            prefs[updatedKey(slot)] = timestamp
        }
    }

    suspend fun readSecret(slot: SecretSlot): SecretReadResult {
        val encoded = dataStore.data.first()[cipherKey(slot)]
        if (encoded.isNullOrBlank()) return SecretReadResult.Missing
        val payload = EncryptedPayload.parse(encoded)
            ?: return SecretReadResult.Corrupted("Invalid encrypted envelope for ${slot.displayName}")
        return withContext(Dispatchers.IO) {
            try {
                val decrypted = cipher.decrypt(
                    payload = payload,
                    associatedData = slot.storageKey.toByteArray(StandardCharsets.UTF_8),
                )
                SecretReadResult.Found(decrypted)
            } catch (error: GeneralSecurityException) {
                SecretReadResult.Corrupted(error.message ?: "Keystore decryption failed")
            } catch (error: IllegalArgumentException) {
                SecretReadResult.Corrupted(error.message ?: "Malformed secret bytes")
            }
        }
    }

    suspend fun deleteSecret(slot: SecretSlot) {
        dataStore.edit { prefs ->
            prefs.remove(cipherKey(slot))
            prefs.remove(hintKey(slot))
            prefs.remove(updatedKey(slot))
        }
    }

    suspend fun clearAllSecrets() {
        dataStore.edit { prefs ->
            for (slot in SecretSlot.entries) {
                prefs.remove(cipherKey(slot))
                prefs.remove(hintKey(slot))
                prefs.remove(updatedKey(slot))
            }
        }
    }

    private fun cipherKey(slot: SecretSlot) = stringPreferencesKey("secret_cipher_${slot.storageKey}")
    private fun hintKey(slot: SecretSlot) = stringPreferencesKey("secret_hint_${slot.storageKey}")
    private fun updatedKey(slot: SecretSlot) = longPreferencesKey("secret_updated_${slot.storageKey}")
}
