package com.xfire.game.simulation

import com.xfire.game.character.CharacterAnimationPose
import com.xfire.game.character.CharacterController
import com.xfire.game.core.Vec3
import com.xfire.game.inventory.ArmorTier
import com.xfire.game.inventory.ConsumableKind
import com.xfire.game.inventory.HelmetTier
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.inventory.WeaponSpec
import com.xfire.game.progression.OperativeSkin
import com.xfire.game.progression.OperativeSpec
import com.xfire.game.progression.WeaponFinish
import com.xfire.game.world.TrainingTargetSpec
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class AiGoal {
    PATROL,
    LOOT,
    FLEE_STORM,
    ENGAGE_ENEMY,
}

data class CombatantEntity(
    val id: String,
    val callsign: String,
    val isPlayer: Boolean,
    val isAiBot: Boolean,
    val teamId: Int,
    val operative: OperativeSpec,
    val skin: OperativeSkin,
    val weaponFinish: WeaponFinish,
    val controller: CharacterController,
    var pose: CharacterAnimationPose = CharacterAnimationPose(),
    var health: Float = 100f,
    val maxHealth: Float = 100f,
    var armor: Float = 0f,
    var maxArmor: Float = 100f,
    var helmetTier: HelmetTier = HelmetTier.NONE,
    var armorTier: ArmorTier = ArmorTier.NONE,
    var activeWeapon: WeaponSpec = WeaponCatalog.PULSE_PISTOL,
    var magAmmo: Int = 15,
    var alive: Boolean = true,
    var kills: Int = 0,
    var damageDealt: Float = 0f,
    var fireCooldownSec: Float = 0f,
    var recoilTimerSec: Float = 0f,
    var hitFlashTimerSec: Float = 0f,
    var aiGoal: AiGoal = AiGoal.PATROL,
    var aiThinkTimerSec: Float = 0f,
    var aiMoveTarget: Vec3 = Vec3.ZERO,
    var aiStrafeDir: Float = 1f,
)

data class TrainingTargetEntity(
    val spec: TrainingTargetSpec,
    var position: Vec3,
    var hp: Float,
    var alive: Boolean = true,
    var respawnTimerSec: Float = 0f,
    var hitFlashTimerSec: Float = 0f,
    var phaseTime: Float = 0f,
)

data class BulletTracerVfx(
    val start: Vec3,
    val end: Vec3,
    val colorHex: Long,
    var remainingLifeSec: Float = 0.085f,
)

data class ImpactSparkVfx(
    val position: Vec3,
    val colorHex: Long,
    var remainingLifeSec: Float = 0.28f,
)

data class KillFeedEntry(
    val killerName: String,
    val victimName: String,
    val weaponName: String,
    val isHeadshot: Boolean,
    val isStorm: Boolean = false,
)

data class RayHitResult(
    val distance: Float,
    val isHeadshot: Boolean,
)

object BallisticsMath {
    fun rayIntersectCapsule(
        origin: Vec3,
        dir: Vec3,
        feetPos: Vec3,
        radius: Float,
        height: Float,
    ): RayHitResult? {
        val center = Vec3(feetPos.x, feetPos.y + height * 0.5f, feetPos.z)
        val halfH = height * 0.5f
        val minY = feetPos.y
        val maxY = feetPos.y + height

        val ox = origin.x - center.x
        val oz = origin.z - center.z
        val a = dir.x * dir.x + dir.z * dir.z
        if (a < 1e-6f) {
            if (ox * ox + oz * oz <= radius * radius && origin.y in minY..maxY) {
                return RayHitResult(0.1f, origin.y >= feetPos.y + height * 0.74f)
            }
            return null
        }
        val b = 2f * (ox * dir.x + oz * dir.z)
        val c = ox * ox + oz * oz - radius * radius
        val disc = b * b - 4f * a * c
        if (disc < 0f) return null
        val t = (-b - sqrt(disc)) / (2f * a)
        if (t < 0.1f) return null
        val hitY = origin.y + dir.y * t
        if (hitY < minY - 0.1f || hitY > maxY + 0.1f) return null
        val isHead = hitY >= feetPos.y + halfH * 1.48f
        return RayHitResult(t, isHead)
    }

    fun computeDamage(
        weapon: WeaponSpec,
        distance: Float,
        isHeadshot: Boolean,
        targetHelmet: HelmetTier,
        targetArmor: Float,
    ): Pair<Float, Float> {
        val rangeRatio = (distance / weapon.effectiveRangeMeters).coerceIn(0f, 1.5f)
        val falloff = if (rangeRatio <= 0.65f) 1.0f else max(0.45f, 1.0f - (rangeRatio - 0.65f) * 0.65f)
        var raw = weapon.damagePerPellet * falloff
        if (isHeadshot) {
            raw *= (1.65f * (1f - targetHelmet.headshotReduction))
        }
        val armorAbsorb = if (targetArmor > 0f) min(targetArmor, raw * 0.48f) else 0f
        val hpDamage = max(1f, raw - armorAbsorb)
        return hpDamage to armorAbsorb
    }
}

data class HealChannelState(
    val kind: ConsumableKind,
    val totalDurationSec: Float,
    val remainingSec: Float,
)
