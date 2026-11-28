# NEXUS 3D Studio

An offline-first 3D creation studio for Android tablets and phones — model, sculpt, rig,
animate, light, and render 3D scenes without ever touching a network connection.
Built around a pure-Kotlin engine core with an Android/Compose shell and an OpenGL ES 3
viewport.

> **Status: work in progress.** Feature code is broad, but see
> [Verification status](#verification-status) before trusting any build output.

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
| `app` (Android) | Compiles under a **hand-written stub of the Android/Compose API surface** used by the code (this dev sandbox has no Android SDK). Zero compile errors. **It has never been compiled against the real Android SDK, never run on a device/emulator, and no APK has ever been produced.** Room/kapt annotation processing, DataStore, MediaCodec video export and the GLES3 render path are unverified at runtime. |
| Gradle wrapper | Not exercised here; builds above assume a working Android toolchain. |

Before shipping: open in Android Studio with a real SDK, fix whatever the real
Compose/material3/room-compiler toolchain reports, then test on-device. The stubs prove
type-consistency of call sites, not API-semantic correctness or runtime behavior.

## License

All rights reserved (no license file yet).
