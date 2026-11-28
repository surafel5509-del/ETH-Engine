package nexus.core

import nexus.core.anim.AnimationClip
import nexus.core.anim.AnimationPlayer
import nexus.core.mesh.Primitives
import nexus.core.scene.Scene
import nexus.core.scene.SceneObject
import nexus.core.scene.SceneNodeType
import nexus.core.math.Vec3

/**
 * Facade over the modular engine architecture. Android code talks to this object;
 * heavy lifting lives in the module packages (mesh, anim, particles, physics, serialization, io).
 *
 * Module map:
 *   CoreEngine        -> this object (lifecycle, scene container)
 *   SceneManager      -> [nexus.core.scene.Scene]
 *   MeshSystem        -> [nexus.core.mesh] (Mesh, Primitives, MeshOps)
 *   TransformSystem   -> [nexus.core.math.Mat4] (model matrices) + SceneObject.transform
 *   MaterialSystem    -> [nexus.core.material.Material]
 *   LightingSystem    -> [nexus.core.lighting.LightData]
 *   CameraSystem      -> [nexus.core.camera.CameraData]
 *   AnimationSystem   -> [nexus.core.anim]
 *   RiggingSystem     -> [nexus.core.rig] (bone skeleton + skinning)
 *   SculptingSystem   -> [nexus.core.sculpt.Sculptor]
 *   PhysicsSystem     -> [nexus.core.physics.PhysicsWorld]
 *   SpatialIndex      -> [nexus.core.spatial.Bvh] (ray queries, region queries over triangles)
 *   RenderEngine      -> app module (OpenGL ES 3.0); core feeds it triangulated buffers
 *   ProjectManager    -> [nexus.core.serialization.ProjectFormat] + app Room/fistore
 *   AssetManager      -> [nexus.core.assets.AssetLibrary] (bundled offline assets)
 *   ExportManager     -> [nexus.core.io] + app MediaCodec pipeline
 */
object Engine {

    fun newScene(name: String = "Untitled", withDefaults: Boolean = true): Scene {
        val scene = Scene(name)
        if (withDefaults) scene.ensureDefaults()
        return scene
    }

    fun addPrimitive(scene: Scene, primitiveName: String): SceneObject {
        val mesh = Primitives.create(primitiveName)
        val obj = SceneObject(name = primitiveName, type = SceneNodeType.MESH, mesh = mesh)
        val mat = scene.materials.firstOrNull() ?: nexus.core.material.Material.defaultPlastic().also { scene.materials.add(it) }
        obj.materialSlots.add(mat.id)
        scene.addObject(obj)
        return obj
    }

    /** Convenience: evaluate a clip at [frame] (used by preview playback & export). */
    fun previewFrame(scene: Scene, clip: AnimationClip, frame: Double) = AnimationPlayer.apply(scene, clip, frame)
}
