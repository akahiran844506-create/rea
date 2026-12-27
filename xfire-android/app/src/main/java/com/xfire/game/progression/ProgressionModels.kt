package com.xfire.game.progression

data class OperativeSpec(
    val id: String,
    val name: String,
    val roleTitle: String,
    val bio: String,
    val passiveBonusLabel: String,
    val sprintSpeedMultiplier: Float,
    val bonusArmorCapacity: Float,
    val medkitSpeedMultiplier: Float,
    val primaryColorHex: Long,
    val accentColorHex: Long,
    val unlockCostCredits: Int,
)

data class OperativeSkin(
    val id: String,
    val name: String,
    val armorColorHex: Long,
    val trimColorHex: Long,
    val visorColorHex: Long,
    val unlockCostCredits: Int,
)

data class WeaponFinish(
    val id: String,
    val name: String,
    val bodyColorHex: Long,
    val accentColorHex: Long,
    val unlockCostCredits: Int,
)

data class MissionDefinition(
    val id: String,
    val title: String,
    val description: String,
    val targetCount: Int,
    val rewardXp: Int,
    val rewardCredits: Int,
)

data class RewardTierDefinition(
    val level: Int,
    val title: String,
    val rewardLabel: String,
    val bonusCredits: Int,
    val unlockedSkinId: String? = null,
    val unlockedFinishId: String? = null,
)

data class PlayerProgressionState(
    val xp: Int = 0,
    val credits: Int = 250,
    val unlockedOperativeIds: Set<String> = setOf("vex"),
    val selectedOperativeId: String = "vex",
    val unlockedSkinIds: Set<String> = setOf("obsidian_ops"),
    val selectedSkinId: String = "obsidian_ops",
    val unlockedWeaponFinishIds: Set<String> = setOf("factory_carbon"),
    val selectedWeaponFinishId: String = "factory_carbon",
    val preferredPrimaryWeaponId: String = "vx7_carbine",
    val missionProgress: Map<String, Int> = emptyMap(),
    val claimedMissionIds: Set<String> = emptySet(),
    val claimedRewardLevels: Set<Int> = emptySet(),
    val matchesPlayed: Int = 0,
    val victories: Int = 0,
    val totalEliminations: Int = 0,
    val totalDamageDealt: Int = 0,
    val totalSurvivalSeconds: Int = 0,
    val trainingTargetsHit: Int = 0,
) {
    val level: Int
        get() = (xp / 250) + 1

    val xpIntoCurrentLevel: Int
        get() = xp % 250

    val xpRequiredPerLevel: Int
        get() = 250

    val rankTitle: String
        get() = when {
            level >= 10 -> "Apex Ember"
            level >= 7 -> "Crimson Commander"
            level >= 5 -> "Solara Veteran"
            level >= 3 -> "Tactical Striker"
            else -> "Island Recruit"
        }
}

object ProgressionCatalog {
    val operatives: List<OperativeSpec> = listOf(
        OperativeSpec(
            id = "vex",
            name = "VEX",
            roleTitle = "Recon Pathfinder",
            bio = "Agile coastal scout engineered for rapid flank rotations across Solara Island.",
            passiveBonusLabel = "+8% Sprint Agility",
            sprintSpeedMultiplier = 1.08f,
            bonusArmorCapacity = 0f,
            medkitSpeedMultiplier = 1.0f,
            primaryColorHex = 0xFF00E5FF,
            accentColorHex = 0xFF1E293B,
            unlockCostCredits = 0,
        ),
        OperativeSpec(
            id = "kairo",
            name = "KAIRO",
            roleTitle = "Vanguard Breacher",
            bio = "Frontline shock specialist wearing reinforced composite chest plating.",
            passiveBonusLabel = "+15 Max Armor Capacity",
            sprintSpeedMultiplier = 1.0f,
            bonusArmorCapacity = 15f,
            medkitSpeedMultiplier = 1.0f,
            primaryColorHex = 0xFFFF5A1F,
            accentColorHex = 0xFF2B1810,
            unlockCostCredits = 300,
        ),
        OperativeSpec(
            id = "nyx",
            name = "NYX",
            roleTitle = "Combat Medic",
            bio = "Rapid-response support operative deploying micro-stabilizer stim injectors.",
            passiveBonusLabel = "+25% Faster Medkit Use",
            sprintSpeedMultiplier = 1.02f,
            bonusArmorCapacity = 5f,
            medkitSpeedMultiplier = 1.25f,
            primaryColorHex = 0xFFFACC15,
            accentColorHex = 0xFF1F2937,
            unlockCostCredits = 550,
        ),
    )

    val skins: List<OperativeSkin> = listOf(
        OperativeSkin("obsidian_ops", "Obsidian Ops", 0xFF253042, 0xFF00E5FF, 0xFF38BDF8, 0),
        OperativeSkin("ember_vanguard", "Ember Vanguard", 0xFF3B1D19, 0xFFFF5A1F, 0xFFFBBF24, 200),
        OperativeSkin("coral_recon", "Coral Tropics", 0xFF134E4A, 0xFF34D399, 0xFFA7F3D0, 320),
        OperativeSkin("solar_gold", "Solar Apex", 0xFF3F2E14, 0xFFFACC15, 0xFFFFFBEB, 500),
    )

    val weaponFinishes: List<WeaponFinish> = listOf(
        WeaponFinish("factory_carbon", "Carbon Matte", 0xFF1F2937, 0xFF64748B, 0),
        WeaponFinish("solar_flare", "Solar Flare", 0xFF7C2D12, 0xFFFF6B2B, 180),
        WeaponFinish("cyan_pulse", "Cyan Pulse", 0xFF0F172A, 0xFF00E5FF, 240),
        WeaponFinish("volcanic_gold", "Volcanic Gold", 0xFF292524, 0xFFFACC15, 420),
    )

    val missions: List<MissionDefinition> = listOf(
        MissionDefinition(
            id = "m_training",
            title = "Range Calibration",
            description = "Eliminate 8 targets in Training Mode.",
            targetCount = 8,
            rewardXp = 140,
            rewardCredits = 180,
        ),
        MissionDefinition(
            id = "m_drop",
            title = "First Island Drop",
            description = "Complete 1 Practice, Survival, or Team 4v4 match.",
            targetCount = 1,
            rewardXp = 160,
            rewardCredits = 220,
        ),
        MissionDefinition(
            id = "m_elims",
            title = "Solara Marksman",
            description = "Score 5 eliminations across live matches.",
            targetCount = 5,
            rewardXp = 250,
            rewardCredits = 320,
        ),
        MissionDefinition(
            id = "m_survive",
            title = "Storm Endurance",
            description = "Survive 150 total seconds in Battle Royale modes.",
            targetCount = 150,
            rewardXp = 200,
            rewardCredits = 260,
        ),
        MissionDefinition(
            id = "m_victory",
            title = "Island Champion",
            description = "Win 1 Battle Royale, Survival, or Team 4v4 match.",
            targetCount = 1,
            rewardXp = 350,
            rewardCredits = 500,
        ),
    )

    val rewardTiers: List<RewardTierDefinition> = listOf(
        RewardTierDefinition(1, "Drop Initiate", "Starter Operative Grant", 100),
        RewardTierDefinition(2, "Tactical Scout", "Solar Flare Finish + 150 XC", 150, unlockedFinishId = "solar_flare"),
        RewardTierDefinition(3, "Island Striker", "Ember Vanguard Skin + 200 XC", 200, unlockedSkinId = "ember_vanguard"),
        RewardTierDefinition(4, "Storm Runner", "Cyan Pulse Finish + 250 XC", 250, unlockedFinishId = "cyan_pulse"),
        RewardTierDefinition(5, "Solara Veteran", "Coral Tropics Skin + 350 XC", 350, unlockedSkinId = "coral_recon"),
        RewardTierDefinition(6, "Apex Commander", "Volcanic Gold Finish + 500 XC", 500, unlockedFinishId = "volcanic_gold"),
        RewardTierDefinition(7, "X FIRE Legend", "Solar Apex Skin + 750 XC", 750, unlockedSkinId = "solar_gold"),
    )

    fun operativeById(id: String): OperativeSpec =
        operatives.firstOrNull { it.id == id } ?: operatives.first()

    fun skinById(id: String): OperativeSkin =
        skins.firstOrNull { it.id == id } ?: skins.first()

    fun weaponFinishById(id: String): WeaponFinish =
        weaponFinishes.firstOrNull { it.id == id } ?: weaponFinishes.first()
}
