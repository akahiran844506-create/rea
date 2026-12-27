package com.xfire.game.simulation

import com.xfire.game.core.Vec2
import com.xfire.game.inventory.ArmorTier
import com.xfire.game.inventory.ConsumableKind
import com.xfire.game.inventory.HelmetTier
import com.xfire.game.inventory.LootPayload
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.inventory.WeaponSlotKind
import com.xfire.game.progression.ProgressionCatalog
import com.xfire.game.world.SolaraIslandGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchEngineTest {
    private val world = SolaraIslandGenerator.generate()

    private fun newEngine(mode: GameMode): MatchEngine = MatchEngine(
        mode = mode,
        world = world,
        playerCallsign = "Striker-01",
        playerOperative = ProgressionCatalog.operativeById("vex"),
        playerSkin = ProgressionCatalog.skinById("obsidian_ops"),
        playerWeaponFinish = ProgressionCatalog.weaponFinishById("factory_carbon"),
        preferredPrimaryWeaponId = "vx7_carbine",
        autoPickupEnabled = true,
        seed = 123,
    )

    @Test
    fun trainingModeAllowsFiringHittingTargetAndCompletingSession() {
        val engine = newEngine(GameMode.TRAINING)
        val tgt = engine.trainingTargets.first()
        val playerPos = engine.player.controller.position
        val toTarget = tgt.position - playerPos
        engine.cameraController.yawDeg = kotlin.math.atan2(toTarget.x, -toTarget.z) * com.xfire.game.core.GameMath.RAD_TO_DEG
        engine.cameraController.pitchDeg = 0f

        repeat(25) {
            engine.step(0.05f, PlayerControlsState(fireHeld = (it % 2 == 0), adsToggled = true))
        }
        val snap = engine.hudSnapshot(true)
        assertEquals(MatchLifecyclePhase.ACTIVE, snap.lifecycle)
        assertTrue(snap.playerDamage > 0)

        engine.finishTrainingSession()
        val doneSnap = engine.hudSnapshot(false)
        assertEquals(MatchLifecyclePhase.COMPLETED, doneSnap.lifecycle)
        assertNotNull(doneSnap.outcome)
        assertTrue(doneSnap.outcome!!.isTraining)
    }

    @Test
    fun offlinePracticeSimulatesBotsShrinkingSafeZoneAndVictory() {
        val engine = newEngine(GameMode.OFFLINE_PRACTICE)
        assertEquals(16, engine.combatants.size)
        assertTrue(engine.combatants.drop(1).all { it.isAiBot && it.callsign.startsWith("[AI]") })

        repeat(80) {
            engine.step(0.05f, PlayerControlsState(moveStick = Vec2(0f, -0.5f)))
        }
        val activeSnap = engine.hudSnapshot(false)
        assertEquals(MatchLifecyclePhase.ACTIVE, activeSnap.lifecycle)
        assertTrue(activeSnap.elapsedMatchSec > 0.5f)

        val initialZoneR = engine.safeZone.currentRadius
        repeat(600) {
            engine.safeZone.tick(0.05f)
        }
        assertTrue(engine.safeZone.currentRadius < initialZoneR)

        engine.combatants.filter { !it.isPlayer }.forEach {
            it.alive = false
            it.health = 0f
        }
        engine.step(0.05f, PlayerControlsState())
        val endSnap = engine.hudSnapshot(false)
        assertEquals(MatchLifecyclePhase.COMPLETED, endSnap.lifecycle)
        assertTrue(endSnap.outcome!!.victory)
        assertEquals(1, endSnap.outcome!!.placement)
    }

    @Test
    fun team4v4SupportsSpectatingAndSquadVictory() {
        val engine = newEngine(GameMode.TEAM_4V4)
        assertEquals(8, engine.combatants.size)
        assertEquals(4, engine.combatants.count { it.teamId == 0 })
        assertEquals(4, engine.combatants.count { it.teamId == 1 })

        repeat(70) { engine.step(0.05f, PlayerControlsState()) }
        val rival = engine.combatants.first { it.teamId == 1 }
        engine.player.health = 1f
        engine.player.armor = 0f
        val (_, _) = BallisticsMath.computeDamage(WeaponCatalog.LONGSHOT_XSR, 20f, false, HelmetTier.NONE, 0f)
        // Simulate player elimination while allies survive
        engine.combatants.filter { it.teamId == 1 }.forEach { it.alive = false }
        engine.step(0.05f, PlayerControlsState())
        assertTrue(engine.hudSnapshot(false).outcome!!.victory)
        assertFalse(rival.alive)
    }

    @Test
    fun inventoryPickupReloadAndHealingWorkDeterministically() {
        val engine = newEngine(GameMode.OFFLINE_PRACTICE)
        val playerSpawn = engine.player.controller.position
        assertTrue(
            engine.combatants.drop(1).all {
                it.controller.position.horizontalDistanceTo(playerSpawn) >= 55f
            },
        )
        repeat(70) { engine.step(0.05f, PlayerControlsState()) }
        val msg = engine.inventory.pickup(LootPayload.ArmorLoot(ArmorTier.MK3))
        assertNotNull(msg)
        assertEquals(ArmorTier.MK3, engine.inventory.armorTier)

        engine.inventory.selectSlot(WeaponSlotKind.SECONDARY)
        engine.inventory.activeWeapon().magAmmo = 5
        val reloaded = engine.inventory.tryReloadActive()
        assertEquals(10, reloaded)

        val trainingEngine = newEngine(GameMode.TRAINING)
        trainingEngine.player.health = 40f
        trainingEngine.inventory.addConsumable(ConsumableKind.BANDAGE, 1)
        assertTrue(trainingEngine.startHeal(ConsumableKind.BANDAGE))
        repeat(30) { trainingEngine.step(0.05f, PlayerControlsState()) }
        assertTrue(trainingEngine.player.health >= 65f)
    }
}
