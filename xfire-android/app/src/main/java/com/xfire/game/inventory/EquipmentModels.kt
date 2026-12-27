package com.xfire.game.inventory

import com.xfire.game.core.Vec3

enum class ArmorTier(val level: Int, val label: String, val maxArmor: Float) {
    NONE(0, "No Vest", 0f),
    MK1(1, "Mk1 Tactical Vest", 45f),
    MK2(2, "Mk2 Composite Vest", 75f),
    MK3(3, "Mk3 Titan Rig", 100f),
}

enum class HelmetTier(val level: Int, val label: String, val headshotReduction: Float) {
    NONE(0, "No Helmet", 0f),
    MK1(1, "Mk1 Recon Helm", 0.18f),
    MK2(2, "Mk2 Ballistic Helm", 0.32f),
    MK3(3, "Mk3 Aegis Visor", 0.48f),
}

enum class BackpackTier(val level: Int, val label: String, val capacity: Int) {
    STANDARD(1, "Standard Pack", 8),
    TACTICAL(2, "Tactical Mk2 Pack", 12),
    EXPEDITION(3, "Expedition Mk3 Pack", 16),
}

enum class ConsumableKind(
    val id: String,
    val displayName: String,
    val healHp: Float,
    val restoreArmor: Float,
    val useDurationSec: Float,
) {
    MEDKIT("medkit", "Field Medkit", 60f, 0f, 2.0f),
    BANDAGE("bandage", "Quick Bandage", 25f, 0f, 0.9f),
    SHIELD_CELL("shield_cell", "Armor Cell", 0f, 45f, 1.4f),
}

sealed interface LootPayload {
    val label: String
    val rarityColorHex: Long

    data class WeaponLoot(val spec: WeaponSpec, val loadedAmmo: Int) : LootPayload {
        override val label: String = spec.name
        override val rarityColorHex: Long = spec.accentColorHex
    }

    data class AmmoLoot(val ammoType: AmmoType, val amount: Int) : LootPayload {
        override val label: String = "${ammoType.label} x$amount"
        override val rarityColorHex: Long = ammoType.colorHex
    }

    data class ArmorLoot(val tier: ArmorTier) : LootPayload {
        override val label: String = tier.label
        override val rarityColorHex: Long = 0xFF38BDF8
    }

    data class HelmetLoot(val tier: HelmetTier) : LootPayload {
        override val label: String = tier.label
        override val rarityColorHex: Long = 0xFF818CF8
    }

    data class BackpackLoot(val tier: BackpackTier) : LootPayload {
        override val label: String = tier.label
        override val rarityColorHex: Long = 0xFFA78BFA
    }

    data class ConsumableLoot(val kind: ConsumableKind, val count: Int = 1) : LootPayload {
        override val label: String = "${kind.displayName} x$count"
        override val rarityColorHex: Long = 0xFF34D399
    }
}

data class WorldLootNode(
    val id: String,
    val position: Vec3,
    val payload: LootPayload,
    val isSupplyCrate: Boolean = false,
    var collected: Boolean = false,
)

data class WeaponInstance(
    val spec: WeaponSpec,
    var magAmmo: Int,
)
