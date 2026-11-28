# NEXUS 3D Studio

An offline-first 3D creation studio for Android tablets and phones — model, sculpt, rig,
animate, light, and render 3D scenes without ever touching a network connection.
Built around a pure-Kotlin engine core with an Android/Compose shell and an OpenGL ES 3
viewport.

> **Status: work in progress.** Feature code is broad, but see
> [Verification status](#verification-status) before trusting any build output.
> Notably: the Android build, APK and app launch are now real (CI + a physical
> phone); the GL viewport was recently re-hosted in a `TextureView` and is
> awaiting confirmation on the device that found the bug.

## Features

- **Viewport** — OpenGL ES 3 renderer with orbit/pan/zoom camera, wireframe/shaded modes,
  grid overlay, FPS stats, touch-gesture navigation.
- **Modeling** — primitive library (cube, sphere, icosphere, cylinder, cone, torus, plane,
  capsule, pyramid, monkey…), edit-mode vertex/face tools, mesh operations (extrude,
  bevel, subdivide, merge, mirror, weld, fill, triangulate…).
- **Sculpt** — multi-brush sculpting (clay, smooth, inflate, pinch, grab…) with
  symmetry and tablet-friendly pressure handling.
- **Rigging & animation** — humanoid/quadruped/generic skeletons, automatic skin weights,
  bone paint weights, IK posing, animation clips with F-curve interpolation.
- **Lighting & materials** — directional/point/spot/area lights with shadows, PBR-style
  material presets.
- **Physics** — rigid bodies, collision shapes, simulation stepping.
- **Spatial acceleration** — BVH over fan-triangulated meshes (Bvh.build): nearest-hit
  ray queries and AABB/sphere region queries; automatically used by the pickers and the
  sculpt raycast above ~2k triangles.
- **Particles** — GPU-agnostic particle system with engine-side presets.
- **Projects** — Room-backed project library with autosave/recovery, DataStore
  preferences, `.nexus` project format (`libnexus` style JSON envelope).
- **Import/Export** — OBJ, STL, PLY, GLB import; export to image (PNG/JPEG), video,
  3D (GLB/OBJ/STL), or `.nexus` project; FileProvider-based sharing.
- **Offline by design** — the manifest declares no `INTERNET` permission. Everything runs
  on-device.

## Repository layout

```
core/                          Pure Kotlin/JVM engine — ZERO Android dependencies
  src/main/kotlin/nexus/core/  math, mesh, sculpt, rig, anim, physics, particles,
                               lighting, material, io (OBJ/STL/PLY/GLB), assets,
                               serialization, scene, selection, camera, spatial
                               (BVH), Engine.kt
  src/test/.../TestMain.kt     Engine verification suite (143 checks)

app/                           Android app (Jetpack Compose + OpenGL ES)
  app/src/main/java/com/nexus/studio/
    MainActivity.kt, NexusApp.kt
    ui/                        theme, components, project browser, editor shell,
                               tool rail, side panels, timeline, export dialog,
                               settings, navigation
    viewmodel/EditorViewModel.kt
    render/                    GLSurfaceView renderer, shaders, GPU mesh,
                               viewport snapshot
    gl/                        Frustum, ShaderProgram
    data/                      Room entities/DAO/database, repositories
                               (projects, settings), project format files
    export/                    Image/Video exporters
  app/src/main/res             Icons, theme colors, strings
```

## Building

### Engine core (any JVM)

```bash
./gradlew :core:test          # runs JUnit-ish checks via the gradle harness
```

Or compile/run the verification suite directly with `kotlinc`:

```bash
kotlinc core/src/main/kotlin -d /tmp/core-out
kotlinc core/src/test/kotlin/nexus/core/TestMain.kt -cp /tmp/core-out -d /tmp/core-test-out
java -cp "/tmp/core-test-out:/tmp/core-out:$(kotlinc -print-path)/lib/kotlin-stdlib.jar" \
     nexus.core.TestMainKt
```

### Android app (Android SDK + Android Studio)

```bash
./gradlew :app:assembleDebug     # debug APK
```

The app module is a standard Android Gradle project (`compileSdk 34`, `minSdk 26`,
Compose BOM 2024.06.00, Room 2.6.1 with kapt, DataStore preferences, navigation-compose).
Open the repo in Android Studio and run the `app` module, or use the Gradle wrapper.

## Verification status

Be honest about what has been proven vs. what merely looks plausible:

| Layer | Status |
|---|---|
| `core` (engine) | Compiles, and **143/143 checks pass** in `TestMain.kt` (math, mesh ops, primitives, sculpting, rigging/skinning, animation, physics, particles, lighting, camera, IO round-trips, asset library, serialization, BVH ray/region queries incl. brute-force equivalence). |
| `app` (Android) | **Built against the real Android SDK in CI** (`assembleDebug`, `:core:test` + `:app:testDebugUnitTest` gated). A debug APK is published as the `nexus3dstudio-debug-apk` workflow artifact on every push to `arena/e741686b-eth-engine`. **The app has been installed and launched on a physical phone** (2026-11-28): it starts, the project loads, scene objects (cube, camera, sun) are live and editable in the side panel, and export/capture paths exist — but the first device run showed a broken editor layout (top bar and tool rail composited black; GL viewport showed only its clear colour) that could not reproduce anywhere but that device. The fix (commit `32cad83`) re-hosts the GL viewport in a `TextureView` instead of a punched `GLSurfaceView` surface, fills the side panel to full height, gives small windows a proportional panel width, and adds an on-device GL diagnostics overlay (tool rail "i" button: renderer string, frame/draw counts, last frame error). **Device confirmation of that fix is pending — treat the current APK as unverified until re-tested.** Room/kapt annotation processing, DataStore, MediaCodec video export and the GLES3 render path remain unverified at runtime. |
| Gradle wrapper | Not exercised here; CI uses a downloaded Gradle 8.9 with the Android SDK preinstalled on the runner. |

Before trusting a build: download the latest `nexus3dstudio-debug-apk` artifact from the
`build-apk` workflow run and install it (uninstall any older build first). If the viewport
is still blank, enable the tool rail "i" overlay and report what it shows (renderer string,
frame/draw counts, last frame error).

## License

All rights reserved (no license file yet).
