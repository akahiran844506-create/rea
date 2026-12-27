# X FIRE — Android 3D Battle Royale (`com.xfire.game`)

Original landscape Android 3D Battle Royale / Survival / Tactical Shooter built with **Kotlin**, **OpenGL ES 3.0 (`GLES30`)**, **Jetpack Compose**, **AndroidX DataStore**, **OkHttp WebSocket**, and a **procedural PCM/WAV audio engine**.

## Repository Context & Architecture Decision

- The root `rea` repository (`package.json`, `src/`, `bridge/`) is a TypeScript reverse-engineering CLI and MCP server.
- `android-app/` contains the preserved `com.rea.stream` (StreamTube) Android application.
- **X FIRE** lives as an independent, self-contained Gradle Android project in `xfire-android/` so existing `rea` and `android-app/` code and build pipelines remain completely intact.
- Because Unity, Godot, Unreal, Android NDK, and Filament's offline `matc` compiler are not installed in the build container, X FIRE uses native **OpenGL ES 3.0 (`#version 300 es`)** shaders paired with **Jetpack Compose** UI/HUD—giving hardware-accelerated 3D rendering, dynamic shadow mapping, animated water, articulated 3D character rigs, and responsive landscape touch controls with zero external binary engine dependencies.

## Implemented Modules (`app/src/main/java/com/xfire/game/`)

| Module | Purpose |
| --- | --- |
| `XFireApplication.kt` & `MainActivity.kt` | App container, crash-handler installation, immersive `sensorLandscape` activity, single `XFireGLSurfaceView` host |
| `core/` | Tagged `GameError` / `GameResult`, `Vec2`/`Vec3`/`GameMath`, and `CrashRecoveryManager` |
| `performance/` | 4GB RAM budget resolver (`DeviceMemoryProfileResolver`), `Low/Medium/High/Ultra` presets, FPS target (`30/45/60`), resolution scaling (`65%..115%`), live telemetry |
| `security/` & `auth/` | `InputValidator`, Android Keystore AES-256-GCM + SHA-256 `EncryptedSaveVault`, local operative profile (`PlayerAccountManager`) |
| `settings/` | Persistent DataStore graphics, FPS, resolution scale, weather, time of day, touch sensitivity, invert Y, auto-pickup, and audio volumes |
| `world/` | Deterministic 480m × 480m **Solara Archipelago** island generator (beaches, jungle, mountain crest, sunken river, twin walkable bridges, village, industrial depot, roads, training pier) |
| `character/` | Third-person `CharacterController` (walk/run/sprint/jump/crouch, bridge decks, AABB & cylinder collision), `CameraController` (orbit, ADS zoom, recoil shake, pull-in, lobby turntable), `ProceduralAnimator` |
| `inventory/` | Original X FIRE arsenal (`VX-7 Carbine`, `Krait-9 SMG`, `Apex-12 Tactical`, `Longshot-XSR`, `Pulse-P4`, `Carbon-Edge`), armor/helmets/backpacks, consumables, world crates |
| `progression/` | 3 original Operatives (`VEX`, `KAIRO`, `NYX`), skins, weapon finishes, XP/leveling, daily/career missions, 7-tier Supply Pass rewards |
| `simulation/` | `MatchEngine` supporting **Training Mode**, **Offline Practice** (15 labeled `[AI]` bots), **Survival Mode**, **Team 4v4 Clash**, shrinking Safe Zone storm, ballistics, and spectator camera |
| `network/` | Honest `WebSocketMultiplayerTransport` (`wss://` TLS enforced, room create/join, state packets, exponential-backoff reconnect, explicit offline guards) |
| `audio/` | `ProceduralSoundBank` synthesizing copyright-free 16-bit WAV SFX, looping tactical synth music, and coastal surf ambience via `SoundPool` and `AudioTrack` |
| `engine/gles/` | Custom GLSL ES 3.00 shaders (lit terrain/props + PCF shadow map, animated ocean/river water, glowing safe-zone energy dome, rain particles, sky dome) & chunked LOD culling |
| `ui/` | Loading screen, Main Menu, interactive 3D Lobby, Operatives, Armory, Missions & Supply Pass, Profile & Settings, and multi-touch Landscape Battle Royale HUD with interactive map |

## Build Instructions

Prerequisites: JDK 21, Android SDK (`platforms;android-35`, `build-tools;35.0.0`).

```bash
cd xfire-android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Optional signed release APK (provide your own keystore outside git via `keystore.properties` or environment variables `XFIRE_KEYSTORE_PATH`, `XFIRE_KEYSTORE_PASSWORD`, `XFIRE_KEY_ALIAS`, `XFIRE_KEY_PASSWORD`):

```bash
./gradlew assembleRelease
```

## Installation Instructions

Install the built debug-signed APK (`xfire-android/app/build/outputs/apk/debug/app-debug.apk`) onto an Android 7.0+ (API 24+, OpenGL ES 3.0) device over USB debugging:

```bash
adb install -r xfire-android/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.xfire.game/.MainActivity
```

## Known Limitations

- **No Live Android Device/Emulator in Container**: `KVM=no` and no Android system image or physical device is attached to this Linux VM, so real on-device GPU shader execution and touch ergonomics could not be run on hardware here; UI, layout across `640x360`, `854x480`, and `1280x800` landscape configurations, and simulation logic were verified via Robolectric + JVM unit tests.
- **Multiplayer Relay**: No hosted free multiplayer backend server is deployed in this repository; **Online Battle Royale** requires pointing the Multiplayer Relay dialog at a live TLS `wss://` server implementing the JSON packet protocol (`HELLO`, `CREATE_ROOM`, `JOIN_ROOM`, `ROOM_STATE`, `PLAYER_STATE`, `MATCH_SNAPSHOT`). Offline modes (`Training Mode`, `Offline Practice`, `Survival Mode`, `Team 4v4 Clash`) explicitly label `[AI]` bots and work offline.
- **Release Signing**: No private release keystore is included in the repository; the verified deliverable is the debug-signed `app-debug.apk` alongside a verified R8-shrunk `app-release-unsigned.apk`.

## Future Improvement Roadmap

1. Host a lightweight authoritative WebSocket matchmaker and room relay (e.g., Cloud Run / Cloudflare Durable Objects) implementing the `NetworkPacket` protocol.
2. Add hardware-device `connectedAndroidTest` GPU shader & frame-pacing benchmarks across 4GB RAM Android phones.
3. Expand Solara Archipelago with glTF static meshes, destructible crate physics, and squad voice chat.
