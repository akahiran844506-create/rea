package com.xfire.game.simulation

import com.xfire.game.character.CameraController
import com.xfire.game.character.CameraPose
import com.xfire.game.character.CharacterController
import com.xfire.game.character.LocomotionStance
import com.xfire.game.character.MovementInput
import com.xfire.game.character.ProceduralAnimator
import com.xfire.game.core.GameMath
import com.xfire.game.core.Vec2
import com.xfire.game.core.Vec3
import com.xfire.game.inventory.AmmoType
import com.xfire.game.inventory.ArmorTier
import com.xfire.game.inventory.ConsumableKind
import com.xfire.game.inventory.HelmetTier
import com.xfire.game.inventory.LootPayload
import com.xfire.game.inventory.MatchInventory
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.inventory.WeaponFireMode
import com.xfire.game.inventory.WeaponSlotKind
import com.xfire.game.inventory.WeaponSpec
import com.xfire.game.inventory.WorldLootNode
import com.xfire.game.progression.MatchOutcomeSummary
import com.xfire.game.progression.OperativeSkin
import com.xfire.game.progression.OperativeSpec
import com.xfire.game.progression.ProgressionCatalog
import com.xfire.game.progression.WeaponFinish
import com.xfire.game.world.SolaraIslandWorld
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class MatchLifecyclePhase {
    COUNTDOWN,
    ACTIVE,
    SPECTATING,
    COMPLETED,
}

enum class MatchAudioCue {
    FOOTSTEP,
    JUMP,
    WEAPON_SHOT,
    MELEE_SWING,
    RELOAD,
    HITMARKER,
    ELIMINATION,
    PICKUP,
    HEAL_COMPLETE,
    ZONE_WARNING,
    VICTORY,
    DEFEAT,
}

data class PlayerControlsState(
    val moveStick: Vec2 = Vec2(),
    val sprintPressed: Boolean = false,
    val jumpQueued: Boolean = false,
    val crouchToggled: Boolean = false,
    val fireHeld: Boolean = false,
    val adsToggled: Boolean = false,
    val reloadQueued: Boolean = false,
    val pickupQueued: Boolean = false,
)

data class MatchHudSnapshot(
    val mode: GameMode = GameMode.OFFLINE_PRACTICE,
    val lifecycle: MatchLifecyclePhase = MatchLifecyclePhase.COUNTDOWN,
    val countdownSec: Float = 3f,
    val elapsedMatchSec: Float = 0f,
    val aliveCount: Int = 16,
    val totalContenders: Int = 16,
    val survivalWave: Int = 1,
    val playerHealth: Float = 100f,
    val playerMaxHealth: Float = 100f,
    val playerArmor: Float = 0f,
    val playerMaxArmor: Float = 100f,
    val playerKills: Int = 0,
    val playerDamage: Int = 0,
    val trainingTargetsHit: Int = 0,
    val activeWeapon: WeaponSpec = WeaponCatalog.VX7_CARBINE,
    val activeMagAmmo: Int = 30,
    val activeReserveAmmo: Int = 60,
    val primaryWeaponName: String? = null,
    val secondaryWeaponName: String? = null,
    val activeSlot: WeaponSlotKind = WeaponSlotKind.PRIMARY,
    val medkitCount: Int = 0,
    val bandageCount: Int = 1,
    val shieldCellCount: Int = 0,
    val armorLevel: Int = 0,
    val helmetLevel: Int = 0,
    val backpackLevel: Int = 1,
    val isReloading: Boolean = false,
    val reloadProgress: Float = 0f,
    val healState: HealChannelState? = null,
    val isAds: Boolean = false,
    val isCrouching: Boolean = false,
    val insideSafeZone: Boolean = true,
    val safeZone: SafeZoneSnapshot = SafeZoneController().snapshot(),
    val nearbyLootLabel: String? = null,
    val statusToast: String? = null,
    val hitmarkerTimerSec: Float = 0f,
    val lastDamageIndicatorSec: Float = 0f,
    val killFeed: List<KillFeedEntry> = emptyList(),
    val spectatingCallsign: String? = null,
    val playerPos: Vec3 = Vec3.ZERO,
    val playerYawDeg: Float = 0f,
    val radarDots: List<RadarBlip> = emptyList(),
    val outcome: MatchOutcomeSummary? = null,
)

data class RadarBlip(
    val x: Float,
    val z: Float,
    val isAlly: Boolean,
    val isCrate: Boolean,
)

class MatchEngine(
    val mode: GameMode,
    val world: SolaraIslandWorld,
    val playerCallsign: String,
    val playerOperative: OperativeSpec,
    val playerSkin: OperativeSkin,
    val playerWeaponFinish: WeaponFinish,
    preferredPrimaryWeaponId: String,
    private val autoPickupEnabled: Boolean = true,
    seed: Int = 2026,
) {
    private val rng = Random(seed)
    val cameraController = CameraController()
    val safeZone = SafeZoneController(seed)
    val inventory = MatchInventory(
        initialPrimary = if (mode == GameMode.TRAINING) {
            WeaponCatalog.byId(preferredPrimaryWeaponId)
        } else if (mode == GameMode.TEAM_4V4 || mode == GameMode.SURVIVAL) {
            WeaponCatalog.byId(preferredPrimaryWeaponId)
        } else {
            null
        },
        initialSecondary = WeaponCatalog.PULSE_PISTOL,
        bonusArmorCapacity = playerOperative.bonusArmorCapacity,
    )

    val combatants = mutableListOf<CombatantEntity>()
    val lootNodes = mutableListOf<WorldLootNode>()
    val trainingTargets = mutableListOf<TrainingTargetEntity>()
    val tracers = mutableListOf<BulletTracerVfx>()
    val impactSparks = mutableListOf<ImpactSparkVfx>()
    val killFeed = mutableListOf<KillFeedEntry>()
    val pendingAudioCues = mutableListOf<MatchAudioCue>()

    private var lifecycle = if (mode == GameMode.TRAINING) {
        MatchLifecyclePhase.ACTIVE
    } else {
        MatchLifecyclePhase.COUNTDOWN
    }
    private var countdownSec = if (mode == GameMode.TRAINING) 0f else 3.0f
    private var elapsedMatchSec = 0f
    private var survivalWave = 1
    private var reloadTimerSec = 0f
    private var reloadTotalSec = 0f
    private var healChannel: HealChannelState? = null
    private var hitmarkerTimerSec = 0f
    private var damageFlashTimerSec = 0f
    private var stormTickAccumSec = 0f
    private var statusToast: String? = null
    private var statusToastTimerSec = 0f
    private var trainingTargetsHit = 0
    private var semiFireLatch = false
    private var spectateTargetId: String? = null
    private var outcomeSummary: MatchOutcomeSummary? = null
    private var zoneWarnCooldownSec = 0f

    val player: CombatantEntity
        get() = combatants.first { it.isPlayer }

    init {
        spawnInitialMatchEntities(preferredPrimaryWeaponId)
    }

    private fun spawnInitialMatchEntities(preferredPrimaryWeaponId: String) {
        val playerSpawn = if (mode == GameMode.TRAINING) {
            world.data.trainingPlayerSpawn
        } else {
            world.data.playerDefaultSpawn
        }

        if (mode == GameMode.TRAINING) {
            inventory.addAmmo(AmmoType.AMMO_556, 240)
            inventory.addAmmo(AmmoType.AMMO_9MM, 240)
            inventory.addAmmo(AmmoType.AMMO_12G, 96)
            inventory.addAmmo(AmmoType.AMMO_308, 60)
            inventory.addConsumable(ConsumableKind.MEDKIT, 3)
            inventory.addConsumable(ConsumableKind.SHIELD_CELL, 3)
        } else if (mode == GameMode.TEAM_4V4 || mode == GameMode.SURVIVAL) {
            inventory.addAmmo(WeaponCatalog.byId(preferredPrimaryWeaponId).ammoType, 90)
            inventory.addConsumable(ConsumableKind.MEDKIT, 1)
            inventory.armorTier = ArmorTier.MK1
            inventory.armorPoints = inventory.maxArmorCapacity
        }

        val playerEntity = CombatantEntity(
            id = "player_local",
            callsign = playerCallsign,
            isPlayer = true,
            isAiBot = false,
            teamId = 0,
            operative = playerOperative,
            skin = playerSkin,
            weaponFinish = playerWeaponFinish,
            controller = CharacterController(playerSpawn, playerOperative.sprintSpeedMultiplier),
            armor = inventory.armorPoints,
            maxArmor = inventory.maxArmorCapacity,
            armorTier = inventory.armorTier,
            activeWeapon = inventory.activeWeapon().spec,
            magAmmo = inventory.activeWeapon().magAmmo,
        )
        combatants += playerEntity
        cameraController.yawDeg = if (mode == GameMode.TRAINING) 0f else 35f

        if (mode == GameMode.TRAINING) {
            world.data.trainingTargets.forEach { spec ->
                trainingTargets += TrainingTargetEntity(
                    spec = spec,
                    position = spec.basePosition,
                    hp = spec.maxHp,
                )
            }
            val rackWeapons = listOf(
                WeaponCatalog.VX7_CARBINE,
                WeaponCatalog.KRAIT_SMG,
                WeaponCatalog.APEX12_SHOTGUN,
                WeaponCatalog.LONGSHOT_XSR,
            )
            rackWeapons.forEachIndexed { idx, w ->
                val wx = -94f + idx * 4.0f
                val wz = 84f
                lootNodes += WorldLootNode(
                    id = "rack_${w.id}",
                    position = Vec3(wx, world.surfaceHeightAt(wx, wz, 5f), wz),
                    payload = LootPayload.WeaponLoot(w, w.magazineSize),
                    isSupplyCrate = true,
                )
            }
        } else {
            spawnLootNodesForIsland()
            spawnBotsForMode()
        }
    }

    private fun spawnLootNodesForIsland() {
        val weaponPool = listOf(
            WeaponCatalog.VX7_CARBINE,
            WeaponCatalog.KRAIT_SMG,
            WeaponCatalog.APEX12_SHOTGUN,
            WeaponCatalog.LONGSHOT_XSR,
        )
        world.data.lootSpawnPoints.forEachIndexed { idx, pt ->
            val y = world.surfaceHeightAt(pt.x, pt.z, pt.y + 1f)
            val weapon = weaponPool[idx % weaponPool.size]
            lootNodes += WorldLootNode(
                id = "loot_w_$idx",
                position = Vec3(pt.x, y, pt.z),
                payload = LootPayload.WeaponLoot(weapon, weapon.magazineSize),
                isSupplyCrate = idx % 3 == 0,
            )
            val extraOffset = Vec3(pt.x + 1.8f, world.surfaceHeightAt(pt.x + 1.8f, pt.z, pt.y + 1f), pt.z)
            val extraPayload: LootPayload = when (idx % 5) {
                0 -> LootPayload.ArmorLoot(ArmorTier.MK2)
                1 -> LootPayload.ConsumableLoot(ConsumableKind.MEDKIT, 1)
                2 -> LootPayload.HelmetLoot(HelmetTier.MK2)
                3 -> LootPayload.AmmoLoot(weapon.ammoType, weapon.magazineSize * 2)
                else -> LootPayload.BackpackLoot(com.xfire.game.inventory.BackpackTier.TACTICAL)
            }
            lootNodes += WorldLootNode(
                id = "loot_s_$idx",
                position = extraOffset,
                payload = extraPayload,
                isSupplyCrate = false,
            )
        }
    }

    private fun spawnBotsForMode() {
        val spawns = world.data.botSpawnPoints
        val operatives = ProgressionCatalog.operatives
        val skins = ProgressionCatalog.skins
        val finishes = ProgressionCatalog.weaponFinishes

        when (mode) {
            GameMode.OFFLINE_PRACTICE -> {
                for (i in 0 until mode.botCount.coerceAtMost(spawns.size)) {
                    val op = operatives[i % operatives.size]
                    val startW = if (i % 3 == 0) WeaponCatalog.VX7_CARBINE else WeaponCatalog.PULSE_PISTOL
                    combatants += CombatantEntity(
                        id = "bot_$i",
                        callsign = "[AI] Raider-${i + 1}",
                        isPlayer = false,
                        isAiBot = true,
                        teamId = i + 1,
                        operative = op,
                        skin = skins[(i + 1) % skins.size],
                        weaponFinish = finishes[i % finishes.size],
                        controller = CharacterController(spawns[i], op.sprintSpeedMultiplier),
                        armor = if (i % 2 == 0) 35f else 0f,
                        maxArmor = 75f,
                        armorTier = if (i % 2 == 0) ArmorTier.MK1 else ArmorTier.NONE,
                        activeWeapon = startW,
                        magAmmo = startW.magazineSize,
                    )
                }
            }
            GameMode.TEAM_4V4 -> {
                for (a in 0 until 3) {
                    val op = operatives[(a + 1) % operatives.size]
                    val pos = world.data.playerDefaultSpawn + Vec3((a - 1) * 4.5f, 0f, 3.5f)
                    val gy = world.surfaceHeightAt(pos.x, pos.z, pos.y + 1f)
                    combatants += CombatantEntity(
                        id = "ally_$a",
                        callsign = "[AI] Wingman-${a + 1}",
                        isPlayer = false,
                        isAiBot = true,
                        teamId = 0,
                        operative = op,
                        skin = playerSkin,
                        weaponFinish = playerWeaponFinish,
                        controller = CharacterController(Vec3(pos.x, gy, pos.z), op.sprintSpeedMultiplier),
                        armor = 45f,
                        maxArmor = 75f,
                        armorTier = ArmorTier.MK1,
                        activeWeapon = WeaponCatalog.VX7_CARBINE,
                        magAmmo = WeaponCatalog.VX7_CARBINE.magazineSize,
                    )
                }
                for (e in 0 until 4) {
                    val op = operatives[e % operatives.size]
                    val sp = spawns[e % spawns.size]
                    combatants += CombatantEntity(
                        id = "rival_$e",
                        callsign = "[AI] Crimson-${e + 1}",
                        isPlayer = false,
                        isAiBot = true,
                        teamId = 1,
                        operative = op,
                        skin = ProgressionCatalog.skinById("ember_vanguard"),
                        weaponFinish = finishes[1],
                        controller = CharacterController(sp, op.sprintSpeedMultiplier),
                        armor = 45f,
                        maxArmor = 75f,
                        armorTier = ArmorTier.MK1,
                        activeWeapon = if (e % 2 == 0) WeaponCatalog.KRAIT_SMG else WeaponCatalog.VX7_CARBINE,
                        magAmmo = 30,
                    )
                }
            }
            GameMode.SURVIVAL -> {
                spawnSurvivalWaveBots(count = 6)
            }
            else -> Unit
        }
    }

    private fun spawnSurvivalWaveBots(count: Int) {
        val operatives = ProgressionCatalog.operatives
        val spawns = world.data.botSpawnPoints
        for (i in 0 until count) {
            val sp = spawns[(i + survivalWave * 3) % spawns.size]
            val op = operatives[i % operatives.size]
            val hpScale = 85f + survivalWave * 12f
            combatants += CombatantEntity(
                id = "wave_${survivalWave}_$i",
                callsign = "[AI] Hunter-W$survivalWave.${i + 1}",
                isPlayer = false,
                isAiBot = true,
                teamId = 99,
                operative = op,
                skin = ProgressionCatalog.skinById("ember_vanguard"),
                weaponFinish = ProgressionCatalog.weaponFinishById("solar_flare"),
                controller = CharacterController(sp, 1.0f + survivalWave * 0.04f),
                health = hpScale,
                maxHealth = hpScale,
                armor = (survivalWave - 1) * 15f,
                maxArmor = 80f,
                activeWeapon = if (survivalWave >= 2) WeaponCatalog.VX7_CARBINE else WeaponCatalog.KRAIT_SMG,
                magAmmo = 30,
            )
        }
    }

    fun applyLookDelta(deltaX: Float, deltaY: Float, sensitivity: Float, invertY: Boolean, isAds: Boolean) {
        cameraController.applyLookDelta(deltaX, deltaY, sensitivity, invertY, isAds)
    }

    fun selectWeaponSlot(slot: WeaponSlotKind) {
        if (!player.alive) return
        if (inventory.selectSlot(slot)) {
            reloadTimerSec = 0f
            healChannel = null
            syncPlayerEquipmentState()
        }
    }

    fun startHeal(kind: ConsumableKind): Boolean {
        if (!player.alive || lifecycle != MatchLifecyclePhase.ACTIVE) return false
        if (inventory.consumableCount(kind) <= 0) return false
        val needHp = kind.healHp > 0f && player.health < player.maxHealth
        val needArmor = kind.restoreArmor > 0f && player.armor < inventory.maxArmorCapacity.coerceAtLeast(50f)
        if (!needHp && !needArmor) {
            showToast("Health and armor already full")
            return false
        }
        val dur = kind.useDurationSec / player.operative.medkitSpeedMultiplier
        healChannel = HealChannelState(kind, dur, dur)
        reloadTimerSec = 0f
        return true
    }

    fun finishTrainingSession() {
        if (mode != GameMode.TRAINING || outcomeSummary != null) return
        lifecycle = MatchLifecyclePhase.COMPLETED
        outcomeSummary = MatchOutcomeSummary(
            isTraining = true,
            victory = true,
            placement = 1,
            totalContenders = 1,
            eliminations = 0,
            damageDealt = player.damageDealt.toInt(),
            survivalSeconds = elapsedMatchSec.toInt(),
            trainingTargetsDestroyed = trainingTargetsHit,
        )
    }

    fun step(dtRaw: Float, controls: PlayerControlsState) {
        val dt = dtRaw.coerceIn(0.001f, 0.05f)
        updateVfxTimers(dt)

        if (lifecycle == MatchLifecyclePhase.COUNTDOWN) {
            countdownSec -= dt
            updateAllAnimationsOnly(dt)
            if (countdownSec <= 0f) {
                countdownSec = 0f
                lifecycle = MatchLifecyclePhase.ACTIVE
                showToast(
                    when (mode) {
                        GameMode.TEAM_4V4 -> "SQUAD DROP LIVE — Eliminate rival team!"
                        GameMode.SURVIVAL -> "SURVIVAL WAVE 1 — Hold the Safe Zone!"
                        else -> "MATCH LIVE — Loot & survive Solara Island!"
                    },
                )
            }
            return
        }

        if (lifecycle == MatchLifecyclePhase.COMPLETED) {
            updateAllAnimationsOnly(dt)
            return
        }

        elapsedMatchSec += dt

        if (mode.hasSafeZone) {
            safeZone.tick(dt)
        }

        if (player.alive) {
            stepPlayer(dt, controls)
        } else if (lifecycle == MatchLifecyclePhase.SPECTATING) {
            stepSpectatorTarget()
        }

        if (mode == GameMode.TRAINING) {
            stepTrainingTargets(dt)
        } else {
            stepAiCombatants(dt)
            stepStormDamage(dt)
            evaluateMatchEndConditions()
        }
    }

    private fun stepPlayer(dt: Float, controls: PlayerControlsState) {
        val p = player
        val activeWeaponInst = inventory.activeWeapon()
        p.activeWeapon = activeWeaponInst.spec
        p.magAmmo = activeWeaponInst.magAmmo
        p.fireCooldownSec = (p.fireCooldownSec - dt).coerceAtLeast(0f)
        p.recoilTimerSec = (p.recoilTimerSec - dt).coerceAtLeast(0f)
        p.hitFlashTimerSec = (p.hitFlashTimerSec - dt).coerceAtLeast(0f)

        val isMoving = controls.moveStick.length() > 0.2f
        if (healChannel != null) {
            if (controls.fireHeld || controls.jumpQueued || (isMoving && controls.sprintPressed)) {
                healChannel = null
                showToast("Healing interrupted")
            } else {
                val cur = healChannel!!
                val nextRem = cur.remainingSec - dt
                if (nextRem <= 0f) {
                    if (inventory.consumeItem(cur.kind)) {
                        if (cur.kind.healHp > 0f) {
                            p.health = (p.health + cur.kind.healHp).coerceAtMost(p.maxHealth)
                        }
                        if (cur.kind.restoreArmor > 0f) {
                            inventory.restoreArmor(cur.kind.restoreArmor)
                            p.armor = inventory.armorPoints
                            p.armorTier = inventory.armorTier
                            p.maxArmor = inventory.maxArmorCapacity.coerceAtLeast(50f)
                        }
                        pendingAudioCues += MatchAudioCue.HEAL_COMPLETE
                        showToast("Used ${cur.kind.displayName}")
                    }
                    healChannel = null
                } else {
                    healChannel = cur.copy(remainingSec = nextRem)
                }
            }
        }

        if (reloadTimerSec > 0f) {
            reloadTimerSec -= dt
            if (reloadTimerSec <= 0f) {
                reloadTimerSec = 0f
                val loaded = inventory.tryReloadActive()
                if (loaded > 0) {
                    showToast("Reloaded +$loaded")
                }
                syncPlayerEquipmentState()
            }
        } else if (controls.reloadQueued) {
            beginReload()
        }

        val triggeredStep = p.controller.step(
            dt = dt,
            input = MovementInput(
                moveStick = controls.moveStick,
                sprintPressed = controls.sprintPressed,
                jumpPressed = controls.jumpQueued,
                crouchToggled = controls.crouchToggled,
                isAiming = controls.adsToggled,
            ),
            cameraYawDeg = cameraController.yawDeg,
            weaponMoveMultiplier = activeWeaponInst.spec.movementSpeedMultiplier,
            world = world,
        )
        if (controls.jumpQueued && !p.controller.isGrounded) {
            pendingAudioCues += MatchAudioCue.JUMP
        }
        if (triggeredStep) {
            pendingAudioCues += MatchAudioCue.FOOTSTEP
        }

        p.pose = ProceduralAnimator.evaluate(
            stance = p.controller.stance,
            animPhase = p.controller.animPhase,
            recoilTimer = p.recoilTimerSec,
            isAiming = controls.adsToggled || controls.fireHeld,
        )

        handleLootInteraction(controls.pickupQueued)

        if (controls.fireHeld) {
            val allowFire = when (activeWeaponInst.spec.fireMode) {
                WeaponFireMode.AUTO -> true
                WeaponFireMode.SEMI, WeaponFireMode.MELEE -> !semiFireLatch
            }
            semiFireLatch = true
            if (allowFire && p.fireCooldownSec <= 0f && reloadTimerSec <= 0f) {
                firePlayerWeapon(controls.adsToggled)
            }
        } else {
            semiFireLatch = false
        }
    }

    private fun beginReload() {
        val weapon = inventory.activeWeapon()
        if (weapon.spec.ammoType == AmmoType.NONE || weapon.magAmmo >= weapon.spec.magazineSize) return
        if (inventory.ammoInReserve(weapon.spec.ammoType) <= 0) {
            showToast("No ${weapon.spec.ammoType.label} reserve ammo")
            return
        }
        reloadTotalSec = weapon.spec.reloadDurationSec
        reloadTimerSec = weapon.spec.reloadDurationSec
        healChannel = null
        pendingAudioCues += MatchAudioCue.RELOAD
    }

    private fun firePlayerWeapon(isAds: Boolean) {
        val p = player
        val inst = inventory.activeWeapon()
        val spec = inst.spec
        if (spec.fireMode != WeaponFireMode.MELEE) {
            if (inst.magAmmo <= 0) {
                beginReload()
                return
            }
            inst.magAmmo -= 1
            p.magAmmo = inst.magAmmo
            pendingAudioCues += MatchAudioCue.WEAPON_SHOT
        } else {
            pendingAudioCues += MatchAudioCue.MELEE_SWING
        }

        p.fireCooldownSec = spec.fireIntervalSec
        p.recoilTimerSec = 0.18f
        p.controller.facingYawDeg = cameraController.yawDeg
        cameraController.applyRecoil(spec.recoilKickPitch)

        val camPose = currentCameraPose(0.016f, isAds)
        val aimDir = (camPose.lookTarget - camPose.eye).normalized()
        val muzzlePos = p.controller.position + Vec3(0f, if (p.controller.isCrouching) 1.0f else 1.38f, 0f)
        val spreadDeg = spec.spreadDegrees * (if (isAds) spec.adsSpreadMultiplier else 1f)

        var anyHit = false
        for (pellet in 0 until spec.pelletsPerShot) {
            val spreadDir = applyAngularSpread(aimDir, spreadDeg)
            val worldDist = world.raycastFirstHit(camPose.eye, spreadDir, spec.effectiveRangeMeters)
            var bestEnemyDist = worldDist
            var hitEnemy: CombatantEntity? = null
            var hitHead = false
            var hitTarget: TrainingTargetEntity? = null

            for (other in combatants) {
                if (!other.alive || other.teamId == p.teamId) continue
                val height = if (other.controller.isCrouching) 1.25f else 1.78f
                val hit = BallisticsMath.rayIntersectCapsule(
                    origin = camPose.eye,
                    dir = spreadDir,
                    feetPos = other.controller.position,
                    radius = 0.56f,
                    height = height,
                )
                if (hit != null && hit.distance < bestEnemyDist) {
                    bestEnemyDist = hit.distance
                    hitEnemy = other
                    hitHead = hit.isHeadshot
                    hitTarget = null
                }
            }

            if (mode == GameMode.TRAINING) {
                for (tgt in trainingTargets) {
                    if (!tgt.alive) continue
                    val hit = BallisticsMath.rayIntersectCapsule(
                        origin = camPose.eye,
                        dir = spreadDir,
                        feetPos = tgt.position,
                        radius = 0.65f,
                        height = 1.85f,
                    )
                    if (hit != null && hit.distance < bestEnemyDist) {
                        bestEnemyDist = hit.distance
                        hitTarget = tgt
                        hitHead = hit.isHeadshot
                        hitEnemy = null
                    }
                }
            }

            val endPos = camPose.eye + spreadDir * bestEnemyDist
            if (spec.fireMode != WeaponFireMode.MELEE) {
                tracers += BulletTracerVfx(muzzlePos, endPos, spec.accentColorHex)
            }

            if (hitEnemy != null) {
                anyHit = true
                applyDamageToCombatant(
                    attacker = p,
                    victim = hitEnemy,
                    weapon = spec,
                    distance = bestEnemyDist,
                    isHeadshot = hitHead,
                )
                impactSparks += ImpactSparkVfx(endPos, 0xFFFF5A1F)
            } else if (hitTarget != null) {
                anyHit = true
                val (dmg, _) = BallisticsMath.computeDamage(
                    weapon = spec,
                    distance = bestEnemyDist,
                    isHeadshot = hitHead,
                    targetHelmet = if (hitTarget.spec.armored) HelmetTier.MK1 else HelmetTier.NONE,
                    targetArmor = if (hitTarget.spec.armored) 30f else 0f,
                )
                p.damageDealt += dmg
                hitTarget.hp -= dmg
                hitTarget.hitFlashTimerSec = 0.16f
                impactSparks += ImpactSparkVfx(endPos, 0xFF00E5FF)
                if (hitTarget.hp <= 0f) {
                    hitTarget.alive = false
                    hitTarget.respawnTimerSec = 2.4f
                    trainingTargetsHit += 1
                    pendingAudioCues += MatchAudioCue.ELIMINATION
                    showToast("Target neutralized (${hitTarget.spec.distanceLabel})")
                }
            } else if (bestEnemyDist < spec.effectiveRangeMeters) {
                impactSparks += ImpactSparkVfx(endPos, 0xFFFACC15)
            }
        }

        if (anyHit) {
            hitmarkerTimerSec = 0.18f
            pendingAudioCues += MatchAudioCue.HITMARKER
        }
        if (inst.magAmmo == 0 && spec.fireMode != WeaponFireMode.MELEE && inventory.ammoInReserve(spec.ammoType) > 0) {
            beginReload()
        }
    }

    private fun applyDamageToCombatant(
        attacker: CombatantEntity?,
        victim: CombatantEntity,
        weapon: WeaponSpec,
        distance: Float,
        isHeadshot: Boolean,
    ) {
        val (hpDmg, armorDmg) = BallisticsMath.computeDamage(
            weapon = weapon,
            distance = distance,
            isHeadshot = isHeadshot,
            targetHelmet = victim.helmetTier,
            targetArmor = victim.armor,
        )
        victim.armor = (victim.armor - armorDmg).coerceAtLeast(0f)
        victim.health = (victim.health - hpDmg).coerceAtLeast(0f)
        victim.hitFlashTimerSec = 0.18f
        if (victim.isPlayer) {
            inventory.armorPoints = victim.armor
            damageFlashTimerSec = 0.25f
        }
        if (attacker != null) {
            attacker.damageDealt += hpDmg + armorDmg
        }
        if (victim.health <= 0f && victim.alive) {
            victim.alive = false
            victim.pose = ProceduralAnimator.evaluate(LocomotionStance.KNOCKED, 0f, 0f, false)
            if (attacker != null) {
                attacker.kills += 1
                if (attacker.isPlayer) {
                    pendingAudioCues += MatchAudioCue.ELIMINATION
                    showToast("Eliminated ${victim.callsign}!")
                }
                addKillFeed(
                    KillFeedEntry(
                        killerName = attacker.callsign,
                        victimName = victim.callsign,
                        weaponName = weapon.name,
                        isHeadshot = isHeadshot,
                    ),
                )
            }
            if (victim.isPlayer && mode != GameMode.TRAINING) {
                val allyAlive = combatants.firstOrNull { it.alive && it.teamId == victim.teamId && !it.isPlayer }
                if (allyAlive != null) {
                    lifecycle = MatchLifecyclePhase.SPECTATING
                    spectateTargetId = allyAlive.id
                    showToast("Eliminated — Spectating ${allyAlive.callsign}")
                } else {
                    concludeMatch(victory = false)
                }
            }
        }
    }

    private fun handleLootInteraction(manualPickup: Boolean) {
        val pPos = player.controller.position
        val nearby = findNearestLoot(pPos, maxDist = 2.6f) ?: return
        val shouldPickup = manualPickup || (autoPickupEnabled && (
            nearby.payload !is LootPayload.WeaponLoot || inventory.primaryWeapon == null
            ))
        if (!shouldPickup) return
        if (mode == GameMode.TRAINING && nearby.payload is LootPayload.WeaponLoot) {
            inventory.pickup(nearby.payload, isAutoPickup = false)?.let { msg ->
                showToast(msg)
                pendingAudioCues += MatchAudioCue.PICKUP
                syncPlayerEquipmentState()
            }
            return
        }
        val msg = inventory.pickup(nearby.payload, isAutoPickup = !manualPickup)
        if (msg != null) {
            nearby.collected = true
            pendingAudioCues += MatchAudioCue.PICKUP
            showToast(msg)
            syncPlayerEquipmentState()
        }
    }

    private fun findNearestLoot(pos: Vec3, maxDist: Float): WorldLootNode? {
        var best: WorldLootNode? = null
        var bestDist = maxDist
        for (node in lootNodes) {
            if (node.collected) continue
            val d = pos.horizontalDistanceTo(node.position)
            if (d < bestDist) {
                bestDist = d
                best = node
            }
        }
        return best
    }

    private fun stepTrainingTargets(dt: Float) {
        for (tgt in trainingTargets) {
            tgt.hitFlashTimerSec = (tgt.hitFlashTimerSec - dt).coerceAtLeast(0f)
            if (!tgt.alive) {
                tgt.respawnTimerSec -= dt
                if (tgt.respawnTimerSec <= 0f) {
                    tgt.alive = true
                    tgt.hp = tgt.spec.maxHp
                }
                continue
            }
            if (tgt.spec.patrolAmplitudeX > 0f) {
                tgt.phaseTime += dt * tgt.spec.patrolSpeed
                val x = tgt.spec.basePosition.x + sin(tgt.phaseTime) * tgt.spec.patrolAmplitudeX
                val z = tgt.spec.basePosition.z
                tgt.position = Vec3(x, world.surfaceHeightAt(x, z, tgt.position.y + 1f), z)
            }
        }
    }

    private fun stepAiCombatants(dt: Float) {
        for (bot in combatants) {
            if (!bot.isAiBot || !bot.alive) continue
            bot.fireCooldownSec = (bot.fireCooldownSec - dt).coerceAtLeast(0f)
            bot.recoilTimerSec = (bot.recoilTimerSec - dt).coerceAtLeast(0f)
            bot.hitFlashTimerSec = (bot.hitFlashTimerSec - dt).coerceAtLeast(0f)
            bot.aiThinkTimerSec -= dt

            val pos = bot.controller.position
            val nearestEnemy = findVisibleOrClosestEnemy(bot)
            val outsideZone = mode.hasSafeZone && !safeZone.isInsideSafeZone(pos)

            if (bot.aiThinkTimerSec <= 0f) {
                bot.aiThinkTimerSec = 0.45f + rng.nextFloat() * 0.35f
                if (rng.nextFloat() < 0.35f) bot.aiStrafeDir = -bot.aiStrafeDir
                bot.aiGoal = when {
                    outsideZone -> AiGoal.FLEE_STORM
                    nearestEnemy != null && pos.distanceTo(nearestEnemy.controller.position) < 62f -> AiGoal.ENGAGE_ENEMY
                    else -> AiGoal.PATROL
                }
                if (bot.aiGoal == AiGoal.PATROL && pos.horizontalDistanceTo(bot.aiMoveTarget) < 6f) {
                    val zoneCenter = safeZone.currentCenter
                    val ang = rng.nextFloat() * 6.283f
                    val rad = rng.nextFloat() * (safeZone.currentRadius * 0.65f)
                    val tx = zoneCenter.x + cos(ang) * rad
                    val tz = zoneCenter.z + sin(ang) * rad
                    bot.aiMoveTarget = Vec3(tx, world.surfaceHeightAt(tx, tz, 15f), tz)
                }
            }

            var targetYaw = bot.controller.facingYawDeg
            var moveStick = Vec2()
            var sprint = false
            var aiming = false

            when (bot.aiGoal) {
                AiGoal.FLEE_STORM -> {
                    val toSafe = (safeZone.currentCenter - pos)
                    targetYaw = atan2(toSafe.x, -toSafe.z) * GameMath.RAD_TO_DEG
                    moveStick = Vec2(0f, -1f)
                    sprint = true
                }
                AiGoal.ENGAGE_ENEMY -> {
                    val enemy = nearestEnemy
                    if (enemy != null) {
                        val toEnemy = enemy.controller.position - pos
                        val dist = toEnemy.length()
                        targetYaw = atan2(toEnemy.x, -toEnemy.z) * GameMath.RAD_TO_DEG
                        aiming = true
                        moveStick = when {
                            dist > 28f -> Vec2(bot.aiStrafeDir * 0.45f, -0.8f)
                            dist < 11f -> Vec2(bot.aiStrafeDir * 0.7f, 0.5f)
                            else -> Vec2(bot.aiStrafeDir * 0.85f, 0f)
                        }
                        tryAiFire(bot, enemy, dist)
                    }
                }
                AiGoal.PATROL, AiGoal.LOOT -> {
                    val toPatrol = bot.aiMoveTarget - pos
                    if (toPatrol.length() > 3f) {
                        targetYaw = atan2(toPatrol.x, -toPatrol.z) * GameMath.RAD_TO_DEG
                        moveStick = Vec2(0f, -0.75f)
                    }
                }
            }

            bot.controller.facingYawDeg = GameMath.lerpAngleDeg(bot.controller.facingYawDeg, targetYaw, dt * 8f)
            bot.controller.step(
                dt = dt,
                input = MovementInput(moveStick = moveStick, sprintPressed = sprint, isAiming = aiming),
                cameraYawDeg = targetYaw,
                weaponMoveMultiplier = bot.activeWeapon.movementSpeedMultiplier,
                world = world,
            )
            bot.pose = ProceduralAnimator.evaluate(
                stance = bot.controller.stance,
                animPhase = bot.controller.animPhase,
                recoilTimer = bot.recoilTimerSec,
                isAiming = aiming,
            )

            // Bots can scavenge uncollected loot crates
            val crate = findNearestLoot(bot.controller.position, maxDist = 2.4f)
            if (crate != null && crate.payload is LootPayload.WeaponLoot) {
                if (crate.payload.spec.damagePerPellet > bot.activeWeapon.damagePerPellet) {
                    bot.activeWeapon = crate.payload.spec
                    bot.magAmmo = crate.payload.spec.magazineSize
                    crate.collected = true
                }
            }
        }
    }

    private fun findVisibleOrClosestEnemy(bot: CombatantEntity): CombatantEntity? {
        var best: CombatantEntity? = null
        var bestScore = Float.MAX_VALUE
        for (other in combatants) {
            if (!other.alive || other.teamId == bot.teamId) continue
            val d = bot.controller.position.distanceTo(other.controller.position)
            if (d < bestScore && d < 82f) {
                bestScore = d
                best = other
            }
        }
        return best
    }

    private fun tryAiFire(bot: CombatantEntity, enemy: CombatantEntity, distance: Float) {
        if (bot.fireCooldownSec > 0f) return
        val eye = bot.controller.position + Vec3(0f, 1.45f, 0f)
        val enemyCenter = enemy.controller.position + Vec3(0f, 1.15f, 0f)
        val toTarget = (enemyCenter - eye).normalized()
        val obstacleDist = world.raycastFirstHit(eye, toTarget, distance)
        if (obstacleDist < distance - 0.9f) return

        bot.fireCooldownSec = (bot.activeWeapon.fireIntervalSec * 2.2f).coerceAtLeast(0.28f)
        bot.recoilTimerSec = 0.16f
        val shotDir = applyAngularSpread(toTarget, bot.activeWeapon.spreadDegrees * 2.1f)
        val endPt = eye + shotDir * distance
        tracers += BulletTracerVfx(eye, endPt, bot.activeWeapon.accentColorHex)

        val hit = BallisticsMath.rayIntersectCapsule(
            origin = eye,
            dir = shotDir,
            feetPos = enemy.controller.position,
            radius = 0.56f,
            height = 1.75f,
        )
        if (hit != null && hit.distance <= distance + 2f) {
            applyDamageToCombatant(
                attacker = bot,
                victim = enemy,
                weapon = bot.activeWeapon,
                distance = hit.distance,
                isHeadshot = hit.isHeadshot && rng.nextFloat() < 0.25f,
            )
        }
    }

    private fun stepStormDamage(dt: Float) {
        if (!mode.hasSafeZone) return
        zoneWarnCooldownSec = (zoneWarnCooldownSec - dt).coerceAtLeast(0f)
        stormTickAccumSec += dt
        if (stormTickAccumSec < 1.0f) return
        stormTickAccumSec -= 1.0f

        val dps = safeZone.currentDamagePerSec()
        for (c in combatants) {
            if (!c.alive) continue
            if (!safeZone.isInsideSafeZone(c.controller.position)) {
                if (c.isPlayer && zoneWarnCooldownSec <= 0f) {
                    pendingAudioCues += MatchAudioCue.ZONE_WARNING
                    zoneWarnCooldownSec = 4.0f
                }
                c.health = (c.health - dps).coerceAtLeast(0f)
                if (c.isPlayer) damageFlashTimerSec = 0.22f
                if (c.health <= 0f) {
                    c.alive = false
                    c.pose = ProceduralAnimator.evaluate(LocomotionStance.KNOCKED, 0f, 0f, false)
                    addKillFeed(KillFeedEntry("Safe Zone", c.callsign, "Storm", isHeadshot = false, isStorm = true))
                    if (c.isPlayer) {
                        val allyAlive = combatants.firstOrNull { it.alive && it.teamId == c.teamId && !it.isPlayer }
                        if (allyAlive != null) {
                            lifecycle = MatchLifecyclePhase.SPECTATING
                            spectateTargetId = allyAlive.id
                        } else {
                            concludeMatch(victory = false)
                        }
                    }
                }
            }
        }
    }

    private fun evaluateMatchEndConditions() {
        if (lifecycle == MatchLifecyclePhase.COMPLETED) return
        when (mode) {
            GameMode.OFFLINE_PRACTICE -> {
                val aliveAll = combatants.filter { it.alive }
                if (player.alive && aliveAll.size <= 1) {
                    concludeMatch(victory = true)
                }
            }
            GameMode.TEAM_4V4 -> {
                val friendlyAlive = combatants.any { it.alive && it.teamId == 0 }
                val enemyAlive = combatants.any { it.alive && it.teamId != 0 }
                if (!enemyAlive && friendlyAlive) {
                    concludeMatch(victory = true)
                } else if (!friendlyAlive) {
                    concludeMatch(victory = false)
                }
            }
            GameMode.SURVIVAL -> {
                val enemyAlive = combatants.any { it.alive && it.teamId != 0 }
                if (player.alive && !enemyAlive) {
                    if (survivalWave >= 3) {
                        concludeMatch(victory = true)
                    } else {
                        survivalWave += 1
                        spawnSurvivalWaveBots(count = 5 + survivalWave)
                        showToast("WAVE $survivalWave INCOMING!")
                    }
                }
            }
            else -> Unit
        }
    }

    private fun concludeMatch(victory: Boolean) {
        if (lifecycle == MatchLifecyclePhase.COMPLETED) return
        lifecycle = MatchLifecyclePhase.COMPLETED
        val total = combatants.size
        val aliveOthers = combatants.count { it.alive && !it.isPlayer }
        val placement = if (victory) 1 else (aliveOthers + 1).coerceIn(2, total)
        pendingAudioCues += if (victory) MatchAudioCue.VICTORY else MatchAudioCue.DEFEAT
        outcomeSummary = MatchOutcomeSummary(
            isTraining = false,
            victory = victory,
            placement = placement,
            totalContenders = total,
            eliminations = player.kills,
            damageDealt = player.damageDealt.toInt(),
            survivalSeconds = elapsedMatchSec.toInt(),
            trainingTargetsDestroyed = 0,
        )
    }

    private fun stepSpectatorTarget() {
        val current = combatants.firstOrNull { it.id == spectateTargetId && it.alive }
        if (current == null) {
            val nextAlive = combatants.firstOrNull { it.alive }
            if (nextAlive != null) {
                spectateTargetId = nextAlive.id
            } else {
                concludeMatch(victory = false)
            }
        }
    }

    fun currentCameraPose(dt: Float, isAds: Boolean): CameraPose {
        val focus = if (lifecycle == MatchLifecyclePhase.SPECTATING) {
            combatants.firstOrNull { it.id == spectateTargetId && it.alive } ?: player
        } else {
            player
        }
        return cameraController.computeGameplayCamera(
            dt = dt,
            playerPos = focus.controller.position,
            isCrouching = focus.controller.isCrouching,
            isAiming = isAds && focus.isPlayer,
            adsFovDeg = focus.activeWeapon.adsFovDegrees,
            world = world,
        )
    }

    fun hudSnapshot(isAds: Boolean): MatchHudSnapshot {
        val p = player
        val inst = inventory.activeWeapon()
        val nearby = if (p.alive) findNearestLoot(p.controller.position, maxDist = 2.6f) else null
        val spectating = if (lifecycle == MatchLifecyclePhase.SPECTATING) {
            combatants.firstOrNull { it.id == spectateTargetId }?.callsign
        } else {
            null
        }
        val aliveCount = combatants.count { it.alive }
        val blips = buildList {
            for (c in combatants) {
                if (!c.alive || c.isPlayer) continue
                if (c.teamId == p.teamId || mode == GameMode.TRAINING) {
                    add(RadarBlip(c.controller.position.x, c.controller.position.z, isAlly = true, isCrate = false))
                } else if (c.controller.position.horizontalDistanceTo(p.controller.position) < 95f) {
                    add(RadarBlip(c.controller.position.x, c.controller.position.z, isAlly = false, isCrate = false))
                }
            }
            for (l in lootNodes) {
                if (!l.collected && l.isSupplyCrate) {
                    add(RadarBlip(l.position.x, l.position.z, isAlly = false, isCrate = true))
                }
            }
        }

        return MatchHudSnapshot(
            mode = mode,
            lifecycle = lifecycle,
            countdownSec = countdownSec,
            elapsedMatchSec = elapsedMatchSec,
            aliveCount = aliveCount,
            totalContenders = combatants.size,
            survivalWave = survivalWave,
            playerHealth = p.health,
            playerMaxHealth = p.maxHealth,
            playerArmor = p.armor,
            playerMaxArmor = inventory.maxArmorCapacity.coerceAtLeast(50f),
            playerKills = p.kills,
            playerDamage = p.damageDealt.toInt(),
            trainingTargetsHit = trainingTargetsHit,
            activeWeapon = inst.spec,
            activeMagAmmo = inst.magAmmo,
            activeReserveAmmo = inventory.ammoInReserve(inst.spec.ammoType),
            primaryWeaponName = inventory.primaryWeapon?.spec?.name,
            secondaryWeaponName = inventory.secondaryWeapon?.spec?.name,
            activeSlot = inventory.activeSlot,
            medkitCount = inventory.consumableCount(ConsumableKind.MEDKIT),
            bandageCount = inventory.consumableCount(ConsumableKind.BANDAGE),
            shieldCellCount = inventory.consumableCount(ConsumableKind.SHIELD_CELL),
            armorLevel = inventory.armorTier.level,
            helmetLevel = inventory.helmetTier.level,
            backpackLevel = inventory.backpackTier.level,
            isReloading = reloadTimerSec > 0f,
            reloadProgress = if (reloadTotalSec > 0f && reloadTimerSec > 0f) 1f - (reloadTimerSec / reloadTotalSec) else 0f,
            healState = healChannel,
            isAds = isAds,
            isCrouching = p.controller.isCrouching,
            insideSafeZone = !mode.hasSafeZone || safeZone.isInsideSafeZone(p.controller.position),
            safeZone = safeZone.snapshot(),
            nearbyLootLabel = nearby?.payload?.label,
            statusToast = statusToast,
            hitmarkerTimerSec = hitmarkerTimerSec,
            lastDamageIndicatorSec = damageFlashTimerSec,
            killFeed = killFeed.toList(),
            spectatingCallsign = spectating,
            playerPos = p.controller.position,
            playerYawDeg = cameraController.yawDeg,
            radarDots = blips,
            outcome = outcomeSummary,
        )
    }

    private fun syncPlayerEquipmentState() {
        val p = player
        val inst = inventory.activeWeapon()
        p.activeWeapon = inst.spec
        p.magAmmo = inst.magAmmo
        p.armorTier = inventory.armorTier
        p.helmetTier = inventory.helmetTier
        p.armor = inventory.armorPoints
        p.maxArmor = inventory.maxArmorCapacity.coerceAtLeast(50f)
    }

    private fun showToast(text: String) {
        statusToast = text
        statusToastTimerSec = 2.6f
    }

    private fun addKillFeed(entry: KillFeedEntry) {
        killFeed.add(0, entry)
        while (killFeed.size > 4) killFeed.removeAt(killFeed.lastIndex)
    }

    private fun updateVfxTimers(dt: Float) {
        hitmarkerTimerSec = (hitmarkerTimerSec - dt).coerceAtLeast(0f)
        damageFlashTimerSec = (damageFlashTimerSec - dt).coerceAtLeast(0f)
        if (statusToastTimerSec > 0f) {
            statusToastTimerSec -= dt
            if (statusToastTimerSec <= 0f) statusToast = null
        }
        val tIt = tracers.iterator()
        while (tIt.hasNext()) {
            val t = tIt.next()
            t.remainingLifeSec -= dt
            if (t.remainingLifeSec <= 0f) tIt.remove()
        }
        val sIt = impactSparks.iterator()
        while (sIt.hasNext()) {
            val s = sIt.next()
            s.remainingLifeSec -= dt
            if (s.remainingLifeSec <= 0f) sIt.remove()
        }
    }

    private fun updateAllAnimationsOnly(dt: Float) {
        for (c in combatants) {
            if (!c.alive) continue
            c.controller.animPhase += dt
            c.pose = ProceduralAnimator.evaluate(LocomotionStance.IDLE, c.controller.animPhase, 0f, false)
        }
    }

    private fun applyAngularSpread(dir: Vec3, spreadDeg: Float): Vec3 {
        if (spreadDeg <= 0.01f) return dir
        val rad = spreadDeg * GameMath.DEG_TO_RAD
        val yawOffset = (rng.nextFloat() * 2f - 1f) * rad
        val pitchOffset = (rng.nextFloat() * 2f - 1f) * rad
        val right = dir.cross(Vec3.UP).normalized()
        val up = right.cross(dir).normalized()
        return (dir + right * yawOffset + up * pitchOffset).normalized()
    }
}
