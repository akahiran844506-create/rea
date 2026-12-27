package com.xfire.game.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import com.xfire.game.MainActivity
import java.util.concurrent.TimeUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w854dp-h480dp-land-xhdpi")
class XFireUiRobolectricTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitForText(text: String, timeoutMs: Long = 6_000L) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) {
                ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
                composeRule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (t: Throwable) {
            val dump = composeRule.onRoot().printToString()
            throw AssertionError("Timed out waiting for '$text'. Semantics:\n$dump", t)
        }
    }

    @Test
    fun mainActivityLaunchesAndNavigatesThroughMenuLobbyAndTrainingHud() {
        waitForText("PLAY NOW")
        composeRule.onNodeWithText("X FIRE").assertIsDisplayed()
        composeRule.onNodeWithText("PLAY NOW").assertIsDisplayed()

        composeRule.onNodeWithText("Missions").performClick()
        waitForText("MISSIONS & SUPPLY PASS")
        composeRule.onNodeWithText("Range Calibration").assertIsDisplayed()
        composeRule.onNodeWithText("BACK").performClick()

        waitForText("PLAY NOW")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("PLAY NOW").performClick()

        waitForText("3D DROP LOBBY")
        composeRule.onAllNodesWithText("Training Mode").onFirst().assertIsDisplayed()
        composeRule.onAllNodesWithText("Offline Practice").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("Survival Mode").assertIsDisplayed()
        composeRule.onNodeWithText("Team 4v4 Clash").assertIsDisplayed()
        composeRule.onNodeWithText("Online Battle Royale").assertIsDisplayed()

        composeRule.onNodeWithText("Training Mode").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ENTER RANGE").performClick()

        waitForText("FIRE")
        composeRule.onNodeWithText("TARGETS").assertIsDisplayed()
        composeRule.onNodeWithText("HEALTH").assertIsDisplayed()
        composeRule.onNodeWithText("JUMP").assertIsDisplayed()
        composeRule.onNodeWithText("RELOAD").assertIsDisplayed()

        composeRule.onNodeWithText("COMPLETE RANGE").performClick()
        waitForText("TRAINING SESSION COMPLETE")
        composeRule.onNodeWithText("Return to Lobby").performClick()
        waitForText("3D DROP LOBBY")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w640dp-h360dp-land-hdpi")
    fun compactPhoneLandscapeScreenRendersArmoryOperativesAndSettings() {
        waitForText("PLAY NOW")
        composeRule.onNodeWithText("Inventory & Armory").performClick()
        waitForText("INVENTORY & ARMORY")
        composeRule.onNodeWithText("VX-7 Carbine (Assault Rifle)").assertIsDisplayed()
        composeRule.onNodeWithText("BACK").performClick()

        waitForText("3D DROP LOBBY")
        composeRule.onNodeWithText("MENU").performClick()
        waitForText("PLAY NOW")
        composeRule.onNodeWithText("Operatives").performClick()
        waitForText("OPERATIVES & TACTICAL SKINS")
        composeRule.onNodeWithText("VEX · Recon Pathfinder").assertIsDisplayed()
        composeRule.onNodeWithText("BACK").performClick()

        waitForText("3D DROP LOBBY")
        composeRule.onNodeWithText("MENU").performClick()
        waitForText("PLAY NOW")
        composeRule.onNodeWithText("Profile & Settings").performClick()
        waitForText("OPERATIVE PROFILE & SETTINGS")
        composeRule.onNodeWithText("GRAPHICS QUALITY PRESET").assertIsDisplayed()
        composeRule.onNodeWithText("BACK").performClick()

        waitForText("PLAY NOW")
        composeRule.onNodeWithText("PLAY NOW").performClick()
        waitForText("3D DROP LOBBY")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun tabletLandscapeLaunchesOfflinePracticePauseAndExitFlow() {
        waitForText("PLAY NOW")
        composeRule.onNodeWithText("PLAY NOW").performClick()
        waitForText("3D DROP LOBBY")
        composeRule.onNodeWithText("DEPLOY").performClick()

        waitForText("DROPPING INTO SOLARA ARCHIPELAGO")
        composeRule.onNodeWithContentDescription("Pause").performClick()
        waitForText("MATCH PAUSED")
        composeRule.onNodeWithText("Exit to Lobby").performClick()
        waitForText("3D DROP LOBBY")
    }
}
