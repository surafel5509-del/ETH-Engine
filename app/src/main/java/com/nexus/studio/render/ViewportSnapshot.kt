package com.nexus.studio.render

import nexus.core.math.Mat4
import nexus.core.math.Vec3
import nexus.core.scene.ShadingMode
import nexus.core.scene.ViewPreset

/** Immutable snapshot of everything the GL thread needs for one frame. Deep-copied on the UI thread. */
data class MaterialSnapshot(
    val baseColor: Vec3,
    val metallic: Float,
    val roughness: Float,
    val specular: Float,
    val emission: Vec3,
    val emissionStrength: Float,
    val alpha: Float,
    val doubleSided: Boolean
)

data class LightSnapshot(
    val type: Int,          // 0 dir, 1 point, 2 spot, 3 ambient contribution via uAmbient instead
    val color: Vec3,
    val intensity: Float,
    val direction: Vec3,    // for dir/spot: normalized forward
    val position: Vec3,     // for point/spot
    val range: Float,
    val cosInner: Float,
    val cosOuter: Float,
    val castShadows: Boolean
)

data class ObjectSnapshot(
    val id: String,
    val visible: Boolean,
    val geometryVersion: Int,
    val positions: FloatArray,
    val normals: FloatArray,
    val uvs: FloatArray?,
    val triIndices: IntArray,
    val wireIndices: IntArray,
    val material: MaterialSnapshot,
    val model: Mat4,        // world matrix
    val selected: Boolean,
    val boundsMin: Vec3,
    val boundsMax: Vec3
)

enum class GizmoMode { MOVE, ROTATE, SCALE, NONE }

data class ViewportSnapshot(
    val version: Long,
    val objects: List<ObjectSnapshot>,
    val lights: List<LightSnapshot>,
    val ambient: Vec3,
    val shadingMode: ShadingMode,
    val showGrid: Boolean,
    val showGizmo: Boolean,
    val gizmoMode: GizmoMode,
    val gizmoCenter: Vec3,
    val useOrbitCamera: Boolean,   // false => render from the scene's active camera
    val viewPreset: ViewPreset,
    val orbitTarget: Vec3,
    val orbitYawDeg: Float,
    val orbitPitchDeg: Float,
    val orbitDistance: Float,
    val orbitFovDeg: Float,
    val cameraView: Mat4,          // active camera view matrix (when !useOrbitCamera)
    val cameraProjection: Mat4,    // active camera projection (when !useOrbitCamera)
    val qualityShadows: Boolean,
    val transparentBackground: Boolean,
    val particles: List<ParticleSnapshot>,
    val clipPlaneActive: Boolean = false
)

data class ParticleSnapshot(
    val positions: FloatArray,
    val colors: FloatArray,
    val sizes: FloatArray,
    val count: Int
)
