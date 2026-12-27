package com.xfire.game.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.xfire.game.core.GameError
import com.xfire.game.core.GameResult
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath

data class EncryptedEnvelope(
    val ivBase64: String,
    val ciphertextBase64: String,
    val sha256Hex: String,
) {
    fun serialize(): String = "$FORMAT_VERSION:$ivBase64:$ciphertextBase64:$sha256Hex"

    companion object {
        private const val FORMAT_VERSION = "xfv1"

        fun parse(raw: String): EncryptedEnvelope? {
            val parts = raw.split(':')
            if (parts.size != 4 || parts[0] != FORMAT_VERSION) return null
            if (parts[1].isEmpty() || parts[2].isEmpty() || parts[3].length != 64) return null
            return EncryptedEnvelope(
                ivBase64 = parts[1],
                ciphertextBase64 = parts[2],
                sha256Hex = parts[3],
            )
        }
    }
}

interface SaveCipher {
    fun encrypt(plainText: String, aad: ByteArray): EncryptedEnvelope
    fun decrypt(envelope: EncryptedEnvelope, aad: ByteArray): String
}

class AndroidKeystoreSaveCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SaveCipher {
    override fun encrypt(plainText: String, aad: ByteArray): EncryptedEnvelope {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        cipher.updateAAD(aad)
        val plainBytes = plainText.toByteArray(StandardCharsets.UTF_8)
        val encrypted = cipher.doFinal(plainBytes)
        return EncryptedEnvelope(
            ivBase64 = cipher.iv.toByteString().base64(),
            ciphertextBase64 = encrypted.toByteString().base64(),
            sha256Hex = sha256Hex(plainBytes),
        )
    }

    override fun decrypt(envelope: EncryptedEnvelope, aad: ByteArray): String {
        val iv = envelope.ivBase64.decodeBase64()?.toByteArray()
            ?: throw GeneralSecurityException("Invalid IV encoding")
        val ciphertext = envelope.ciphertextBase64.decodeBase64()?.toByteArray()
            ?: throw GeneralSecurityException("Invalid ciphertext encoding")
        val secretKey = getExistingSecretKey()
            ?: throw GeneralSecurityException("Keystore key unavailable")
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val plainBytes = cipher.doFinal(ciphertext)
        val actualHash = sha256Hex(plainBytes)
        if (!actualHash.equals(envelope.sha256Hex, ignoreCase = true)) {
            throw GeneralSecurityException("Save integrity checksum mismatch")
        }
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    private fun getExistingSecretKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return (ks.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "com.xfire.game.save.aes256gcm.v1"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}

object XFireDataStoreFactory {
    fun createStore(context: Context, fileName: String): DataStore<Preferences> {
        val target = context.filesDir.resolve("datastore/$fileName")
        target.parentFile?.mkdirs()
        return PreferenceDataStoreFactory.createWithPath(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { target.absolutePath.toPath() },
        )
    }
}

class EncryptedSaveVault(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SaveCipher,
) {
    suspend fun writeEncrypted(slotName: String, plainJson: String): GameResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val aad = slotName.toByteArray(StandardCharsets.UTF_8)
                val envelope = cipher.encrypt(plainJson, aad)
                val key = stringPreferencesKey("enc_$slotName")
                dataStore.edit { prefs ->
                    prefs[key] = envelope.serialize()
                }
                GameResult.Ok(Unit)
            } catch (error: Exception) {
                GameResult.Err(
                    GameError.Storage("Failed encrypting $slotName: ${error.message ?: "unknown"}"),
                )
            }
        }

    suspend fun readEncrypted(slotName: String): GameResult<String?> =
        withContext(Dispatchers.IO) {
            try {
                val key = stringPreferencesKey("enc_$slotName")
                val encoded = dataStore.data.first()[key] ?: return@withContext GameResult.Ok(null)
                val envelope = EncryptedEnvelope.parse(encoded)
                    ?: return@withContext GameResult.Err(
                        GameError.Security("Corrupted encrypted save envelope for $slotName"),
                    )
                val plain = cipher.decrypt(
                    envelope = envelope,
                    aad = slotName.toByteArray(StandardCharsets.UTF_8),
                )
                GameResult.Ok(plain)
            } catch (error: GeneralSecurityException) {
                GameResult.Err(
                    GameError.Security("Save verification failed for $slotName: ${error.message}"),
                )
            } catch (error: Exception) {
                GameResult.Err(
                    GameError.Storage("Failed reading $slotName: ${error.message ?: "unknown"}"),
                )
            }
        }

    suspend fun deleteSlot(slotName: String) {
        val key = stringPreferencesKey("enc_$slotName")
        dataStore.edit { prefs -> prefs.remove(key) }
    }
}
