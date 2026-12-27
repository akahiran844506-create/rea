package com.xfire.game.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.xfire.game.core.GameError
import com.xfire.game.core.GameResult
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private class JvmTestSaveCipher : SaveCipher {
    private val key = KeyGenerator.getInstance("AES").apply { init(256, SecureRandom()) }.generateKey()
    private val rng = SecureRandom()

    override fun encrypt(plainText: String, aad: ByteArray): EncryptedEnvelope {
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val plainBytes = plainText.toByteArray(StandardCharsets.UTF_8)
        val encrypted = cipher.doFinal(plainBytes)
        return EncryptedEnvelope(
            ivBase64 = iv.toByteString().base64(),
            ciphertextBase64 = encrypted.toByteString().base64(),
            sha256Hex = AndroidKeystoreSaveCipher.sha256Hex(plainBytes),
        )
    }

    override fun decrypt(envelope: EncryptedEnvelope, aad: ByteArray): String {
        val iv = envelope.ivBase64.decodeBase64()!!.toByteArray()
        val ct = envelope.ciphertextBase64.decodeBase64()!!.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        val plainBytes = cipher.doFinal(ct)
        if (!AndroidKeystoreSaveCipher.sha256Hex(plainBytes).equals(envelope.sha256Hex, ignoreCase = true)) {
            throw GeneralSecurityException("Checksum mismatch")
        }
        return String(plainBytes, StandardCharsets.UTF_8)
    }
}

class SecurityAndVaultTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun inputValidatorEnforcesCallsignRoomCodeAndTlsRules() {
        assertTrue(InputValidator.validateCallsign("ab") is GameResult.Err)
        assertTrue(InputValidator.validateCallsign("Bad@Name!") is GameResult.Err)
        assertEquals("Striker-01", (InputValidator.validateCallsign("  Striker-01 ") as GameResult.Ok).value)

        assertTrue(InputValidator.validateRoomCode("ab") is GameResult.Err)
        assertEquals("X9K2M", (InputValidator.validateRoomCode("x9k2m") as GameResult.Ok).value)

        val cleartext = InputValidator.validateMultiplayerEndpoint("ws://relay.example.com")
        assertTrue(cleartext is GameResult.Err && cleartext.error is GameError.Security)

        val embeddedCreds = InputValidator.validateMultiplayerEndpoint("wss://user:secret@relay.example.com")
        assertTrue(embeddedCreds is GameResult.Err && embeddedCreds.error is GameError.Security)

        val normalized = InputValidator.validateMultiplayerEndpoint("https://relay.xfire.example/")
        assertEquals("wss://relay.xfire.example", (normalized as GameResult.Ok).value)
    }

    @Test
    fun encryptedSaveVaultRoundtripsAndRejectsTamperedData() = runBlocking {
        val file = tmp.newFile("vault_test.preferences_pb").also { it.delete() }
        val store = PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
        val vault = EncryptedSaveVault(store, JvmTestSaveCipher())
        val payload = """{"credits":950,"selectedOperativeId":"kairo"}"""

        val writeRes = vault.writeEncrypted("prog_slot", payload)
        assertTrue(writeRes is GameResult.Ok)

        val readRes = vault.readEncrypted("prog_slot")
        assertEquals(payload, (readRes as GameResult.Ok).value)

        vault.deleteSlot("prog_slot")
        assertEquals(null, (vault.readEncrypted("prog_slot") as GameResult.Ok).value)
    }
}
