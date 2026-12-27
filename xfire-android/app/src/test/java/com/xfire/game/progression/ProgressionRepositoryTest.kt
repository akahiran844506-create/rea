package com.xfire.game.progression

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.xfire.game.security.AndroidKeystoreSaveCipher
import com.xfire.game.security.EncryptedEnvelope
import com.xfire.game.security.EncryptedSaveVault
import com.xfire.game.security.SaveCipher
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

private class PassThroughTestCipher : SaveCipher {
    override fun encrypt(plainText: String, aad: ByteArray): EncryptedEnvelope {
        val bytes = plainText.toByteArray(StandardCharsets.UTF_8)
        return EncryptedEnvelope("dGVzdGl2", bytes.toByteString().base64(), AndroidKeystoreSaveCipher.sha256Hex(bytes))
    }

    override fun decrypt(envelope: EncryptedEnvelope, aad: ByteArray): String =
        String(envelope.ciphertextBase64.decodeBase64()!!.toByteArray(), StandardCharsets.UTF_8)
}

class ProgressionRepositoryTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun newRepo(): ProgressionRepository {
        val file = tmp.newFile("prog_test.preferences_pb").also { it.delete() }
        val store = PreferenceDataStoreFactory.createWithPath(
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            produceFile = { file.absolutePath.toPath() },
        )
        return ProgressionRepository(EncryptedSaveVault(store, PassThroughTestCipher()))
    }

    @Test
    fun matchOutcomesAwardXpUnlockMissionsAndAdvanceSupplyPass() = runBlocking {
        val repo = newRepo()
        repo.load()
        assertEquals(250, repo.state.value.credits)
        assertFalse(repo.unlockOperative("kairo"))

        val (xp, credits) = repo.recordMatchOutcome(
            MatchOutcomeSummary(
                isTraining = false,
                victory = true,
                placement = 1,
                totalContenders = 16,
                eliminations = 6,
                damageDealt = 680,
                survivalSeconds = 180,
                trainingTargetsDestroyed = 0,
            ),
        )
        assertTrue(xp > 100)
        assertTrue(credits > 100)
        assertTrue(repo.state.value.level >= 2)
        assertTrue(repo.claimMission("m_drop"))
        assertTrue(repo.claimMission("m_elims"))
        assertTrue(repo.claimRewardTier(2))
        assertTrue("solar_flare" in repo.state.value.unlockedWeaponFinishIds)
        assertTrue(repo.unlockOperative("kairo"))
        assertEquals("kairo", repo.state.value.selectedOperativeId)
    }
}
