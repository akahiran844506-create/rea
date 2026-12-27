package com.xfire.game.inventory

enum class WeaponSlotKind {
    PRIMARY,
    SECONDARY,
    MELEE,
}

enum class AmmoType(val label: String, val colorHex: Long) {
    AMMO_556("5.56mm", 0xFF4ADE80),
    AMMO_9MM("9mm", 0xFFFBBF24),
    AMMO_12G("12 Gauge", 0xFFF87171),
    AMMO_308(".308 Mag", 0xFF60A5FA),
    NONE("No Ammo", 0xFF94A3B8),
}

enum class WeaponFireMode {
    AUTO,
    SEMI,
    MELEE,
}

data class WeaponSpec(
    val id: String,
    val name: String,
    val categoryLabel: String,
    val slotKind: WeaponSlotKind,
    val ammoType: AmmoType,
    val fireMode: WeaponFireMode,
    val damagePerPellet: Float,
    val pelletsPerShot: Int,
    val fireIntervalSec: Float,
    val magazineSize: Int,
    val reloadDurationSec: Float,
    val effectiveRangeMeters: Float,
    val spreadDegrees: Float,
    val adsSpreadMultiplier: Float,
    val adsFovDegrees: Float,
    val recoilKickPitch: Float,
    val movementSpeedMultiplier: Float,
    val accentColorHex: Long,
    val description: String,
)

object WeaponCatalog {
    val VX7_CARBINE = WeaponSpec(
        id = "vx7_carbine",
        name = "VX-7 Carbine",
        categoryLabel = "Assault Rifle",
        slotKind = WeaponSlotKind.PRIMARY,
        ammoType = AmmoType.AMMO_556,
        fireMode = WeaponFireMode.AUTO,
        damagePerPellet = 23f,
        pelletsPerShot = 1,
        fireIntervalSec = 0.105f,
        magazineSize = 30,
        reloadDurationSec = 1.65f,
        effectiveRangeMeters = 135f,
        spreadDegrees = 2.0f,
        adsSpreadMultiplier = 0.32f,
        adsFovDegrees = 46f,
        recoilKickPitch = 1.0f,
        movementSpeedMultiplier = 0.95f,
        accentColorHex = 0xFFFF6B2B,
        description = "Modular 5.56mm island carbine tuned for mid-range precision.",
    )

    val KRAIT_SMG = WeaponSpec(
        id = "krait_smg",
        name = "Krait-9 SMG",
        categoryLabel = "Submachine Gun",
        slotKind = WeaponSlotKind.PRIMARY,
        ammoType = AmmoType.AMMO_9MM,
        fireMode = WeaponFireMode.AUTO,
        damagePerPellet = 17f,
        pelletsPerShot = 1,
        fireIntervalSec = 0.075f,
        magazineSize = 36,
        reloadDurationSec = 1.35f,
        effectiveRangeMeters = 75f,
        spreadDegrees = 3.1f,
        adsSpreadMultiplier = 0.45f,
        adsFovDegrees = 52f,
        recoilKickPitch = 0.72f,
        movementSpeedMultiplier = 1.02f,
        accentColorHex = 0xFF00E5FF,
        description = "High-cadence 9mm close-quarters submachine gun with fast strafing.",
    )

    val APEX12_SHOTGUN = WeaponSpec(
        id = "apex12_shotgun",
        name = "Apex-12 Tactical",
        categoryLabel = "Shotgun",
        slotKind = WeaponSlotKind.PRIMARY,
        ammoType = AmmoType.AMMO_12G,
        fireMode = WeaponFireMode.SEMI,
        damagePerPellet = 14f,
        pelletsPerShot = 6,
        fireIntervalSec = 0.62f,
        magazineSize = 8,
        reloadDurationSec = 1.95f,
        effectiveRangeMeters = 36f,
        spreadDegrees = 6.5f,
        adsSpreadMultiplier = 0.65f,
        adsFovDegrees = 56f,
        recoilKickPitch = 2.8f,
        movementSpeedMultiplier = 0.97f,
        accentColorHex = 0xFFEF4444,
        description = "Heavy 12-gauge scattergun built for village and depot rooms.",
    )

    val LONGSHOT_XSR = WeaponSpec(
        id = "longshot_xsr",
        name = "Longshot-XSR",
        categoryLabel = "Marksman Sniper",
        slotKind = WeaponSlotKind.PRIMARY,
        ammoType = AmmoType.AMMO_308,
        fireMode = WeaponFireMode.SEMI,
        damagePerPellet = 72f,
        pelletsPerShot = 1,
        fireIntervalSec = 0.95f,
        magazineSize = 5,
        reloadDurationSec = 2.2f,
        effectiveRangeMeters = 240f,
        spreadDegrees = 2.6f,
        adsSpreadMultiplier = 0.08f,
        adsFovDegrees = 28f,
        recoilKickPitch = 3.2f,
        movementSpeedMultiplier = 0.90f,
        accentColorHex = 0xFF60A5FA,
        description = "Long-range .308 bolt-action rifle with 2.4x optical magnification.",
    )

    val PULSE_PISTOL = WeaponSpec(
        id = "pulse_pistol",
        name = "Pulse-P4",
        categoryLabel = "Sidearm",
        slotKind = WeaponSlotKind.SECONDARY,
        ammoType = AmmoType.AMMO_9MM,
        fireMode = WeaponFireMode.SEMI,
        damagePerPellet = 20f,
        pelletsPerShot = 1,
        fireIntervalSec = 0.24f,
        magazineSize = 15,
        reloadDurationSec = 1.15f,
        effectiveRangeMeters = 65f,
        spreadDegrees = 2.2f,
        adsSpreadMultiplier = 0.4f,
        adsFovDegrees = 54f,
        recoilKickPitch = 1.0f,
        movementSpeedMultiplier = 1.05f,
        accentColorHex = 0xFFFACC15,
        description = "Crisp tactical sidearm issued to all X FIRE drop operatives.",
    )

    val CARBON_BLADE = WeaponSpec(
        id = "carbon_blade",
        name = "Carbon-Edge",
        categoryLabel = "Melee",
        slotKind = WeaponSlotKind.MELEE,
        ammoType = AmmoType.NONE,
        fireMode = WeaponFireMode.MELEE,
        damagePerPellet = 48f,
        pelletsPerShot = 1,
        fireIntervalSec = 0.45f,
        magazineSize = 0,
        reloadDurationSec = 0f,
        effectiveRangeMeters = 3.2f,
        spreadDegrees = 0f,
        adsSpreadMultiplier = 1f,
        adsFovDegrees = 65f,
        recoilKickPitch = 0f,
        movementSpeedMultiplier = 1.08f,
        accentColorHex = 0xFF94A3B8,
        description = "Ultralight carbon blade offering maximum sprint agility.",
    )

    val allWeapons: List<WeaponSpec> = listOf(
        VX7_CARBINE,
        KRAIT_SMG,
        APEX12_SHOTGUN,
        LONGSHOT_XSR,
        PULSE_PISTOL,
        CARBON_BLADE,
    )

    fun byId(id: String): WeaponSpec =
        allWeapons.firstOrNull { it.id == id } ?: VX7_CARBINE
}
