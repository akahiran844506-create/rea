package com.xfire.game.progression

import com.google.gson.Gson
import com.xfire.game.core.GameResult
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.security.EncryptedSaveVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class MatchOutcomeSummary(
    val isTraining: Boolean,
    val victory: Boolean,
    val placement: Int,
    val totalContenders: Int,
    val eliminations: Int,
    val damageDealt: Int,
    val survivalSeconds: Int,
    val trainingTargetsDestroyed: Int,
)

class ProgressionRepository(
    private val vault: EncryptedSaveVault,
    private val gson: Gson = Gson(),
) {
    private val _state = MutableStateFlow(PlayerProgressionState())
    val state: StateFlow<PlayerProgressionState> = _state.asStateFlow()

    suspend fun load(): PlayerProgressionState {
        return when (val result = vault.readEncrypted(PROGRESSION_SLOT)) {
            is GameResult.Ok -> {
                val parsed = result.value?.let { raw ->
                    runCatching { gson.fromJson(raw, PlayerProgressionState::class.java) }.getOrNull()
                } ?: PlayerProgressionState()
                _state.value = parsed
                parsed
            }
            is GameResult.Err -> {
                val fresh = PlayerProgressionState()
                _state.value = fresh
                saveInternal(fresh)
                fresh
            }
        }
    }

    suspend fun selectOperative(operativeId: String): Boolean {
        val current = _state.value
        if (operativeId !in current.unlockedOperativeIds) return false
        val updated = current.copy(selectedOperativeId = operativeId)
        _state.value = updated
        saveInternal(updated)
        return true
    }

    suspend fun unlockOperative(operativeId: String): Boolean {
        val spec = ProgressionCatalog.operatives.firstOrNull { it.id == operativeId } ?: return false
        val current = _state.value
        if (operativeId in current.unlockedOperativeIds) {
            return selectOperative(operativeId)
        }
        if (current.credits < spec.unlockCostCredits) return false
        val updated = current.copy(
            credits = current.credits - spec.unlockCostCredits,
            unlockedOperativeIds = current.unlockedOperativeIds + operativeId,
            selectedOperativeId = operativeId,
        )
        _state.value = updated
        saveInternal(updated)
        return true
    }

    suspend fun selectOrUnlockSkin(skinId: String): Boolean {
        val skin = ProgressionCatalog.skins.firstOrNull { it.id == skinId } ?: return false
        val current = _state.value
        val updated = if (skinId in current.unlockedSkinIds) {
            current.copy(selectedSkinId = skinId)
        } else if (current.credits >= skin.unlockCostCredits) {
            current.copy(
                credits = current.credits - skin.unlockCostCredits,
                unlockedSkinIds = current.unlockedSkinIds + skinId,
                selectedSkinId = skinId,
            )
        } else {
            return false
        }
        _state.value = updated
        saveInternal(updated)
        return true
    }

    suspend fun selectOrUnlockWeaponFinish(finishId: String): Boolean {
        val finish = ProgressionCatalog.weaponFinishes.firstOrNull { it.id == finishId } ?: return false
        val current = _state.value
        val updated = if (finishId in current.unlockedWeaponFinishIds) {
            current.copy(selectedWeaponFinishId = finishId)
        } else if (current.credits >= finish.unlockCostCredits) {
            current.copy(
                credits = current.credits - finish.unlockCostCredits,
                unlockedWeaponFinishIds = current.unlockedWeaponFinishIds + finishId,
                selectedWeaponFinishId = finishId,
            )
        } else {
            return false
        }
        _state.value = updated
        saveInternal(updated)
        return true
    }

    suspend fun setPreferredPrimaryWeapon(weaponId: String) {
        val spec = WeaponCatalog.byId(weaponId)
        val updated = _state.value.copy(preferredPrimaryWeaponId = spec.id)
        _state.value = updated
        saveInternal(updated)
    }

    suspend fun claimMission(missionId: String): Boolean {
        val mission = ProgressionCatalog.missions.firstOrNull { it.id == missionId } ?: return false
        val current = _state.value
        if (missionId in current.claimedMissionIds) return false
        val progress = current.missionProgress[missionId] ?: 0
        if (progress < mission.targetCount) return false
        val updated = current.copy(
            xp = current.xp + mission.rewardXp,
            credits = current.credits + mission.rewardCredits,
            claimedMissionIds = current.claimedMissionIds + missionId,
        )
        _state.value = updated
        saveInternal(updated)
        return true
    }

    suspend fun claimRewardTier(level: Int): Boolean {
        val tier = ProgressionCatalog.rewardTiers.firstOrNull { it.level == level } ?: return false
        val current = _state.value
        if (current.level < tier.level || level in current.claimedRewardLevels) return false
        val nextSkins = tier.unlockedSkinId?.let { current.unlockedSkinIds + it } ?: current.unlockedSkinIds
        val nextFinishes = tier.unlockedFinishId?.let { current.unlockedWeaponFinishIds + it } ?: current.unlockedWeaponFinishIds
        val updated = current.copy(
            credits = current.credits + tier.bonusCredits,
            unlockedSkinIds = nextSkins,
            unlockedWeaponFinishIds = nextFinishes,
            claimedRewardLevels = current.claimedRewardLevels + level,
        )
        _state.value = updated
        saveInternal(updated)
        return true
    }

    suspend fun recordMatchOutcome(summary: MatchOutcomeSummary): Pair<Int, Int> {
        val current = _state.value
        val earnedXp = if (summary.isTraining) {
            (summary.trainingTargetsDestroyed * 10).coerceIn(15, 120)
        } else {
            val base = 35 + summary.survivalSeconds / 3 + summary.eliminations * 28
            if (summary.victory) base + 90 else base
        }
        val earnedCredits = if (summary.isTraining) {
            (summary.trainingTargetsDestroyed * 8).coerceIn(10, 100)
        } else {
            val base = 25 + summary.survivalSeconds / 4 + summary.eliminations * 30
            if (summary.victory) base + 120 else base
        }

        val nextProgress = current.missionProgress.toMutableMap()
        if (summary.isTraining) {
            nextProgress["m_training"] = (nextProgress["m_training"] ?: 0) + summary.trainingTargetsDestroyed
        } else {
            nextProgress["m_drop"] = (nextProgress["m_drop"] ?: 0) + 1
            nextProgress["m_elims"] = (nextProgress["m_elims"] ?: 0) + summary.eliminations
            nextProgress["m_survive"] = (nextProgress["m_survive"] ?: 0) + summary.survivalSeconds
            if (summary.victory) {
                nextProgress["m_victory"] = (nextProgress["m_victory"] ?: 0) + 1
            }
        }

        val updated = current.copy(
            xp = current.xp + earnedXp,
            credits = current.credits + earnedCredits,
            missionProgress = nextProgress,
            matchesPlayed = if (summary.isTraining) current.matchesPlayed else current.matchesPlayed + 1,
            victories = if (!summary.isTraining && summary.victory) current.victories + 1 else current.victories,
            totalEliminations = current.totalEliminations + summary.eliminations,
            totalDamageDealt = current.totalDamageDealt + summary.damageDealt,
            totalSurvivalSeconds = current.totalSurvivalSeconds + summary.survivalSeconds,
            trainingTargetsHit = current.trainingTargetsHit + summary.trainingTargetsDestroyed,
        )
        _state.value = updated
        saveInternal(updated)
        return earnedXp to earnedCredits
    }

    private suspend fun saveInternal(state: PlayerProgressionState) {
        vault.writeEncrypted(PROGRESSION_SLOT, gson.toJson(state))
    }

    companion object {
        private const val PROGRESSION_SLOT = "player_progression"
    }
}
