package com.rea.agent.security

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rea.agent.model.SecretSlot
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class JvmAesGcmCipher : ApiKeyCipher {
    private val key: SecretKey = KeyGenerator.getInstance("AES").apply {
        init(256, SecureRandom())
    }.generateKey()
    private val random = SecureRandom()

    override fun encrypt(plainText: String, associatedData: ByteArray): EncryptedPayload {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(associatedData)
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return EncryptedPayload(
            ivBase64 = iv.toByteString().base64(),
            ciphertextBase64 = encrypted.toByteString().base64(),
        )
    }

    override fun decrypt(payload: EncryptedPayload, associatedData: ByteArray): String {
        val iv = payload.ivBase64.decodeBase64()!!.toByteArray()
        val ciphertext = payload.ciphertextBase64.decodeBase64()!!.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(associatedData)
        return String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
    }
}

class ApiKeyVaultTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newDataStore(name: String = "secrets.preferences_pb"): DataStore<Preferences> {
        val file = tempFolder.newFile(name)
        file.delete()
        return PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
    }

    @Test
    fun savedKeyIsEncryptedInDataStoreAndMaskedInSummaries() = runBlocking {
        val store = newDataStore()
        val vault = SecureApiKeyVault(store, JvmAesGcmCipher(), nowEpochMs = { 12345L })
        val rawSecret = "AIzaSyExampleSecretValue9876"

        vault.saveSecret(SecretSlot.LLM_GEMINI, "  $rawSecret  ")

        val rawStoredValues = store.data.first().asMap().values.map { it.toString() }
        assertTrue(rawStoredValues.none { it.contains(rawSecret) })

        val summary = vault.summaries.first()[SecretSlot.LLM_GEMINI]
        assertEquals("AIza••••9876", summary?.maskedHint)
        assertEquals(12345L, summary?.updatedAtEpochMs)
        assertFalse(summary?.isCorrupted ?: true)

        assertEquals(SecretReadResult.Found(rawSecret), vault.readSecret(SecretSlot.LLM_GEMINI))
    }

    @Test
    fun crossSlotCiphertextSwapFailsAadVerification() = runBlocking {
        val store = newDataStore()
        val vault = SecureApiKeyVault(store, JvmAesGcmCipher())
        vault.saveSecret(SecretSlot.LLM_GEMINI, "gemini-key-secret")

        val copiedCipher = store.data.first()[stringPreferencesKey("secret_cipher_gemini_api_key")]!!
        store.edit { prefs ->
            prefs[stringPreferencesKey("secret_cipher_groq_api_key")] = copiedCipher
        }

        val result = vault.readSecret(SecretSlot.LLM_GROQ)
        assertTrue(result is SecretReadResult.Corrupted)
    }

    @Test
    fun deleteAndClearRemoveStoredSecrets() = runBlocking {
        val store = newDataStore()
        val vault = SecureApiKeyVault(store, JvmAesGcmCipher())
        vault.saveSecret(SecretSlot.LLM_GEMINI, "secret-one-1234")
        vault.saveSecret(SecretSlot.SEARCH_TAVILY, "secret-two-5678")

        vault.deleteSecret(SecretSlot.LLM_GEMINI)
        assertEquals(SecretReadResult.Missing, vault.readSecret(SecretSlot.LLM_GEMINI))
        assertEquals(1, vault.summaries.first().size)

        vault.clearAllSecrets()
        assertTrue(vault.summaries.first().isEmpty())
        assertEquals(SecretReadResult.Missing, vault.readSecret(SecretSlot.SEARCH_TAVILY))
    }

    @Test
    fun secretMaskerRedactsSecretsFromErrorMessages() {
        val redacted = SecretMasker.redactFromText(
            message = "HTTP failed using gsk_secret_token_999 on host",
            secret = "gsk_secret_token_999",
        )
        assertFalse(redacted.contains("gsk_secret_token_999"))
        assertTrue(redacted.contains("[REDACTED]"))
    }
}
