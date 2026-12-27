package com.xfire.game.engine.gles

import android.content.Context
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.xfire.game.character.CameraController
import com.xfire.game.character.LocomotionStance
import com.xfire.game.character.ProceduralAnimator
import com.xfire.game.core.GameMath
import com.xfire.game.core.Vec3
import com.xfire.game.inventory.WeaponCatalog
import com.xfire.game.inventory.WeaponSpec
import com.xfire.game.performance.PerformanceMonitor
import com.xfire.game.performance.PerformanceSnapshot
import com.xfire.game.progression.OperativeSkin
import com.xfire.game.progression.OperativeSpec
import com.xfire.game.progression.WeaponFinish
import com.xfire.game.settings.GameSettings
import com.xfire.game.settings.TimeOfDay
import com.xfire.game.settings.WeatherCondition
import com.xfire.game.simulation.CombatantEntity
import com.xfire.game.simulation.MatchAudioCue
import com.xfire.game.simulation.MatchEngine
import com.xfire.game.simulation.MatchHudSnapshot
import com.xfire.game.simulation.PlayerControlsState
import com.xfire.game.world.SolaraIslandWorld
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

enum class SceneRenderMode {
    MENU_BACKGROUND,
    LOBBY,
    MATCH,
}

data class LobbyPreviewConfig(
    val operative: OperativeSpec,
    val skin: OperativeSkin,
    val weaponFinish: WeaponFinish,
    val primaryWeapon: WeaponSpec,
)

class XFireRenderer(
    private val world: SolaraIslandWorld,
    private val performanceMonitor: PerformanceMonitor,
    private val onHudUpdated: (MatchHudSnapshot) -> Unit,
    private val onAudioCues: (List<MatchAudioCue>) -> Unit,
    private val onPerfUpdated: (PerformanceSnapshot) -> Unit,
    private val onRendererError: (String) -> Unit,
) : GLSurfaceView.Renderer {

    private val sceneModeRef = AtomicReference(SceneRenderMode.MENU_BACKGROUND)
    private val settingsRef = AtomicReference(GameSettings())
    private val lobbyConfigRef = AtomicReference<LobbyPreviewConfig?>(null)
    private val activeMatchRef = AtomicReference<MatchEngine?>(null)
    private val controlsRef = AtomicReference(PlayerControlsState())

    private val pendingLookLock = Any()
    private var pendingLookDx = 0f
    private var pendingLookDy = 0f
    private var pendingLobbyDx = 0f
    private var pendingJumpQueued = false
    private var pendingReloadQueued = false
    private var pendingPickupQueued = false

    private val lobbyCamera = CameraController()
    private var viewportW = 1280
    private var viewportH = 720

    private var litShader: ShaderProgram? = null
    private var shadowShader: ShaderProgram? = null
    private var waterShader: ShaderProgram? = null
    private var zoneShader: ShaderProgram? = null
    private var unlitShader: ShaderProgram? = null

    private var terrainChunks: List<TerrainChunkMesh> = emptyList()
    private var unitBoxMesh: GpuMesh? = null
    private var unitCylinderMesh: GpuMesh? = null
    private var unitConeMesh: GpuMesh? = null
    private var waterMesh: GpuMesh? = null
    private var zoneWallMesh: GpuMesh? = null
    private var skyDomeMesh: GpuMesh? = null

    private var shadowFbo = 0
    private var shadowDepthTex = 0
    private var allocatedShadowSize = 0

    private var elapsedClockSec = 0f
    private var lastFrameNs = System.nanoTime()
    private var hudPushAccumSec = 0f

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val lightViewMatrix = FloatArray(16)
    private val lightProjMatrix = FloatArray(16)
    private val lightVpMatrix = FloatArray(16)
    private val lightMvpMatrix = FloatArray(16)

    private var frameDrawCalls = 0
    private var frameTriangles = 0

    fun setSceneMode(mode: SceneRenderMode) {
        sceneModeRef.set(mode)
    }

    fun updateSettings(settings: GameSettings) {
        settingsRef.set(settings)
    }

    fun updateLobbyPreview(config: LobbyPreviewConfig) {
        lobbyConfigRef.set(config)
    }

    fun attachMatchEngine(engine: MatchEngine?) {
        activeMatchRef.set(engine)
        if (engine != null) {
            sceneModeRef.set(SceneRenderMode.MATCH)
        }
    }

    fun updateControls(controls: PlayerControlsState) {
        controlsRef.set(controls)
    }

    fun queueLookDelta(dx: Float, dy: Float) {
        synchronized(pendingLookLock) {
            pendingLookDx += dx
            pendingLookDy += dy
        }
    }

    fun queueLobbyDrag(dx: Float) {
        synchronized(pendingLookLock) {
            pendingLobbyDx += dx
        }
    }

    fun queueJump() {
        synchronized(pendingLookLock) { pendingJumpQueued = true }
    }

    fun queueReload() {
        synchronized(pendingLookLock) { pendingReloadQueued = true }
    }

    fun queuePickup() {
        synchronized(pendingLookLock) { pendingPickupQueued = true }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
            GLES30.glCullFace(GLES30.GL_BACK)

            litShader = ShaderProgram(ShaderLibrary.LIT_WORLD_VERTEX_SHADER, ShaderLibrary.LIT_WORLD_FRAGMENT_SHADER)
            shadowShader = ShaderProgram(ShaderLibrary.SHADOW_VERTEX_SHADER, ShaderLibrary.SHADOW_FRAGMENT_SHADER)
            waterShader = ShaderProgram(ShaderLibrary.WATER_VERTEX_SHADER, ShaderLibrary.WATER_FRAGMENT_SHADER)
            zoneShader = ShaderProgram(ShaderLibrary.ZONE_WALL_VERTEX_SHADER, ShaderLibrary.ZONE_WALL_FRAGMENT_SHADER)
            unlitShader = ShaderProgram(ShaderLibrary.UNLIT_COLOR_VERTEX_SHADER, ShaderLibrary.UNLIT_COLOR_FRAGMENT_SHADER)

            terrainChunks = MeshBuilder.buildTerrainChunks(world, chunksPerAxis = 4)
            unitBoxMesh = MeshBuilder.buildUnitBox(0xFFFFFF)
            unitCylinderMesh = MeshBuilder.buildCylinder(10, 0xFFFFFF)
            unitConeMesh = MeshBuilder.buildConeCanopy(8, 0xFFFFFF)
            waterMesh = MeshBuilder.buildWaterPlane(360f, 32)
            zoneWallMesh = MeshBuilder.buildOpenCylinderWall(48)
            skyDomeMesh = MeshBuilder.buildSkyDome(520f)
            allocatedShadowSize = 0
            lastFrameNs = System.nanoTime()
        } catch (t: Throwable) {
            onRendererError("OpenGL ES 3.0 init error: ${t.message}")
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        val rawDt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        val settings = settingsRef.get()
        val mode = sceneModeRef.get()

        val targetFps = if (mode == SceneRenderMode.MATCH) settings.fpsTarget.fps else settings.effectiveMenuFpsCap
        val targetFrameMs = (1000.0 / targetFps).toLong()
        val elapsedMs = (nowNs - lastFrameNs) / 1_000_000L
        if (elapsedMs < targetFrameMs - 1L) {
            try {
                Thread.sleep((targetFrameMs - elapsedMs - 1L).coerceIn(1L, 30L))
            } catch (_: InterruptedException) {
            }
        }
        val frameStartNs = System.nanoTime()
        val dt = ((frameStartNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNs = frameStartNs
        elapsedClockSec += dt

        frameDrawCalls = 0
        frameTriangles = 0

        var lookDx = 0f
        var lookDy = 0f
        var lobbyDx = 0f
        var jump = false
        var reload = false
        var pickup = false
        synchronized(pendingLookLock) {
            lookDx = pendingLookDx; pendingLookDx = 0f
            lookDy = pendingLookDy; pendingLookDy = 0f
            lobbyDx = pendingLobbyDx; pendingLobbyDx = 0f
            jump = pendingJumpQueued; pendingJumpQueued = false
            reload = pendingReloadQueued; pendingReloadQueued = false
            pickup = pendingPickupQueued; pendingPickupQueued = false
        }

        val engine = activeMatchRef.get()
        var currentControls = controlsRef.get()
        if (mode == SceneRenderMode.MATCH && engine != null) {
            engine.applyLookDelta(
                deltaX = lookDx,
                deltaY = lookDy,
                sensitivity = settings.lookSensitivity,
                invertY = settings.invertLookY,
                isAds = currentControls.adsToggled,
            )
            currentControls = currentControls.copy(
                jumpQueued = jump,
                reloadQueued = reload,
                pickupQueued = pickup,
            )
            engine.step(dt, currentControls)
            if (engine.pendingAudioCues.isNotEmpty()) {
                val cues = engine.pendingAudioCues.toList()
                engine.pendingAudioCues.clear()
                onAudioCues(cues)
            }
            hudPushAccumSec += dt
            if (hudPushAccumSec >= 0.045f) {
                hudPushAccumSec = 0f
                onHudUpdated(engine.hudSnapshot(currentControls.adsToggled))
            }
        } else {
            lobbyCamera.rotateLobby(lobbyDx)
        }

        val lighting = resolveAtmosphere(settings.timeOfDay, settings.weatherCondition)
        val camPose = when {
            mode == SceneRenderMode.MATCH && engine != null ->
                engine.currentCameraPose(dt, currentControls.adsToggled)
            mode == SceneRenderMode.LOBBY ->
                lobbyCamera.computeLobbyCamera(world.data.lobbyStageCenter)
            else -> {
                val angle = elapsedClockSec * 0.14f
                val cx = -58f + cos(angle) * 44f
                val cz = 68f + sin(angle) * 40f
                val cy = world.terrainHeightAt(cx, cz) + 18f
                com.xfire.game.character.CameraPose(
                    eye = Vec3(cx, cy, cz),
                    lookTarget = Vec3(0f, 5f, 0f),
                    fovDeg = 58f,
                )
            }
        }

        val aspect = viewportW.toFloat() / viewportH.toFloat()
        Matrix.perspectiveM(projMatrix, 0, camPose.fovDeg, aspect, 0.25f, 650f)
        Matrix.setLookAtM(
            viewMatrix, 0,
            camPose.eye.x, camPose.eye.y, camPose.eye.z,
            camPose.lookTarget.x, camPose.lookTarget.y, camPose.lookTarget.z,
            0f, 1f, 0f,
        )
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val desiredShadowSize = if (mode == SceneRenderMode.MENU_BACKGROUND) 0 else settings.graphicsPreset.shadowMapSize
        ensureShadowTarget(desiredShadowSize)

        val shadowCenter = if (mode == SceneRenderMode.LOBBY) world.data.lobbyStageCenter else camPose.lookTarget
        val shadowsReady = desiredShadowSize > 0 && shadowFbo != 0
        if (shadowsReady) {
            renderShadowPass(desiredShadowSize, lighting.sunDir, shadowCenter, mode, engine)
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, viewportW, viewportH)
        GLES30.glClearColor(lighting.fogR, lighting.fogG, lighting.fogB, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        renderSkyDome(camPose.eye, lighting)
        renderWorldPass(settings, lighting, camPose.eye, shadowsReady, desiredShadowSize, mode, engine)
        renderWaterPass(lighting, camPose.eye)
        if (mode == SceneRenderMode.MATCH && engine != null && engine.mode.hasSafeZone) {
            renderSafeZoneWall(engine)
        }
        renderVfxAndWeather(settings, camPose.eye, mode, engine)

        performanceMonitor.recordFrame(
            deltaSec = rawDt,
            drawCalls = frameDrawCalls,
            triangles = frameTriangles,
            renderWidthPx = viewportW,
            renderHeightPx = viewportH,
        )
        if (hudPushAccumSec == 0f || mode != SceneRenderMode.MATCH) {
            onPerfUpdated(performanceMonitor.latest)
        }
    }

    private fun ensureShadowTarget(size: Int) {
        if (size == allocatedShadowSize) return
        if (shadowFbo != 0) {
            GLES30.glDeleteFramebuffers(1, intArrayOf(shadowFbo), 0)
            shadowFbo = 0
        }
        if (shadowDepthTex != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(shadowDepthTex), 0)
            shadowDepthTex = 0
        }
        allocatedShadowSize = size
        if (size <= 0) return

        val texIds = IntArray(1)
        val fboIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIds[0])
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D,
            0,
            GLES30.GL_DEPTH_COMPONENT24,
            size,
            size,
            0,
            GLES30.GL_DEPTH_COMPONENT,
            GLES30.GL_UNSIGNED_INT,
            null,
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        GLES30.glGenFramebuffers(1, fboIds, 0)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboIds[0])
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER,
            GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_2D,
            texIds[0],
            0,
        )
        GLES30.glDrawBuffers(0, intArrayOf(), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) {
            shadowDepthTex = texIds[0]
            shadowFbo = fboIds[0]
        } else {
            GLES30.glDeleteTextures(1, texIds, 0)
            GLES30.glDeleteFramebuffers(1, fboIds, 0)
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    private fun renderShadowPass(
        size: Int,
        sunDir: Vec3,
        focus: Vec3,
        mode: SceneRenderMode,
        engine: MatchEngine?,
    ) {
        val shader = shadowShader ?: return
        val span = if (mode == SceneRenderMode.LOBBY) 16f else 62f
        val lightEye = focus + sunDir * 85f
        Matrix.setLookAtM(lightViewMatrix, 0, lightEye.x, lightEye.y, lightEye.z, focus.x, focus.y, focus.z, 0f, 1f, 0f)
        Matrix.orthoM(lightProjMatrix, 0, -span, span, -span, span, 8f, 195f)
        Matrix.multiplyMM(lightVpMatrix, 0, lightProjMatrix, 0, lightViewMatrix, 0)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(0, 0, size, size)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glCullFace(GLES30.GL_FRONT)
        shader.use()
        val uLightMvp = shader.uniform("uLightMvp")

        for (box in world.data.boxes) {
            if (box.centerX - focus.x > span + 15f || focus.x - box.centerX > span + 15f) continue
            if (box.centerZ - focus.z > span + 15f || focus.z - box.centerZ > span + 15f) continue
            setBoxModel(box.centerX, (box.baseY + box.topY) * 0.5f, box.centerZ, box.sizeX, box.sizeY, box.sizeZ)
            Matrix.multiplyMM(lightMvpMatrix, 0, lightVpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(uLightMvp, 1, false, lightMvpMatrix, 0)
            unitBoxMesh?.draw()
        }

        if (mode == SceneRenderMode.MATCH && engine != null) {
            for (c in engine.combatants) {
                if (!c.alive) continue
                setScaledModel(c.controller.position.x, c.controller.position.y + 0.9f, c.controller.position.z, 0.7f, 1.8f, 0.7f, c.controller.facingYawDeg)
                Matrix.multiplyMM(lightMvpMatrix, 0, lightVpMatrix, 0, modelMatrix, 0)
                GLES30.glUniformMatrix4fv(uLightMvp, 1, false, lightMvpMatrix, 0)
                unitBoxMesh?.draw()
            }
        } else if (mode == SceneRenderMode.LOBBY) {
            val st = world.data.lobbyStageCenter
            setScaledModel(st.x, st.y + 0.9f, st.z, 0.7f, 1.8f, 0.7f, 0f)
            Matrix.multiplyMM(lightMvpMatrix, 0, lightVpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(uLightMvp, 1, false, lightMvpMatrix, 0)
            unitBoxMesh?.draw()
        }
        GLES30.glCullFace(GLES30.GL_BACK)
    }

    private fun renderSkyDome(cameraEye: Vec3, lighting: AtmospherePalette) {
        val shader = unlitShader ?: return
        val dome = skyDomeMesh ?: return
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        shader.use()
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, cameraEye.x, -15f, cameraEye.z)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(shader.uniform("uMvp"), 1, false, mvpMatrix, 0)
        GLES30.glUniform1f(shader.uniform("uAlpha"), 1.0f)
        dome.draw()
        frameDrawCalls++
        frameTriangles += dome.triangleCount
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
    }

    private fun renderWorldPass(
        settings: GameSettings,
        lighting: AtmospherePalette,
        cameraEye: Vec3,
        shadowsReady: Boolean,
        shadowSize: Int,
        mode: SceneRenderMode,
        engine: MatchEngine?,
    ) {
        val shader = litShader ?: return
        shader.use()
        val uMvp = shader.uniform("uMvp")
        val uModel = shader.uniform("uModel")
        val uLightMvp = shader.uniform("uLightMvp")
        val uColorTint = shader.uniform("uColorTint")

        GLES30.glUniform3f(shader.uniform("uSunDir"), lighting.sunDir.x, lighting.sunDir.y, lighting.sunDir.z)
        GLES30.glUniform3f(shader.uniform("uSunColor"), lighting.sunR, lighting.sunG, lighting.sunB)
        GLES30.glUniform3f(shader.uniform("uSkyAmbient"), lighting.skyAmbR, lighting.skyAmbG, lighting.skyAmbB)
        GLES30.glUniform3f(shader.uniform("uGroundAmbient"), lighting.gndAmbR, lighting.gndAmbG, lighting.gndAmbB)
        GLES30.glUniform3f(shader.uniform("uFogColor"), lighting.fogR, lighting.fogG, lighting.fogB)
        GLES30.glUniform3f(shader.uniform("uCameraPos"), cameraEye.x, cameraEye.y, cameraEye.z)
        GLES30.glUniform1f(shader.uniform("uFogStart"), lighting.fogStart)
        GLES30.glUniform1f(shader.uniform("uFogEnd"), settings.graphicsPreset.drawDistanceMeters)
        GLES30.glUniform1f(shader.uniform("uShadowsEnabled"), if (shadowsReady) 1.0f else 0.0f)
        if (shadowsReady) {
            GLES30.glUniform1f(shader.uniform("uShadowTexelSize"), 1.0f / shadowSize.toFloat())
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowDepthTex)
            GLES30.glUniform1i(shader.uniform("uShadowMap"), 0)
        }

        // Draw distance-culled terrain chunks
        val maxTerrainDist = settings.graphicsPreset.drawDistanceMeters + 95f
        for (chunk in terrainChunks) {
            if (chunk.center.horizontalDistanceTo(cameraEye) - chunk.radius > maxTerrainDist) continue
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
            Matrix.multiplyMM(lightMvpMatrix, 0, lightVpMatrix, 0, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
            GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
            GLES30.glUniformMatrix4fv(uLightMvp, 1, false, lightMvpMatrix, 0)
            GLES30.glUniform3f(uColorTint, 1f, 1f, 1f)
            chunk.mesh.draw()
            frameDrawCalls++
            frameTriangles += chunk.mesh.triangleCount
        }

        val drawDist = settings.graphicsPreset.drawDistanceMeters

        // Buildings, bridges, containers & props
        for (box in world.data.boxes) {
            val distSq = (box.centerX - cameraEye.x) * (box.centerX - cameraEye.x) +
                (box.centerZ - cameraEye.z) * (box.centerZ - cameraEye.z)
            if (distSq > drawDist * drawDist) continue

            drawLitBox(
                uMvp, uModel, uLightMvp, uColorTint,
                cx = box.centerX,
                cy = (box.baseY + box.topY) * 0.5f,
                cz = box.centerZ,
                sx = box.sizeX,
                sy = box.sizeY,
                sz = box.sizeZ,
                rgbHex = box.colorRgb,
            )
            if (box.isRoofedBuilding) {
                drawLitBox(
                    uMvp, uModel, uLightMvp, uColorTint,
                    cx = box.centerX,
                    cy = box.topY + 0.25f,
                    cz = box.centerZ,
                    sx = box.sizeX + 0.5f,
                    sy = 0.5f,
                    sz = box.sizeZ + 0.5f,
                    rgbHex = box.accentRgb,
                )
            }
        }

        // Palm trees, jungle foliage, rocks & industrial silos
        for (cyl in world.data.cylinders) {
            val dx = cyl.x - cameraEye.x
            val dz = cyl.z - cameraEye.z
            if (dx * dx + dz * dz > drawDist * drawDist) continue
            drawLitCylinder(
                uMvp, uModel, uLightMvp, uColorTint,
                x = cyl.x,
                baseY = cyl.baseY,
                z = cyl.z,
                diam = cyl.radius * 2f,
                height = cyl.height,
                rgbHex = cyl.trunkColorRgb,
            )
            if (cyl.isPalmTree) {
                drawLitCanopy(
                    uMvp, uModel, uLightMvp, uColorTint,
                    x = cyl.x,
                    baseY = cyl.baseY + cyl.height - 0.6f,
                    z = cyl.z,
                    diam = 5.4f,
                    height = 2.6f,
                    rgbHex = cyl.canopyColorRgb,
                )
                drawLitCanopy(
                    uMvp, uModel, uLightMvp, uColorTint,
                    x = cyl.x,
                    baseY = cyl.baseY + cyl.height + 0.6f,
                    z = cyl.z,
                    diam = 3.8f,
                    height = 2.1f,
                    rgbHex = cyl.canopyColorRgb,
                )
            }
        }

        // Render Scene Characters & Loot
        if (mode == SceneRenderMode.MATCH && engine != null) {
            for (loot in engine.lootNodes) {
                if (loot.collected) continue
                val d = loot.position.horizontalDistanceTo(cameraEye)
                if (d > drawDist) continue
                val bob = sin(elapsedClockSec * 3.1f + loot.position.x) * 0.14f
                val size = if (loot.isSupplyCrate) 0.95f else 0.55f
                drawLitBoxRotated(
                    uMvp, uModel, uLightMvp, uColorTint,
                    cx = loot.position.x,
                    cy = loot.position.y + 0.45f + bob,
                    cz = loot.position.z,
                    sx = size,
                    sy = size * 0.72f,
                    sz = size,
                    yawDeg = elapsedClockSec * 55f,
                    pitchDeg = 0f,
                    rgbHex = loot.payload.rarityColorHex.toInt(),
                )
            }

            for (tgt in engine.trainingTargets) {
                if (!tgt.alive) continue
                val tintHex = if (tgt.hitFlashTimerSec > 0f) 0xFFFFFF else if (tgt.spec.armored) 0x00E5FF else 0xFF5A1F
                drawLitBox(uMvp, uModel, uLightMvp, uColorTint, tgt.position.x, tgt.position.y + 0.55f, tgt.position.z, 0.2f, 1.1f, 0.2f, 0x334155)
                drawLitBox(uMvp, uModel, uLightMvp, uColorTint, tgt.position.x, tgt.position.y + 1.25f, tgt.position.z, 0.85f, 1.05f, 0.22f, tintHex)
                drawLitBox(uMvp, uModel, uLightMvp, uColorTint, tgt.position.x, tgt.position.y + 1.88f, tgt.position.z, 0.36f, 0.36f, 0.24f, 0xFACC15)
            }

            for (c in engine.combatants) {
                if (!c.alive && c.hitFlashTimerSec <= 0f) continue
                if (c.controller.position.horizontalDistanceTo(cameraEye) > drawDist) continue
                renderOperativeRig(uMvp, uModel, uLightMvp, uColorTint, c)
            }
        } else {
            val lobbyCfg = lobbyConfigRef.get()
            if (lobbyCfg != null) {
                val st = world.data.lobbyStageCenter
                val idlePose = ProceduralAnimator.evaluate(LocomotionStance.IDLE, elapsedClockSec, 0f, false)
                renderOperativeMeshParts(
                    uMvp, uModel, uLightMvp, uColorTint,
                    pos = st,
                    yawDeg = 180f,
                    pose = idlePose,
                    armorRgb = lobbyCfg.skin.armorColorHex.toInt(),
                    trimRgb = lobbyCfg.skin.trimColorHex.toInt(),
                    visorRgb = lobbyCfg.skin.visorColorHex.toInt(),
                    weaponRgb = lobbyCfg.weaponFinish.bodyColorHex.toInt(),
                    weaponAccentRgb = lobbyCfg.weaponFinish.accentColorHex.toInt(),
                    weaponSpec = lobbyCfg.primaryWeapon,
                    hitFlash = false,
                )
            }
        }
    }

    private fun renderOperativeRig(
        uMvp: Int,
        uModel: Int,
        uLightMvp: Int,
        uColorTint: Int,
        c: CombatantEntity,
    ) {
        val armorRgb = if (c.hitFlashTimerSec > 0f) 0xFFFFFF else c.skin.armorColorHex.toInt()
        val trimRgb = if (c.teamId == 0) c.skin.trimColorHex.toInt() else 0xFF4433
        renderOperativeMeshParts(
            uMvp, uModel, uLightMvp, uColorTint,
            pos = c.controller.position,
            yawDeg = c.controller.facingYawDeg,
            pose = c.pose,
            armorRgb = armorRgb,
            trimRgb = trimRgb,
            visorRgb = c.skin.visorColorHex.toInt(),
            weaponRgb = c.weaponFinish.bodyColorHex.toInt(),
            weaponAccentRgb = c.weaponFinish.accentColorHex.toInt(),
            weaponSpec = c.activeWeapon,
            hitFlash = c.hitFlashTimerSec > 0f,
        )
    }

    private fun renderOperativeMeshParts(
        uMvp: Int,
        uModel: Int,
        uLightMvp: Int,
        uColorTint: Int,
        pos: Vec3,
        yawDeg: Float,
        pose: com.xfire.game.character.CharacterAnimationPose,
        armorRgb: Int,
        trimRgb: Int,
        visorRgb: Int,
        weaponRgb: Int,
        weaponAccentRgb: Int,
        weaponSpec: WeaponSpec,
        hitFlash: Boolean,
    ) {
        val hipY = pos.y + 0.86f - pose.crouchDrop + pose.bobOffsetY
        val yawRad = yawDeg * GameMath.DEG_TO_RAD
        val fwdX = sin(yawRad)
        val fwdZ = -cos(yawRad)
        val rightX = cos(yawRad)
        val rightZ = sin(yawRad)

        // Left & Right Legs
        val lLegSwing = sin(pose.leftLegPitchDeg * GameMath.DEG_TO_RAD) * 0.25f
        val rLegSwing = sin(pose.rightLegPitchDeg * GameMath.DEG_TO_RAD) * 0.25f
        drawLitBoxRotated(
            uMvp, uModel, uLightMvp, uColorTint,
            pos.x - rightX * 0.16f + fwdX * lLegSwing,
            hipY - 0.42f,
            pos.z - rightZ * 0.16f + fwdZ * lLegSwing,
            0.22f, 0.78f, 0.24f,
            yawDeg, pose.leftLegPitchDeg, armorRgb,
        )
        drawLitBoxRotated(
            uMvp, uModel, uLightMvp, uColorTint,
            pos.x + rightX * 0.16f + fwdX * rLegSwing,
            hipY - 0.42f,
            pos.z + rightZ * 0.16f + fwdZ * rLegSwing,
            0.22f, 0.78f, 0.24f,
            yawDeg, pose.rightLegPitchDeg, armorRgb,
        )

        // Torso & Armor Vest
        val torsoY = hipY + 0.34f
        drawLitBoxRotated(uMvp, uModel, uLightMvp, uColorTint, pos.x, torsoY, pos.z, 0.50f, 0.64f, 0.30f, yawDeg, pose.torsoLeanDeg, armorRgb)
        drawLitBoxRotated(uMvp, uModel, uLightMvp, uColorTint, pos.x + fwdX * 0.04f, torsoY + 0.05f, pos.z + fwdZ * 0.04f, 0.54f, 0.40f, 0.34f, yawDeg, pose.torsoLeanDeg, trimRgb)

        // Tactical Backpack
        drawLitBoxRotated(
            uMvp, uModel, uLightMvp, uColorTint,
            pos.x - fwdX * 0.22f, torsoY + 0.04f, pos.z - fwdZ * 0.22f,
            0.34f, 0.44f, 0.18f, yawDeg, pose.torsoLeanDeg, 0x1E293B,
        )

        // Helmet Head & glowing Visor
        val headY = torsoY + 0.48f
        drawLitBoxRotated(uMvp, uModel, uLightMvp, uColorTint, pos.x, headY, pos.z, 0.34f, 0.34f, 0.34f, yawDeg, 0f, if (hitFlash) 0xFFFFFF else 0x1F2937)
        drawLitBoxRotated(uMvp, uModel, uLightMvp, uColorTint, pos.x + fwdX * 0.14f, headY + 0.02f, pos.z + fwdZ * 0.14f, 0.28f, 0.12f, 0.12f, yawDeg, 0f, visorRgb)

        // Arms & Held 3D Weapon
        val armY = torsoY + 0.14f
        drawLitBoxRotated(
            uMvp, uModel, uLightMvp, uColorTint,
            pos.x - rightX * 0.34f + fwdX * 0.14f, armY, pos.z - rightZ * 0.34f + fwdZ * 0.14f,
            0.16f, 0.52f, 0.16f, yawDeg, pose.leftArmPitchDeg, armorRgb,
        )
        drawLitBoxRotated(
            uMvp, uModel, uLightMvp, uColorTint,
            pos.x + rightX * 0.34f + fwdX * 0.20f, armY, pos.z + rightZ * 0.34f + fwdZ * 0.20f,
            0.16f, 0.52f, 0.16f, yawDeg, pose.rightArmPitchDeg, armorRgb,
        )

        val weaponLength = when (weaponSpec.id) {
            "longshot_xsr" -> 0.96f
            "vx7_carbine", "apex12_shotgun" -> 0.72f
            "krait_smg" -> 0.54f
            "carbon_blade" -> 0.48f
            else -> 0.36f
        }
        val wCx = pos.x + rightX * 0.28f + fwdX * (0.34f + weaponLength * 0.3f)
        val wCz = pos.z + rightZ * 0.28f + fwdZ * (0.34f + weaponLength * 0.3f)
        val wCy = armY + 0.02f
        drawLitBoxRotated(
            uMvp, uModel, uLightMvp, uColorTint,
            wCx, wCy, wCz,
            0.09f, 0.14f, weaponLength,
            yawDeg, -pose.weaponRecoilPitchDeg, weaponRgb,
        )
        drawLitBoxRotated(
            uMvp, uModel, uLightMvp, uColorTint,
            wCx, wCy + 0.06f, wCz,
            0.06f, 0.05f, weaponLength * 0.55f,
            yawDeg, -pose.weaponRecoilPitchDeg, weaponAccentRgb,
        )
    }

    private fun renderWaterPass(lighting: AtmospherePalette, cameraEye: Vec3) {
        val shader = waterShader ?: return
        val water = waterMesh ?: return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        shader.use()
        GLES30.glUniformMatrix4fv(shader.uniform("uMvp"), 1, false, vpMatrix, 0)
        GLES30.glUniform1f(shader.uniform("uTime"), elapsedClockSec)
        GLES30.glUniform3f(shader.uniform("uCameraPos"), cameraEye.x, cameraEye.y, cameraEye.z)
        GLES30.glUniform3f(shader.uniform("uSunDir"), lighting.sunDir.x, lighting.sunDir.y, lighting.sunDir.z)
        GLES30.glUniform3f(shader.uniform("uSunColor"), lighting.sunR, lighting.sunG, lighting.sunB)
        GLES30.glUniform3f(shader.uniform("uFogColor"), lighting.fogR, lighting.fogG, lighting.fogB)
        GLES30.glUniform1f(shader.uniform("uFogStart"), lighting.fogStart)
        GLES30.glUniform1f(shader.uniform("uFogEnd"), 260f)
        GLES30.glUniform3f(shader.uniform("uDeepColor"), lighting.waterDeepR, lighting.waterDeepG, lighting.waterDeepB)
        GLES30.glUniform3f(shader.uniform("uShallowColor"), lighting.waterShallowR, lighting.waterShallowG, lighting.waterShallowB)
        water.draw()
        frameDrawCalls++
        frameTriangles += water.triangleCount
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun renderSafeZoneWall(engine: MatchEngine) {
        val shader = zoneShader ?: return
        val wall = zoneWallMesh ?: return
        val sz = engine.safeZone.snapshot()
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)
        shader.use()
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, sz.currentCenter.x, 0f, sz.currentCenter.z)
        Matrix.scaleM(modelMatrix, 0, sz.currentRadius, 1f, sz.currentRadius)
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(shader.uniform("uMvp"), 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(shader.uniform("uModel"), 1, false, modelMatrix, 0)
        GLES30.glUniform1f(shader.uniform("uTime"), elapsedClockSec)
        if (sz.isShrinking) {
            GLES30.glUniform3f(shader.uniform("uZoneColor"), 1.0f, 0.35f, 0.15f)
        } else {
            GLES30.glUniform3f(shader.uniform("uZoneColor"), 0.0f, 0.85f, 1.0f)
        }
        wall.draw()
        frameDrawCalls++
        frameTriangles += wall.triangleCount
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun renderVfxAndWeather(
        settings: GameSettings,
        cameraEye: Vec3,
        mode: SceneRenderMode,
        engine: MatchEngine?,
    ) {
        val shader = unlitShader ?: return
        val box = unitBoxMesh ?: return
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        shader.use()
        val uMvp = shader.uniform("uMvp")
        val uAlpha = shader.uniform("uAlpha")

        if (mode == SceneRenderMode.MATCH && engine != null) {
            for (tracer in engine.tracers) {
                val mid = (tracer.start + tracer.end) * 0.5f
                val dir = tracer.end - tracer.start
                val len = dir.length().coerceIn(0.5f, 80f)
                val yaw = kotlin.math.atan2(dir.x, -dir.z) * GameMath.RAD_TO_DEG
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, mid.x, mid.y, mid.z)
                Matrix.rotateM(modelMatrix, 0, -yaw, 0f, 1f, 0f)
                Matrix.scaleM(modelMatrix, 0, 0.07f, 0.07f, len)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
                GLES30.glUniform1f(uAlpha, (tracer.remainingLifeSec / 0.085f).coerceIn(0.15f, 1f))
                box.draw()
                frameDrawCalls++
            }
            for (spark in engine.impactSparks) {
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, spark.position.x, spark.position.y, spark.position.z)
                val s = 0.25f + (1f - spark.remainingLifeSec / 0.28f) * 0.35f
                Matrix.scaleM(modelMatrix, 0, s, s, s)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
                GLES30.glUniform1f(uAlpha, (spark.remainingLifeSec / 0.28f).coerceIn(0.1f, 1f))
                box.draw()
                frameDrawCalls++
            }
        }

        if (settings.weatherCondition == WeatherCondition.TROPICAL_RAIN && settings.graphicsPreset.dynamicWeatherParticles) {
            val count = (28 * settings.graphicsPreset.particleMultiplier).toInt().coerceAtLeast(10)
            GLES30.glUniform1f(uAlpha, 0.42f)
            for (i in 0 until count) {
                val angle = i * 2.3999f
                val r = 4f + (i % 7) * 3.5f
                val rx = cameraEye.x + cos(angle) * r
                val rz = cameraEye.z + sin(angle) * r
                val fall = ((elapsedClockSec * 18f + i * 2.7f) % 16f)
                val ry = cameraEye.y + 8f - fall
                Matrix.setIdentityM(modelMatrix, 0)
                Matrix.translateM(modelMatrix, 0, rx, ry, rz)
                Matrix.scaleM(modelMatrix, 0, 0.03f, 0.85f, 0.03f)
                Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
                GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
                box.draw()
                frameDrawCalls++
            }
        }
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawLitBox(
        uMvp: Int,
        uModel: Int,
        uLightMvp: Int,
        uColorTint: Int,
        cx: Float,
        cy: Float,
        cz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        rgbHex: Int,
    ) {
        val box = unitBoxMesh ?: return
        setBoxModel(cx, cy, cz, sx, sy, sz)
        commitLitMesh(uMvp, uModel, uLightMvp, uColorTint, rgbHex, box)
    }

    private fun drawLitBoxRotated(
        uMvp: Int,
        uModel: Int,
        uLightMvp: Int,
        uColorTint: Int,
        cx: Float,
        cy: Float,
        cz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
        yawDeg: Float,
        pitchDeg: Float,
        rgbHex: Int,
    ) {
        val box = unitBoxMesh ?: return
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, cx, cy, cz)
        Matrix.rotateM(modelMatrix, 0, -yawDeg, 0f, 1f, 0f)
        if (pitchDeg != 0f) {
            Matrix.rotateM(modelMatrix, 0, pitchDeg, 1f, 0f, 0f)
        }
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
        commitLitMesh(uMvp, uModel, uLightMvp, uColorTint, rgbHex, box)
    }

    private fun drawLitCylinder(
        uMvp: Int,
        uModel: Int,
        uLightMvp: Int,
        uColorTint: Int,
        x: Float,
        baseY: Float,
        z: Float,
        diam: Float,
        height: Float,
        rgbHex: Int,
    ) {
        val cyl = unitCylinderMesh ?: return
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, baseY, z)
        Matrix.scaleM(modelMatrix, 0, diam, height, diam)
        commitLitMesh(uMvp, uModel, uLightMvp, uColorTint, rgbHex, cyl)
    }

    private fun drawLitCanopy(
        uMvp: Int,
        uModel: Int,
        uLightMvp: Int,
        uColorTint: Int,
        x: Float,
        baseY: Float,
        z: Float,
        diam: Float,
        height: Float,
        rgbHex: Int,
    ) {
        val cone = unitConeMesh ?: return
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, x, baseY, z)
        Matrix.scaleM(modelMatrix, 0, diam, height, diam)
        commitLitMesh(uMvp, uModel, uLightMvp, uColorTint, rgbHex, cone)
    }

    private fun commitLitMesh(
        uMvp: Int,
        uModel: Int,
        uLightMvp: Int,
        uColorTint: Int,
        rgbHex: Int,
        mesh: GpuMesh,
    ) {
        Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)
        Matrix.multiplyMM(lightMvpMatrix, 0, lightVpMatrix, 0, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uMvp, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMatrix, 0)
        GLES30.glUniformMatrix4fv(uLightMvp, 1, false, lightMvpMatrix, 0)
        val r = ((rgbHex shr 16) and 0xFF) / 255f
        val g = ((rgbHex shr 8) and 0xFF) / 255f
        val b = (rgbHex and 0xFF) / 255f
        GLES30.glUniform3f(uColorTint, r, g, b)
        mesh.draw()
        frameDrawCalls++
        frameTriangles += mesh.triangleCount
    }

    private fun setBoxModel(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, cx, cy, cz)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
    }

    private fun setScaledModel(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float, yawDeg: Float) {
        Matrix.setIdentityM(modelMatrix, 0)
        Matrix.translateM(modelMatrix, 0, cx, cy, cz)
        Matrix.rotateM(modelMatrix, 0, -yawDeg, 0f, 1f, 0f)
        Matrix.scaleM(modelMatrix, 0, sx, sy, sz)
    }

    private data class AtmospherePalette(
        val sunDir: Vec3,
        val sunR: Float, val sunG: Float, val sunB: Float,
        val skyAmbR: Float, val skyAmbG: Float, val skyAmbB: Float,
        val gndAmbR: Float, val gndAmbG: Float, val gndAmbB: Float,
        val fogR: Float, val fogG: Float, val fogB: Float,
        val fogStart: Float,
        val waterDeepR: Float, val waterDeepG: Float, val waterDeepB: Float,
        val waterShallowR: Float, val waterShallowG: Float, val waterShallowB: Float,
    )

    private fun resolveAtmosphere(tod: TimeOfDay, weather: WeatherCondition): AtmospherePalette {
        val mistFactor = when (weather) {
            WeatherCondition.CLEAR -> 1.0f
            WeatherCondition.TROPICAL_RAIN -> 0.55f
            WeatherCondition.COASTAL_MIST -> 0.35f
        }
        return when (tod) {
            TimeOfDay.TROPICAL_NOON -> AtmospherePalette(
                sunDir = Vec3(0.45f, 0.84f, 0.30f).normalized(),
                sunR = 1.0f, sunG = 0.96f, sunB = 0.88f,
                skyAmbR = 0.36f, skyAmbG = 0.45f, skyAmbB = 0.56f,
                gndAmbR = 0.20f, gndAmbG = 0.22f, gndAmbB = 0.19f,
                fogR = 0.52f, fogG = 0.75f, fogB = 0.88f,
                fogStart = 55f * mistFactor,
                waterDeepR = 0.04f, waterDeepG = 0.24f, waterDeepB = 0.42f,
                waterShallowR = 0.08f, waterShallowG = 0.55f, waterShallowB = 0.65f,
            )
            TimeOfDay.GOLDEN_SUNSET -> AtmospherePalette(
                sunDir = Vec3(0.75f, 0.36f, 0.55f).normalized(),
                sunR = 1.0f, sunG = 0.62f, sunB = 0.34f,
                skyAmbR = 0.34f, skyAmbG = 0.28f, skyAmbB = 0.38f,
                gndAmbR = 0.22f, gndAmbG = 0.16f, gndAmbB = 0.14f,
                fogR = 0.66f, fogG = 0.44f, fogB = 0.38f,
                fogStart = 45f * mistFactor,
                waterDeepR = 0.08f, waterDeepG = 0.16f, waterDeepB = 0.28f,
                waterShallowR = 0.28f, waterShallowG = 0.38f, waterShallowB = 0.45f,
            )
            TimeOfDay.NIGHT_OPS -> AtmospherePalette(
                sunDir = Vec3(-0.35f, 0.75f, -0.45f).normalized(),
                sunR = 0.38f, sunG = 0.48f, sunB = 0.72f,
                skyAmbR = 0.12f, skyAmbG = 0.17f, skyAmbB = 0.28f,
                gndAmbR = 0.07f, gndAmbG = 0.09f, gndAmbB = 0.13f,
                fogR = 0.06f, fogG = 0.10f, fogB = 0.17f,
                fogStart = 36f * mistFactor,
                waterDeepR = 0.02f, waterDeepG = 0.06f, waterDeepB = 0.14f,
                waterShallowR = 0.05f, waterShallowG = 0.14f, waterShallowB = 0.24f,
            )
        }
    }
}

class XFireGLSurfaceView(
    context: Context,
    val renderer: XFireRenderer,
) : GLSurfaceView(context) {
    private var lastAppliedScale = 1.0f
    private var pendingScale = 1.0f
    private var nativeWidth = 0
    private var nativeHeight = 0

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (nativeWidth == 0 && w > 0 && h > 0) {
            nativeWidth = w
            nativeHeight = h
        } else if (w > nativeWidth && h > nativeHeight && pendingScale <= 1.0f) {
            nativeWidth = w
            nativeHeight = h
        }
        applyResolutionScale(pendingScale, force = true)
    }

    fun applyResolutionScale(scale: Float, force: Boolean = false) {
        pendingScale = scale
        if (!force && kotlin.math.abs(scale - lastAppliedScale) < 0.02f) return
        val baseW = if (nativeWidth > 0) nativeWidth else width
        val baseH = if (nativeHeight > 0) nativeHeight else height
        if (baseW <= 0 || baseH <= 0) return
        lastAppliedScale = scale
        val targetW = (baseW * scale).toInt().coerceAtLeast(480)
        val targetH = (baseH * scale).toInt().coerceAtLeast(270)
        holder.setFixedSize(targetW, targetH)
    }
}
