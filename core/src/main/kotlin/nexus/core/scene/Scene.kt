package nexus.core.scene

import nexus.core.camera.CameraData
import nexus.core.camera.ProjectionMode
import nexus.core.lighting.LightData
import nexus.core.material.Material
import nexus.core.math.Mat4
import nexus.core.math.Vec3
import nexus.core.mesh.Mesh

enum class SceneNodeType { MESH, LIGHT, CAMERA, EMPTY }

data class Transform(
    var position: Vec3 = Vec3.ZERO,
    var rotationDeg: Vec3 = Vec3.ZERO,
    var scale: Vec3 = Vec3.ONE
) {
    fun modelMatrix(): Mat4 = Mat4.model(position, rotationDeg, scale)

    fun clone() = Transform(position, rotationDeg, scale)
}

class SceneObject(
    val id: String = newId(),
    var name: String,
    val type: SceneNodeType,
    var transform: Transform = Transform(),
    var visible: Boolean = true,
    var locked: Boolean = false,
    var parentId: String? = null,
    var mesh: Mesh? = null,
    var materialSlots: MutableList<String> = mutableListOf(),  // material ids per slot, faceMaterial indexes into this
    var light: LightData? = null,
    var camera: CameraData? = null
) {
    /** Deep copy under a fresh id. Name is preserved (call sites rename for "duplicate" UX). */
    fun clone(): SceneObject =
        SceneObject(newId(), name, type, transform.clone(), visible, locked, parentId,
            mesh?.clone(), materialSlots.toMutableList(), light?.copy(), camera?.clone())

    fun boundsCenterLocal(): Vec3 = mesh?.bounds()?.center ?: Vec3.ZERO

    companion object {
        private var counter = 0
        fun newId(): String {
            // time-seeded per-process unique id (no external deps)
            counter++
            return (System.nanoTime() xor (counter.toLong() shl 20)).toString(16)
        }
    }
}

enum class ActiveTool { SELECT, MOVE, ROTATE, SCALE }
enum class ShadingMode { SOLID, WIREFRAME, MATERIAL_PREVIEW, RENDERED }
enum class ViewPreset { PERSPECTIVE, FRONT, BACK, RIGHT, LEFT, TOP, BOTTOM }

class Scene(var name: String = "Untitled") {
    val objects = mutableListOf<SceneObject>()
    val materials = mutableListOf<Material>()
    var activeCameraId: String? = null
    var fps: Int = 30
    var frameStart: Int = 0
    var frameEnd: Int = 250

    /** World matrix including parent chain (translation/rotation/scale compose down the tree). */
    fun worldMatrix(obj: SceneObject, cache: MutableMap<String, Mat4> = HashMap(), idIndex: Map<String, SceneObject>? = null): Mat4 {
        cache[obj.id]?.let { return it }
        val local = obj.transform.modelMatrix()
        val parent = obj.parentId?.let { pid -> idIndex?.get(pid) ?: objects.find { it.id == pid } }
        val world = if (parent != null) worldMatrix(parent, cache, idIndex) * local else local
        cache[obj.id] = world
        return world
    }

    fun findObject(id: String): SceneObject? = objects.find { it.id == id }

    fun findMaterial(id: String): Material? = materials.find { it.id == id }

    fun addObject(o: SceneObject) { objects.add(o) }

    fun removeObject(id: String) {
        objects.removeAll { it.id == id }
        // detach children (reparent to world) — documented behaviour
        objects.forEach { if (it.parentId == id) it.parentId = null }
    }

    /** Direct (non-recursive) children of [id], or roots when null. */
    fun childrenOf(id: String?): List<SceneObject> = objects.filter { it.parentId == id }

    fun roots(): List<SceneObject> = childrenOf(null)

    fun meshObjects(): List<SceneObject> = objects.filter { it.type == SceneNodeType.MESH && it.mesh != null }

    fun ensureDefaults() {
        if (materials.isEmpty()) materials.add(Material.defaultPlastic())
        if (objects.none { it.type == SceneNodeType.CAMERA }) {
            val cam = SceneObject(name = "Camera", type = SceneNodeType.CAMERA, camera = CameraData())
            cam.transform.position = Vec3(6f, 5f, 8f)
            cam.transform.rotationDeg = Vec3(-25f, 35f, 0f)
            addObject(cam)
            activeCameraId = cam.id
        }
        if (objects.none { it.type == SceneNodeType.LIGHT }) {
            val sun = SceneObject(name = "Sun", type = SceneNodeType.LIGHT, light = LightData.sun())
            sun.transform.position = Vec3(5f, 8f, 4f)
            sun.transform.rotationDeg = Vec3(-50f, 30f, 0f)
            addObject(sun)
        }
    }

    fun deepCopy(): Scene {
        val s = Scene(name)
        for (m in materials) s.materials.add(m.clone())
        val idMap = HashMap<String, String>()
        for (o in objects) {
            val copy = o.clone()
            idMap[o.id] = copy.id
            s.objects.add(copy)
        }
        // remap material slot ids (materials cloned with same id order — clone keeps id? clone re-ids)
        for (o in s.objects) {
            o.parentId = o.parentId?.let { idMap[it] }
        }
        s.activeCameraId = activeCameraId?.let { idMap[it] }
        // remap material ids: match by index order (clone preserves order)
        for ((i, m) in materials.withIndex()) {
            val newId = s.materials[i].id
            for (o in s.objects) {
                for (j in o.materialSlots.indices) {
                    if (o.materialSlots[j] == m.id) o.materialSlots[j] = newId
                }
            }
        }
        s.fps = fps; s.frameStart = frameStart; s.frameEnd = frameEnd
        return s
    }
}
