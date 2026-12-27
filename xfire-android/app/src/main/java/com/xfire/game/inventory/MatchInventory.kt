package com.xfire.game.inventory

import kotlin.math.min

class MatchInventory(
    initialPrimary: WeaponSpec? = null,
    initialSecondary: WeaponSpec = WeaponCatalog.PULSE_PISTOL,
    private val bonusArmorCapacity: Float = 0f,
) {
    var primaryWeapon: WeaponInstance? = initialPrimary?.let { WeaponInstance(it, it.magazineSize) }
    var secondaryWeapon: WeaponInstance? = WeaponInstance(initialSecondary, initialSecondary.magazineSize)
    var meleeWeapon: WeaponInstance = WeaponInstance(WeaponCatalog.CARBON_BLADE, 0)
    var activeSlot: WeaponSlotKind = if (initialPrimary != null) WeaponSlotKind.PRIMARY else WeaponSlotKind.SECONDARY

    var armorTier: ArmorTier = ArmorTier.NONE
    var armorPoints: Float = 0f
    var helmetTier: HelmetTier = HelmetTier.NONE
    var backpackTier: BackpackTier = BackpackTier.STANDARD

    private val reserveAmmo = mutableMapOf<AmmoType, Int>().apply {
        put(AmmoType.AMMO_9MM, 30)
    }

    private val consumables = mutableMapOf<ConsumableKind, Int>().apply {
        put(ConsumableKind.BANDAGE, 1)
    }

    val maxArmorCapacity: Float
        get() = if (armorTier == ArmorTier.NONE) bonusArmorCapacity.coerceAtLeast(0f) else armorTier.maxArmor + bonusArmorCapacity

    fun activeWeapon(): WeaponInstance = when (activeSlot) {
        WeaponSlotKind.PRIMARY -> primaryWeapon ?: secondaryWeapon ?: meleeWeapon
        WeaponSlotKind.SECONDARY -> secondaryWeapon ?: primaryWeapon ?: meleeWeapon
        WeaponSlotKind.MELEE -> meleeWeapon
    }

    fun selectSlot(slot: WeaponSlotKind): Boolean {
        return when (slot) {
            WeaponSlotKind.PRIMARY -> if (primaryWeapon != null) {
                activeSlot = slot
                true
            } else {
                false
            }
            WeaponSlotKind.SECONDARY -> if (secondaryWeapon != null) {
                activeSlot = slot
                true
            } else {
                false
            }
            WeaponSlotKind.MELEE -> {
                activeSlot = slot
                true
            }
        }
    }

    fun ammoInReserve(type: AmmoType): Int = reserveAmmo[type] ?: 0

    fun addAmmo(type: AmmoType, count: Int) {
        if (type == AmmoType.NONE || count <= 0) return
        val maxStack = backpackTier.capacity * 25
        reserveAmmo[type] = min((reserveAmmo[type] ?: 0) + count, maxStack)
    }

    fun consumableCount(kind: ConsumableKind): Int = consumables[kind] ?: 0

    fun totalConsumablesCount(): Int = consumables.values.sum()

    fun addConsumable(kind: ConsumableKind, count: Int = 1): Boolean {
        val current = totalConsumablesCount()
        if (current >= backpackTier.capacity) return false
        val addable = min(count, backpackTier.capacity - current)
        if (addable <= 0) return false
        consumables[kind] = (consumables[kind] ?: 0) + addable
        return true
    }

    fun consumeItem(kind: ConsumableKind): Boolean {
        val current = consumables[kind] ?: 0
        if (current <= 0) return false
        consumables[kind] = current - 1
        return true
    }

    fun tryReloadActive(): Int {
        val weapon = activeWeapon()
        if (weapon.spec.ammoType == AmmoType.NONE || weapon.spec.magazineSize <= 0) return 0
        val needed = weapon.spec.magazineSize - weapon.magAmmo
        if (needed <= 0) return 0
        val available = reserveAmmo[weapon.spec.ammoType] ?: 0
        if (available <= 0) return 0
        val loaded = min(needed, available)
        weapon.magAmmo += loaded
        reserveAmmo[weapon.spec.ammoType] = available - loaded
        return loaded
    }

    fun pickup(payload: LootPayload, isAutoPickup: Boolean = false): String? {
        return when (payload) {
            is LootPayload.WeaponLoot -> {
                when (payload.spec.slotKind) {
                    WeaponSlotKind.PRIMARY -> {
                        if (primaryWeapon == null || !isAutoPickup) {
                            primaryWeapon = WeaponInstance(payload.spec, payload.loadedAmmo)
                            addAmmo(payload.spec.ammoType, payload.spec.magazineSize)
                            activeSlot = WeaponSlotKind.PRIMARY
                            "Equipped ${payload.spec.name}"
                        } else {
                            null
                        }
                    }
                    WeaponSlotKind.SECONDARY -> {
                        if (secondaryWeapon == null || !isAutoPickup) {
                            secondaryWeapon = WeaponInstance(payload.spec, payload.loadedAmmo)
                            addAmmo(payload.spec.ammoType, payload.spec.magazineSize)
                            "Equipped ${payload.spec.name}"
                        } else {
                            null
                        }
                    }
                    WeaponSlotKind.MELEE -> null
                }
            }
            is LootPayload.AmmoLoot -> {
                addAmmo(payload.ammoType, payload.amount)
                "+${payload.amount} ${payload.ammoType.label}"
            }
            is LootPayload.ArmorLoot -> {
                if (payload.tier.level > armorTier.level || armorPoints < payload.tier.maxArmor * 0.7f) {
                    armorTier = payload.tier
                    armorPoints = maxArmorCapacity
                    "Equipped ${payload.tier.label}"
                } else {
                    null
                }
            }
            is LootPayload.HelmetLoot -> {
                if (payload.tier.level > helmetTier.level) {
                    helmetTier = payload.tier
                    "Equipped ${payload.tier.label}"
                } else {
                    null
                }
            }
            is LootPayload.BackpackLoot -> {
                if (payload.tier.level > backpackTier.level) {
                    backpackTier = payload.tier
                    "Equipped ${payload.tier.label}"
                } else {
                    null
                }
            }
            is LootPayload.ConsumableLoot -> {
                if (addConsumable(payload.kind, payload.count)) {
                    "+${payload.count} ${payload.kind.displayName}"
                } else {
                    null
                }
            }
        }
    }

    fun restoreArmor(amount: Float) {
        val cap = maxArmorCapacity.coerceAtLeast(50f)
        armorPoints = (armorPoints + amount).coerceAtMost(cap)
        if (armorTier == ArmorTier.NONE && armorPoints > 0f) {
            armorTier = ArmorTier.MK1
        }
    }
}
