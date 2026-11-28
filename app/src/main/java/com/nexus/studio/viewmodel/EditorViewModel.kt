package com.nexus.studio.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import nexus.core.Engine
import nexus.core.anim.AnimatedProperty
import nexus.core.anim.AnimationClip
import nexus.core.anim.AnimationPlayer
import nexus.core.math.Mat4
import nexus.core.math.Vec3
import nexus.core.mesh.Mesh
import nexus.core.mesh.MeshOps
import nexus.core.mesh.Primitives
import nexus.core.rig.Skeleton
import nexus.core.rig.SkinBinding
import nexus.core.rig.autoSkinWeights
import nexus.core.rig.skinPositions
import nexus.core.scene.ActiveTool
import nexus.core.scene.Scene
import nexus.core.scene.SceneNodeType
import nexus.core.scene.SceneObject
import nexus.core.scene.ShadingMode
import nexus.core.scene.ViewPreset
import nexus.core.sculpt.Sculptor
import nexus.core.sculpt.StrokeSample
import nexus.core.camera.CameraData
import kotlin.math.cos
import kotlin.math.sin
import nexus.core.lighting.LightData
import nexus.core.material.Material
import com.nexus.studio.data.ProjectRepository
import com.nexus.studio.data.RenderQuality
import com.nexus.studio.data.SettingsRepository
import com.nexus.studio.render.GizmoMode
import com.nexus.studio.render.LightSnapshot
import com.nexus.studio.render.MaterialSnapshot
import com.nexus.studio.render.ObjectSnapshot
import com.nexus.studio.render.ParticleSnapshot
import com.nexus.studio.render.ViewportSnapshot
import com.nexus.studio.export.ImageExporter
import com.nexus.studio.export.VideoExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class EditorMode { OBJECT, EDIT, SCULPT }
enum class GizmoTool { MOVE, ROTATE, SCALE, NONE }

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    val repo = ProjectRepository(app)
    val settingsRepo = SettingsRepository(app)

    // ------------------------------------------------------------- project state
    var projectId by mutableStateOf<String?>(null); private set
    var projectName by mutableStateOf("Untitled"); private set
    var unsavedChanges by mutableStateOf(false); private set
    var isLoading by mutableStateOf(false); private set
    var isBusy by mutableStateOf(false); private set           // for export/render operations
    var statusMessage by mutableStateOf<String?>(null)          // snackbar text
    var showRecoveryPrompt by mutableStateOf<Pair<String, String>?>(null)  // (autosaveName, projectId)

    // ------------------------------------------------------------- scene state
    var scene by mutableStateOf(Engine.newScene("Untitled")); private set
    var clips by mutableStateOf(listOf(AnimationClip("Action"))); private set
    var activeClipIndex by mutableIntStateOf(0); private set
    val activeClip: AnimationClip get() = clips.getOrElse(activeClipIndex) { clips.first() }
    var currentFrame by mutableIntStateOf(0); private set
    var isPlaying by mutableStateOf(false); private set
    var loopPlayback by mutableStateOf(true)
    var sceneVersion by mutableIntStateOf(0); private set
    private var geometryEpoch = 1
    private val geometryVersions = HashMap<String, Int>()

    // ------------------------------------------------------------- tools & viewport
    var editorMode by mutableStateOf(EditorMode.OBJECT)
    var activeTool by mutableStateOf(ActiveTool.SELECT)
    var shadingMode by mutableStateOf(ShadingMode.MATERIAL_PREVIEW)
    var viewPreset by mutableStateOf(ViewPreset.PERSPECTIVE)
    var renderQuality by mutableStateOf(RenderQuality.HIGH)
    var showGrid by mutableStateOf(true)
    var showGizmo by mutableStateOf(true)
    var showStats by mutableStateOf(false)
    var snapToGrid by mutableStateOf(false)
    var gridSnapStep by mutableStateOf(0.5f)
    var cameraViewActive by mutableStateOf(false)
    var orbitTarget by mutableStateOf(Vec3(0f, 0.8f, 0f))
    var orbitYawDeg by mutableStateOf(35f)
    var orbitPitchDeg by mutableStateOf(28f)
    var orbitDistance by mutableStateOf(8.5f)
    var orbitFovDeg by mutableStateOf(50f)

    // edit mode face selection (active object only)
    var selectedFaces by mutableStateOf(setOf<Int>()); private set

    // ------------------------------------------------------------- rigging
    var skeleton by mutableStateOf<Skeleton?>(null); private set
    var skinBinding by mutableStateOf<SkinBinding?>(null); private set
    private var bindPositions: FloatArray? = null
    var ikTarget by mutableStateOf(Vec3(-0.5f, 1.4f, -0.3f))

    // ------------------------------------------------------------- particles
    data class EmitterInstance(val id: String, val preset: nexus.core.particles.ParticlePreset, val position: Vec3, val system: nexus.core.particles.ParticleSystem, var maxParticles: Int = 300)
    var emitters by mutableStateOf(listOf<EmitterInstance>()); private set

    // ------------------------------------------------------------- physics
    data class PhysicsBody(val objectId: String, var mass: Float = 1f, var restitution: Float = 0.5f, var friction: Float = 0.4f)
    var physicsEnabled by mutableStateOf(false)
    val physicsBodies = mutableStateMapOf<String, PhysicsBody>()

    // ------------------------------------------------------------- selection
    var selectedIds by mutableStateOf(setOf<String>()); private set
    val activeObject: SceneObject? get() = selectedIds.firstOrNull()?.let { scene.findObject(it) }

    // ------------------------------------------------------------- undo/redo
    private val undoStack = ArrayDeque<Pair<Scene, List<AnimationClip>>>()
    private val redoStack = ArrayDeque<Pair<Scene, List<AnimationClip>>>()
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    fun pushUndo() {
        undoStack.addLast(scene.deepCopy() to clips.map { it.clone() })
        if (undoStack.size > 50) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.addLast(scene.deepCopy() to clips.map { it.clone() })
        val (s, c) = undoStack.removeLast()
        scene = s; clips = c
        geometryRebuildAll()
        sceneVersionBump()
        unsavedChanges = true
        selectedIds = selectedIds.filter { id -> s.findObject(id) != null }.toSet()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.addLast(scene.deepCopy() to clips.map { it.clone() })
        val (s, c) = redoStack.removeLast()
        scene = s; clips = c
        geometryRebuildAll()
        sceneVersionBump()
        unsavedChanges = true
        selectedIds = selectedIds.filter { id -> s.findObject(id) != null }.toSet()
    }

    // ------------------------------------------------------------- mutation helpers

    fun sceneVersionBump() { sceneVersion++ }

    fun geometryRebuildAll() {
        geometryEpoch++
        for (o in scene.objects) geometryVersions[o.id] = geometryEpoch
    }

    private fun geometryTouch(id: String) { geometryVersions[id] = ++geometryEpoch }

    /** Marks the scene dirty and rebuilds viewport state on next push. */
    fun markDirty(touchGeometryFor: Set<String> = emptySet()) {
        touchGeometryFor.forEach(::geometryTouch)
        unsavedChanges = true
        sceneVersionBump()
    }

    fun geometryVersionFor(id: String): Int = geometryVersions[id] ?: run { geometryVersions[id] = ++geometryEpoch; geometryVersions[id]!! }

    // ------------------------------------------------------------- project lifecycle

    fun newProject(name: String) {
        projectId = null
        projectName = name.ifBlank { "Untitled" }
        scene = Engine.newScene(projectName)
        clips = listOf(AnimationClip("Action")).also { applyDefaultFps() }
        activeClipIndex = 0
        currentFrame = 0
        selectedIds = emptySet()
        selectedFaces = emptySet()
        undoStack.clear(); redoStack.clear()
        geometryRebuildAll()
        unsavedChanges = false
        emitters = emptyList()
        physicsBodies.clear()
        skeleton = null; skinBinding = null
        sceneVersionBump()
    }

    private fun applyDefaultFps() {
        viewModelScope.launch {
            val fps = settingsRepo.settings.first().defaultFps
            clips.forEach { it.fps = fps }
        }
    }

    fun openProject(id: String, recoverAutosave: Boolean = false) {
        viewModelScope.launch {
            isLoading = true
            val loaded = repo.loadProject(id, useAutosaveIfNewer = recoverAutosave)
            if (loaded == null) {
                statusMessage = "Could not open project (file missing or corrupt)"
                isLoading = false
                return@launch
            }
            projectId = loaded.id
            projectName = loaded.scene.name
            scene = loaded.scene
            clips = loaded.clips.ifEmpty { listOf(AnimationClip("Action")) }
            activeClipIndex = 0
            currentFrame = 0
            selectedIds = emptySet()
            selectedFaces = emptySet()
            undoStack.clear(); redoStack.clear()
            geometryRebuildAll()
            unsavedChanges = false
            sceneVersionBump()
            isLoading = false
            if (recoverAutosave) statusMessage = "Autosave recovered"
        }
    }

    /** Call from the editor screen after it appears: surfaces the recovery prompt if a newer autosave exists. */
    fun checkRecovery() {
        val id = projectId ?: return
        val auto = repo.autosaveFile(id)
        viewModelScope.launch {
            val meta = withContext(Dispatchers.IO) { auto.exists() to auto.lastModified() }
            // Note: project file timestamp check is done inside repo.loadProject for the actual open path.
            if (meta.first) {
                // If autosave is newer than the last explicit save, offer recovery
                val explicitFile = com.nexus.studio.data.ProjectFiles.projectFile(getApplication(), id)
                if (auto.lastModified() > explicitFile.lastModified()) {
                    showRecoveryPrompt = "Unsaved changes found" to id
                } else {
                    repo.discardAutosave(id)
                }
            }
        }
    }

    fun acceptRecovery() {
        val (_, id) = showRecoveryPrompt ?: return
        showRecoveryPrompt = null
        openProject(id, recoverAutosave = true)
    }

    fun declineRecovery() {
        val (_, id) = showRecoveryPrompt ?: return
        showRecoveryPrompt = null
        viewModelScope.launch { repo.discardAutosave(id) }
    }

    fun saveProject(onDone: (() -> Unit)? = null) {
        val id = projectId
        viewModelScope.launch {
            val targetId = id ?: java.util.UUID.randomUUID().toString().also { projectId = it }
            isBusy = true
            repo.saveProject(targetId, projectName, scene, clips, thumbnail = null)
            repo.discardAutosave(targetId)
            unsavedChanges = false
            isBusy = false
            statusMessage = "Project saved"
            onDone?.invoke()
        }
    }

    fun saveProjectAs(newName: String, onDone: ((String) -> Unit)? = null) {
        viewModelScope.launch {
            val newId = java.util.UUID.randomUUID().toString()
            val previousId = projectId
            projectId = newId
            projectName = newName.ifBlank { projectName }
            scene.name = projectName
            isBusy = true
            repo.saveProject(newId, projectName, scene, clips, thumbnail = null)
            isBusy = false
            unsavedChanges = false
            statusMessage = "Saved as \"$projectName\""
            onDone?.invoke(newId)
        }
    }

    fun autosaveNow() {
        if (!unsavedChanges) return
        val id = projectId ?: return
        viewModelScope.launch { repo.autosave(id, scene, clips) }
    }

    // ------------------------------------------------------------- scene construction ops

    // ---------------------------------------------------------------- picking (viewport tap / raycast)

    /** Camera basis for unprojection, matching the GL renderer's orbit math exactly. */
    private fun cameraBasis(): Triple<Vec3, Vec3, Vec3> {
        val (eye, forward) = cameraEyeForward()
        val right = forward.cross(Vec3.UP).let { if (it.length() < 1e-5f) Vec3(1f, 0f, 0f) else it.normalized() }
        val up = right.cross(forward).normalized()
        return Triple(eye, right, up)
    }

    private fun cameraEyeForward(): Pair<Vec3, Vec3> {
        if (!cameraViewActive) {
            val yaw = Math.toRadians(orbitYawDeg.toDouble())
            val pitch = Math.toRadians(orbitPitchDeg.toDouble())
            val dist = orbitDistance.toDouble()
            val eye = orbitTarget + Vec3(
                (dist * cos(pitch) * sin(yaw)).toFloat(),
                (dist * sin(pitch)).toFloat(),
                (dist * cos(pitch) * cos(yaw)).toFloat()
            )
            return eye to (orbitTarget - eye).normalized()
        }
        val camObj = scene.objects.firstOrNull { it.id == scene.activeCameraId }
            ?: return cameraEyeForwardOrbitFallback()
        val m = scene.worldMatrix(camObj)
        val pos = Vec3(m[3, 0], m[3, 1], m[3, 2])
        val fwd = Vec3(-m[2, 0], -m[2, 1], -m[2, 2]).normalized()
        return pos to fwd
    }

    private fun cameraEyeForwardOrbitFallback(): Pair<Vec3, Vec3> {
        val yaw = Math.toRadians(orbitYawDeg.toDouble())
        val pitch = Math.toRadians(orbitPitchDeg.toDouble())
        val dist = orbitDistance.toDouble()
        val eye = orbitTarget + Vec3(
            (dist * cos(pitch) * sin(yaw)).toFloat(),
            (dist * sin(pitch)).toFloat(),
            (dist * cos(pitch) * cos(yaw)).toFloat()
        )
        return eye to (orbitTarget - eye).normalized()
    }

    /** World-space ray through a normalized device coordinate (x,y in [-1,1], y up). */
    fun screenRay(ndcX: Float, ndcY: Float, aspect: Float): nexus.core.math.Ray {
        val fov = if (cameraViewActive) {
            scene.objects.firstOrNull { it.id == scene.activeCameraId }?.camera?.fovDeg ?: 50f
        } else orbitFovDeg
        val tanHalf = kotlin.math.tan(Math.toRadians(fov.toDouble()) / 2.0).toFloat()
        val (eye, right, up) = cameraBasis()
        val forward = cameraEyeForward().second
        val dir = (forward + right * (ndcX * tanHalf * aspect) + up * (ndcY * tanHalf)).normalized()
        return nexus.core.math.Ray(eye, dir)
    }

    /** World-space AABB of an object (mesh transformed to world; non-meshes get a 1m box). */
    private fun worldAabb(obj: SceneObject): nexus.core.math.BoundingBox {
        val world = scene.worldMatrix(obj)
        val local = obj.mesh?.bounds() ?: nexus.core.math.BoundingBox(Vec3(-0.5f, -0.5f, -0.5f), Vec3(0.5f, 0.5f, 0.5f))
        val corners = listOf(
            Vec3(local.min.x, local.min.y, local.min.z), Vec3(local.max.x, local.min.y, local.min.z),
            Vec3(local.min.x, local.max.y, local.min.z), Vec3(local.min.x, local.min.y, local.max.z),
            Vec3(local.max.x, local.max.y, local.min.z), Vec3(local.max.x, local.min.y, local.max.z),
            Vec3(local.min.x, local.max.y, local.max.z), Vec3(local.max.x, local.max.y, local.max.z)
        ).map { world.transformPoint(it) }
        return nexus.core.math.BoundingBox(
            Vec3(corners.minOf { it.x }, corners.minOf { it.y }, corners.minOf { it.z }),
            Vec3(corners.maxOf { it.x }, corners.maxOf { it.y }, corners.maxOf { it.z })
        )
    }

    /** Nearest visible mesh under the ray, or null. */
    fun pickObjectAt(ndcX: Float, ndcY: Float, aspect: Float): String? {
        val ray = screenRay(ndcX, ndcY, aspect)
        var best: Pair<String, Float>? = null
        for (obj in scene.objects) {
            if (obj.type != SceneNodeType.MESH || obj.mesh == null || obj.locked || !obj.visible) continue
            // quick AABB reject (world box)
            val t = nexus.core.math.rayAABB(ray, worldAabb(obj)) ?: continue
            // precise: ray vs triangles in world space
            val world = scene.worldMatrix(obj)
            val tris = obj.mesh!!.triangulatedIndices()
            val pos = obj.mesh!!.positionsArray()
            var hit: Float? = null
            var i = 0
            while (i < tris.size) {
                val a = (tris[i] * 3); val b = (tris[i + 1] * 3); val c = (tris[i + 2] * 3)
                val v0 = world.transformPoint(Vec3(pos[a], pos[a + 1], pos[a + 2]))
                val v1 = world.transformPoint(Vec3(pos[b], pos[b + 1], pos[b + 2]))
                val v2 = world.transformPoint(Vec3(pos[c], pos[c + 1], pos[c + 2]))
                val tt = nexus.core.math.rayTriangle(ray, v0, v1, v2)
                if (tt != null && (hit == null || tt < hit!!)) hit = tt
                i += 3
            }
            val dist = hit ?: t
            if (best == null || dist < best!!.second) best = obj.id to dist
        }
        return best?.first
    }

    /** World-space point on the active mesh's surface under the ray (sculpt strokes), or null. */
    fun pickSurfacePoint(ndcX: Float, ndcY: Float, aspect: Float): Vec3? {
        val obj = activeMeshObject() ?: return null
        val ray = screenRay(ndcX, ndcY, aspect)
        val mesh = obj.mesh!!
        val world = scene.worldMatrix(obj)
        val pos = mesh.positionsArray()
        var best: Vec3? = null
        var bestT = Float.MAX_VALUE
        val tris = mesh.triangulatedIndices()
        var i = 0
        while (i < tris.size) {
            val a = tris[i] * 3; val b = tris[i + 1] * 3; val c = tris[i + 2] * 3
            val v0 = world.transformPoint(Vec3(pos[a], pos[a + 1], pos[a + 2]))
            val v1 = world.transformPoint(Vec3(pos[b], pos[b + 1], pos[b + 2]))
            val v2 = world.transformPoint(Vec3(pos[c], pos[c + 1], pos[c + 2]))
            val t = nexus.core.math.rayTriangle(ray, v0, v1, v2)
            if (t != null && t < bestT) { bestT = t; best = ray.pointAt(t) }
            i += 3
        }
        return best
    }

    /** View forward direction of the current camera (for sculpt stroke direction). */
    fun viewForward(): Vec3 = cameraEyeForward().second

    /** Face index of the active mesh under the ray (Edit mode tap), or null. */
    fun pickFaceAt(ndcX: Float, ndcY: Float, aspect: Float): Int? {
        val obj = activeMeshObject() ?: return null
        val ray = screenRay(ndcX, ndcY, aspect)
        val mesh = obj.mesh!!
        val world = scene.worldMatrix(obj)
        val pos = mesh.positionsArray()
        var bestFace: Int? = null
        var bestT = Float.MAX_VALUE
        var tri = 0
        for (fi in mesh.faces.indices) {
            val f = mesh.faces[fi]
            for (k in 1 until f.size - 1) {
                val a = f[0] * 3; val b = f[k] * 3; val c = f[k + 1] * 3
                val v0 = world.transformPoint(Vec3(pos[a], pos[a + 1], pos[a + 2]))
                val v1 = world.transformPoint(Vec3(pos[b], pos[b + 1], pos[b + 2]))
                val v2 = world.transformPoint(Vec3(pos[c], pos[c + 1], pos[c + 2]))
                val t = nexus.core.math.rayTriangle(ray, v0, v1, v2)
                if (t != null && t < bestT) { bestT = t; bestFace = fi }
                tri += 3
            }
        }
        return bestFace
    }

    var multiSelect by androidx.compose.runtime.mutableStateOf(false)

    /** Additive-aware tap selection used by the viewport. */
    fun handleViewportTap(ndcX: Float, ndcY: Float, aspect: Float) {
        if (editorMode == EditorMode.EDIT) {
            val face = pickFaceAt(ndcX, ndcY, aspect)
            if (face != null) toggleFaceAt(face)
            return
        }
        val id = pickObjectAt(ndcX, ndcY, aspect)
        if (id == null) {
            if (!multiSelect) clearSelection()
            return
        }
        select(id, additive = multiSelect)
    }

    /** Import .obj / .ply / .stl bytes, chosen by file extension. */
    fun importMeshBytes(bytes: ByteArray, fileName: String) {
        val lower = fileName.lowercase()
        viewModelScope.launch {
            try {
                val mesh = withContext(Dispatchers.Default) {
                    val input = java.io.ByteArrayInputStream(bytes)
                    when {
                        lower.endsWith(".obj") -> nexus.core.io.ObjIO.read(input)
                        lower.endsWith(".ply") -> nexus.core.io.PlyIO.readAscii(input)
                        lower.endsWith(".stl") -> nexus.core.io.StlIO.readBinary(input)
                        else -> throw IllegalArgumentException("Unsupported format (use .obj, .ply, .stl)")
                    }
                }
                pushUndo()
                val obj = SceneObject(name = fileName.substringBeforeLast('.'), type = SceneNodeType.MESH, mesh = mesh)
                val mat = scene.materials.firstOrNull()
                obj.materialSlots.add(mat?.id ?: nexus.core.material.Material.defaultPlastic().also { scene.materials.add(it) }.id)
                scene.addObject(obj)
                selectedIds = setOf(obj.id)
                markDirty(setOf(obj.id))
                statusMessage = "Imported ${mesh.vertexCount} verts, ${mesh.faceCount} faces"
            } catch (e: Exception) {
                statusMessage = "Import failed: ${e.message}"
            }
        }
    }

    fun addPrimitive(name: String) {
        pushUndo()
        val obj = Engine.addPrimitive(scene, name)
        obj.transform.position = Vec3(0f, obj.mesh?.bounds()?.extents?.y ?: 1f, 0f)
        selectedIds = setOf(obj.id)
        markDirty(setOf(obj.id))
        statusMessage = "Added $name"
    }

    fun spawnAsset(assetId: String) {
        val asset = nexus.core.assets.AssetLibrary.byId(assetId) ?: return
        pushUndo()
        val mesh = asset.factory()
        val obj = SceneObject(name = asset.name, type = SceneNodeType.MESH, mesh = mesh)
        val mat = scene.materials.firstOrNull()
        obj.materialSlots.add(mat?.id ?: Material.defaultPlastic().also { scene.materials.add(it) }.id)
        scene.addObject(obj)
        selectedIds = setOf(obj.id)
        markDirty(setOf(obj.id))
        statusMessage = "Spawned ${asset.name}"
    }

    fun addLight(type: nexus.core.lighting.LightType) {
        pushUndo()
        val light = when (type) {
            nexus.core.lighting.LightType.DIRECTIONAL -> LightData.sun()
            nexus.core.lighting.LightType.POINT -> LightData.point()
            nexus.core.lighting.LightType.SPOT -> LightData.spot()
            nexus.core.lighting.LightType.AMBIENT -> LightData.ambient()
        }
        val obj = SceneObject(name = type.name.lowercase().replaceFirstChar { it.uppercase() } + " Light", type = SceneNodeType.LIGHT, light = light)
        obj.transform.position = Vec3(3f, 5f, 3f)
        obj.transform.rotationDeg = Vec3(-50f, 30f, 0f)
        scene.addObject(obj)
        selectedIds = setOf(obj.id)
        markDirty(setOf(obj.id))
    }

    fun addCamera() {
        pushUndo()
        val cam = SceneObject(name = "Camera ${scene.objects.count { it.type == SceneNodeType.CAMERA } + 1}", type = SceneNodeType.CAMERA, camera = CameraData())
        cam.transform.position = Vec3(5f, 4f, 7f)
        cam.transform.rotationDeg = Vec3(-22f, 32f, 0f)
        scene.addObject(cam)
        selectedIds = setOf(cam.id)
        scene.activeCameraId = cam.id
        markDirty()
        statusMessage = "Added camera"
    }

    fun deleteSelection() {
        if (selectedIds.isEmpty()) return
        pushUndo()
        for (id in selectedIds) scene.removeObject(id)
        emitters = emitters.filter { it.id !in selectedIds }
        selectedIds = emptySet()
        selectedFaces = emptySet()
        markDirty()
    }

    fun duplicateSelection() {
        if (selectedIds.isEmpty()) return
        pushUndo()
        val newIds = mutableSetOf<String>()
        for (id in selectedIds) {
            val src = scene.findObject(id) ?: continue
            val copy = src.clone()
            copy.name = src.name + " copy"
            copy.transform.position = src.transform.position + Vec3(1f, 0f, 1f)
            scene.addObject(copy)
            newIds.add(copy.id)
        }
        selectedIds = newIds
        markDirty(newIds)
    }

    fun toggleVisibility(id: String) {
        val obj = scene.findObject(id) ?: return
        pushUndo()
        obj.visible = !obj.visible
        markDirty()
    }

    fun toggleLock(id: String) {
        val obj = scene.findObject(id) ?: return
        obj.locked = !obj.locked
        markDirty()
    }

    fun renameObject(id: String, name: String) {
        val obj = scene.findObject(id) ?: return
        obj.name = name
        markDirty()
    }

    fun select(id: String?, additive: Boolean) {
        selectedIds = if (id == null) emptySet()
        else if (additive) {
            if (id in selectedIds) selectedIds - id else selectedIds + id
        } else setOf(id)
        selectedFaces = emptySet()
    }

    fun selectAll() {
        selectedIds = scene.objects.filter { !it.locked }.map { it.id }.toSet()
        selectedFaces = emptySet()
    }

    fun clearSelection() { selectedIds = emptySet(); selectedFaces = emptySet() }

    // ------------------------------------------------------------- transform ops

    fun transformSelection(deltaPosition: Vec3? = null, deltaRotationDeg: Vec3? = null, factorScale: Vec3? = null) {
        for (id in selectedIds) {
            val obj = scene.findObject(id) ?: continue
            if (obj.locked) continue
            if (deltaPosition != null) obj.transform.position = obj.transform.position + deltaPosition
            if (deltaRotationDeg != null) obj.transform.rotationDeg = obj.transform.rotationDeg + deltaRotationDeg
            if (factorScale != null) obj.transform.scale = Vec3(
                (obj.transform.scale.x * factorScale.x).coerceIn(0.01f, 100f),
                (obj.transform.scale.y * factorScale.y).coerceIn(0.01f, 100f),
                (obj.transform.scale.z * factorScale.z).coerceIn(0.01f, 100f)
            )
        }
        if (snapToGrid) snapSelectionToGrid()
        markDirty()
    }

    fun setTransformNumeric(id: String, position: Vec3?, rotationDeg: Vec3?, scale: Vec3?) {
        val obj = scene.findObject(id) ?: return
        pushUndo()
        if (position != null) obj.transform.position = position
        if (rotationDeg != null) obj.transform.rotationDeg = rotationDeg
        if (scale != null) obj.transform.scale = Vec3(scale.x.coerceAtLeast(0.01f), scale.y.coerceAtLeast(0.01f), scale.z.coerceAtLeast(0.01f))
        markDirty()
    }

    fun snapSelectionToGrid() {
        val step = gridSnapStep.coerceAtLeast(0.01f)
        for (id in selectedIds) {
            val obj = scene.findObject(id) ?: continue
            val p = obj.transform.position
            obj.transform.position = Vec3(
                (kotlin.math.round(p.x / step) * step),
                (kotlin.math.round(p.y / step) * step),
                (kotlin.math.round(p.z / step) * step)
            )
        }
        markDirty()
    }

    // ------------------------------------------------------------- camera ops

    fun applyViewPreset(preset: ViewPreset) {
        viewPreset = preset
        cameraViewActive = false
        when (preset) {
            ViewPreset.PERSPECTIVE -> { orbitYawDeg = 35f; orbitPitchDeg = 28f; orbitDistance = 8.5f; orbitFovDeg = 50f }
            ViewPreset.FRONT -> { orbitYawDeg = 0f; orbitPitchDeg = 0f }
            ViewPreset.BACK -> { orbitYawDeg = 180f; orbitPitchDeg = 0f }
            ViewPreset.RIGHT -> { orbitYawDeg = -90f; orbitPitchDeg = 0f }
            ViewPreset.LEFT -> { orbitYawDeg = 90f; orbitPitchDeg = 0f }
            ViewPreset.TOP -> { orbitYawDeg = 0f; orbitPitchDeg = 89f }
            ViewPreset.BOTTOM -> { orbitYawDeg = 0f; orbitPitchDeg = -89f }
        }
        sceneVersionBump()
    }

    fun toggleCameraView() { cameraViewActive = !cameraViewActive; sceneVersionBump() }

    fun frameAll() {
        val bb = scene.meshObjects().map { it.mesh!!.bounds() }.reduceOrNull { a, b -> a + b }
            ?: return
        orbitTarget = bb.center
        orbitDistance = (bb.extents.length() * 2.2f + 2f).coerceAtLeast(3f)
        sceneVersionBump()
    }

    fun focusSelected() {
        val obj = activeObject ?: return
        orbitTarget = obj.transform.position + (obj.mesh?.bounds()?.center ?: Vec3.ZERO)
        orbitDistance = ((obj.mesh?.bounds()?.extents?.length() ?: 1f) * 3f + 1f).coerceAtLeast(1.5f)
        sceneVersionBump()
    }

    // ---------------------------------------------------------------- mesh edit ops

    private fun activeMeshObject(): SceneObject? {
        val obj = activeObject
        return if (obj?.type == SceneNodeType.MESH && obj.mesh != null) obj else null
    }

    fun toggleFaceAt(faceIndex: Int) {
        selectedFaces = if (faceIndex in selectedFaces) selectedFaces - faceIndex else selectedFaces + faceIndex
    }

    fun selectAllFaces() {
        val obj = activeMeshObject() ?: return
        selectedFaces = obj.mesh!!.faces.indices.toSet()
    }

    fun clearFaceSelection() { selectedFaces = emptySet() }

    private fun targetFaces(obj: SceneObject): Set<Int> =
        if (selectedFaces.isNotEmpty()) selectedFaces.filter { it < obj.mesh!!.faceCount }.toSet()
        else emptySet()

    fun extrudeSelectedFaces(distance: Float = 0.35f) {
        val obj = activeMeshObject() ?: return
        val faces = targetFaces(obj)
        if (faces.isEmpty()) { statusMessage = "Select faces first (tap the mesh in Edit mode)"; return }
        pushUndo()
        MeshOps.extrude(obj.mesh!!, faces, distance)
        // selection now refers to moved faces (indices unchanged)
        markDirty(setOf(obj.id))
        statusMessage = "Extruded ${faces.size} face(s)"
    }

    fun insetSelectedFaces(amount: Float = 0.15f) {
        val obj = activeMeshObject() ?: return
        val faces = targetFaces(obj)
        if (faces.isEmpty()) { statusMessage = "Select faces first"; return }
        pushUndo()
        MeshOps.inset(obj.mesh!!, faces, amount)
        markDirty(setOf(obj.id))
        statusMessage = "Inset applied"
    }

    fun bevelSelectedFaces(width: Float = 0.15f) {
        val obj = activeMeshObject() ?: return
        val faces = targetFaces(obj)
        if (faces.isEmpty()) { statusMessage = "Select faces first"; return }
        pushUndo()
        MeshOps.bevelFaces(obj.mesh!!, faces, width)
        markDirty(setOf(obj.id))
        statusMessage = "Bevel applied"
    }

    fun subdivideSelectedFaces() {
        val obj = activeMeshObject() ?: return
        val faces = targetFaces(obj)
        pushUndo()
        MeshOps.subdivide(obj.mesh!!, if (faces.isEmpty()) null else faces)
        selectedFaces = emptySet()
        markDirty(setOf(obj.id))
        statusMessage = "Subdivided"
    }

    fun deleteSelectedFaces() {
        val obj = activeMeshObject() ?: return
        val faces = targetFaces(obj)
        if (faces.isEmpty()) { statusMessage = "Select faces first"; return }
        pushUndo()
        MeshOps.deleteFaces(obj.mesh!!, faces)
        selectedFaces = emptySet()
        markDirty(setOf(obj.id))
        statusMessage = "Deleted ${faces.size} face(s)"
    }

    fun mergeVerticesByDistance() {
        val obj = activeMeshObject() ?: return
        pushUndo()
        val removed = MeshOps.mergeByDistance(obj.mesh!!, 0.001f)
        markDirty(setOf(obj.id))
        statusMessage = if (removed > 0) "Merged $removed vertices" else "No vertices to merge"
    }

    fun mirrorSelectedMesh(axis: Int) {
        val obj = activeMeshObject() ?: return
        pushUndo()
        MeshOps.mirrorJoin(obj.mesh!!, axis)
        markDirty(setOf(obj.id))
        statusMessage = "Mirrored across ${"XYZ"[axis]} axis"
    }

    fun separateActiveMesh() {
        val obj = activeMeshObject() ?: return
        pushUndo()
        val parts = MeshOps.separate(obj.mesh!!)
        if (parts.size <= 1) { statusMessage = "Mesh is a single shell"; return }
        // first shell replaces original, the rest become new objects
        obj.mesh = parts[0]
        for (i in 1 until parts.size) {
            val sub = SceneObject(name = "${obj.name}.${i}", type = SceneNodeType.MESH, mesh = parts[i])
            sub.transform = obj.transform.clone()
            sub.materialSlots.addAll(obj.materialSlots)
            scene.addObject(sub)
        }
        markDirty(setOf(obj.id))
        statusMessage = "Separated into ${parts.size} objects"
    }

    fun joinSelectedMeshes() {
        val meshes = selectedIds.mapNotNull { scene.findObject(it) }.filter { it.type == SceneNodeType.MESH && it.mesh != null }
        if (meshes.size < 2) { statusMessage = "Select 2+ mesh objects to join"; return }
        pushUndo()
        var acc = meshes[0].mesh!!.clone()
        for (i in 1 until meshes.size) acc = MeshOps.join(acc, meshes[i].mesh!!)
        val target = meshes[0]
        target.mesh = acc
        for (i in 1 until meshes.size) scene.removeObject(meshes[i].id)
        selectedIds = setOf(target.id)
        markDirty(setOf(target.id))
        statusMessage = "Joined ${meshes.size} meshes"
    }

    fun duplicateMeshGeometry() {
        val obj = activeMeshObject() ?: return
        pushUndo()
        obj.mesh = obj.mesh!!.clone()
        markDirty(setOf(obj.id))
        statusMessage = "Duplicated mesh data"
    }

    // ---------------------------------------------------------------- sculpting

    var sculptBrush by mutableStateOf(nexus.core.sculpt.Brush.DRAW)
    var sculptRadius by mutableStateOf(0.6f)
    var sculptStrength by mutableStateOf(0.5f)
    var sculptInvert by mutableStateOf(false)
    var sculptSymmetryX by mutableStateOf(false)

    /** Apply one brush stamp at a world-space hit point (called continuously during a stroke). */
    fun sculptAt(hitWorld: Vec3, viewForward: Vec3, isStrokeStart: Boolean) {
        val obj = activeMeshObject() ?: return
        val mesh = obj.mesh!!
        if (isStrokeStart) pushUndo()
        val sample = nexus.core.sculpt.StrokeSample(
            center = hitWorld,
            direction = viewForward.normalized(),
            radius = sculptRadius,
            strength = sculptStrength / 12f,     // per-stamp amount (many stamps per stroke)
            invert = sculptInvert
        )
        // transform into object local space
        val world = scene.worldMatrix(obj)
        val inv = world.invert()
        val lp = inv.transformPoint(hitWorld)
        val ld = inv.transformDirection(viewForward).normalized()
        nexus.core.sculpt.Sculptor.apply(mesh, sculptBrush, sample.copy(center = lp, direction = ld))
        if (sculptSymmetryX) {
            val lpSym = Vec3(-lp.x, lp.y, lp.z)
            nexus.core.sculpt.Sculptor.apply(mesh, sculptBrush, sample.copy(center = lpSym, direction = Vec3(-ld.x, ld.y, ld.z)))
        }
        markDirty(setOf(obj.id))
    }

    fun clearSculptMask() {
        val obj = activeMeshObject() ?: return
        pushUndo()
        nexus.core.sculpt.Sculptor.clearMask(obj.mesh!!)
        markDirty(setOf(obj.id))
        statusMessage = "Mask cleared"
    }

    // ---------------------------------------------------------------- materials

    fun assignMaterial(objectId: String, materialId: String) {
        val obj = scene.findObject(objectId) ?: return
        pushUndo()
        if (objectId in selectedIds && obj.materialSlots.isNotEmpty()) {
            // replace slot 0 (faces with material index 0) — per-face indices preserved
            obj.materialSlots[0] = materialId
        } else {
            obj.materialSlots.clear(); obj.materialSlots.add(materialId)
        }
        markDirty()
    }

    fun createMaterialFromPreset(presetName: String): Material {
        val preset = Material.PRESETS.firstOrNull { it.name == presetName } ?: Material.defaultPlastic()
        val copy = preset.clone()
        scene.materials.add(copy)
        markDirty()
        return copy
    }

    fun updateMaterial(materialId: String, mutate: (Material) -> Unit) {
        val mat = scene.findMaterial(materialId) ?: return
        mutate(mat)
        markDirty()
    }

    // ---------------------------------------------------------------- animation

    fun setFrame(frame: Int) {
        currentFrame = frame.coerceIn(activeClip.frameStart, activeClip.frameEnd)
        AnimationPlayer.apply(scene, activeClip, currentFrame.toDouble())
        sceneVersionBump()
    }

    fun stepFrame(delta: Int) = setFrame(currentFrame + delta)

    fun togglePlayback() { isPlaying = !isPlaying }

    fun playbackTick() {
        val c = activeClip
        var next = currentFrame + 1
        if (next > c.frameEnd) next = if (loopPlayback) c.frameStart else { isPlaying = false; c.frameEnd }
        setFrame(next)
    }

    fun addKeyframeToSelection(props: List<AnimatedProperty> = listOf(AnimatedProperty.LOCATION, AnimatedProperty.ROTATION, AnimatedProperty.SCALE)) {
        if (selectedIds.isEmpty()) { statusMessage = "Select an object first"; return }
        pushUndo()
        for (id in selectedIds) {
            AnimationPlayer.keyframe(scene, activeClip, id, currentFrame.toDouble(), props)
        }
        markDirty()
        statusMessage = "Inserted keyframe(s) at frame $currentFrame"
    }

    fun removeKeyframeAtCurrent() {
        val clip = activeClip
        val frame = currentFrame.toDouble()
        var removed = 0
        pushUndo()
        for (id in selectedIds) {
            for (curve in clip.curves.filter { it.path.startsWith("$id.") }) {
                val before = curve.keys.size
                curve.keys.removeAll { kotlin.math.abs(it.frame - frame) < 0.5 }
                removed += before - curve.keys.size
            }
        }
        clip.curves.removeAll { it.keys.isEmpty() }
        markDirty()
        statusMessage = if (removed > 0) "Removed $removed channel keys" else "No keys at frame $currentFrame"
    }

    fun selectKeysAtCurrent(): List<Pair<String, String>> {
        // (objectId, propertyPath) pairs that have keys exactly at currentFrame
        val out = mutableListOf<Pair<String, String>>()
        for (curve in activeClip.curves) {
            if (curve.keys.any { kotlin.math.abs(it.frame - currentFrame) < 0.5 }) {
                val dot = curve.path.indexOf('.')
                out.add(curve.path.substring(0, dot) to curve.path.substring(dot + 1))
            }
        }
        return out
    }

    fun addClip(name: String = "Action ${clips.size + 1}") {
        pushUndo()
        clips = clips + AnimationClip(name)
        activeClipIndex = clips.lastIndex
        sceneVersionBump()
    }

    fun setClipRange(start: Int, end: Int) {
        pushUndo()
        activeClip.frameStart = start.coerceAtLeast(0)
        activeClip.frameEnd = end.coerceIn(activeClip.frameStart + 1, 10000)
        scene.frameStart = activeClip.frameStart; scene.frameEnd = activeClip.frameEnd
        sceneVersionBump()
    }

    fun setClipFps(fps: Int) {
        activeClip.fps = fps.coerceIn(1, 120)
        sceneVersionBump()
    }

    // ---------------------------------------------------------------- rigging

    fun addHumanoidRig() {
        pushUndo()
        skeleton = Skeleton().humanoidPreset()
        skinBinding = null
        bindPositions = null
        statusMessage = "Humanoid rig created (${skeleton!!.bones.size} bones)"
        sceneVersionBump()
    }

    fun bindSkinToActiveObject() {
        val obj = activeMeshObject() ?: run { statusMessage = "Select a mesh to bind"; return }
        val skel = skeleton ?: run { statusMessage = "Add a humanoid rig first"; return }
        pushUndo()
        // skin the current (rest) mesh; snapshot bind positions for "Reset pose"
        skinBinding = autoSkinWeights(skel, obj.mesh!!)
        bindPositions = obj.mesh!!.positionsArray()
        statusMessage = "Auto-skinned ${obj.mesh!!.vertexCount} vertices (distance-based)"
        sceneVersionBump()
    }

    fun applyPoseToActiveObject() {
        val obj = activeMeshObject() ?: return
        val skel = skeleton ?: return
        val binding = skinBinding ?: run { statusMessage = "Bind skin first"; return }
        pushUndo()
        val out = FloatArray(obj.mesh!!.positions.size)
        skinPositions(skel, binding, obj.mesh!!, out)
        for (i in out.indices) obj.mesh!!.positions[i] = out[i]
        bindPositions = obj.mesh!!.positionsArray()
        obj.mesh!!.computeNormals()
        markDirty(setOf(obj.id))
        statusMessage = "Pose baked into mesh"
    }

    fun resetPose() {
        val obj = activeMeshObject() ?: return
        val skel = skeleton ?: return
        pushUndo()
        skel.resetPose()
        // rebind to bind snapshot: recompute rest positions from bind world matrices? Bind snapshot is pre-bake, so
        // deformation order: bind -> pose. We baked cumulatively, so reset restores bind snapshot exactly.
        bindPositions?.let { snap ->
            val mesh = obj.mesh!!
            for (i in snap.indices) mesh.positions[i] = snap[i]
            mesh.computeNormals()
        }
        markDirty(setOf(obj.id))
        statusMessage = "Pose reset"
    }

    fun setBoneRotation(boneName: String, axis: Int, degrees: Float) {
        val skel = skeleton ?: return
        val bone = skel.bones.find { it.name == boneName } ?: return
        val cur = bone.poseRotationDeg
        bone.poseRotationDeg = when (axis) {
            0 -> Vec3(degrees, cur.y, cur.z)
            1 -> Vec3(cur.x, degrees, cur.z)
            else -> Vec3(cur.x, cur.y, degrees)
        }
        sceneVersionBump()
    }

    fun boneRotation(boneName: String): Vec3 =
        skeleton?.bones?.find { it.name == boneName }?.poseRotationDeg ?: Vec3.ZERO

    fun solveArmIK(side: String) {
        val skel = skeleton ?: return
        val root = skel.bones.find { it.name == "UpperArm.$side" } ?: return
        val mid = skel.bones.find { it.name == "LowerArm.$side" } ?: return
        val end = skel.bones.find { it.name == "Hand.$side" } ?: return
        skel.solveTwoBoneIK(root.id, mid.id, end.id, ikTarget, Vec3(0f, 0f, -1f))
        sceneVersionBump()
        statusMessage = "IK solved for $side arm"
    }

    // ---------------------------------------------------------------- particles

    fun addEmitter(preset: nexus.core.particles.ParticlePreset) {
        val obj = activeObject
        val position = obj?.transform?.position ?: Vec3(0f, 1f, 0f)
        val system = nexus.core.particles.ParticleSystem.preset(preset)
        val emitter = EmitterInstance(java.util.UUID.randomUUID().toString(), preset, position, system, 300)
        emitters = emitters + emitter
        statusMessage = "Added ${preset.name.lowercase()} emitter"
        sceneVersionBump()
    }

    fun removeEmitter(id: String) { emitters = emitters.filter { it.id != id }; sceneVersionBump() }

    fun setEmitterCount(id: String, count: Int) {
        emitters = emitters.map { e ->
            if (e.id != id) return@map e
            val clamped = count.coerceIn(10, 1500)
            val base = nexus.core.particles.ParticleSystem.preset(e.preset)
            // rebuild the system with the requested capacity (arrays are sized at construction)
            val system = nexus.core.particles.ParticleSystem(
                e.preset, clamped, base.lifetime, base.initialSpeed, base.gravity,
                base.size, base.sizeEnd, base.spread, base.colorStart, base.colorEnd,
                base.direction, base.spawnRate
            )
            emitters.find { it.id == id }!!.copy(system = system, maxParticles = clamped)
        }
        sceneVersionBump()
    }

    fun updateEmitters(dt: Float) {
        if (emitters.isEmpty()) return
        for (e in emitters) e.system.update(dt, e.position)
        sceneVersionBump()
    }

    // ---------------------------------------------------------------- physics

    fun togglePhysics() { physicsEnabled = !physicsEnabled; sceneVersionBump() }

    fun togglePhysicsBody(objectId: String) {
        if (physicsBodies.containsKey(objectId)) physicsBodies.remove(objectId)
        else physicsBodies[objectId] = PhysicsBody(objectId)
        sceneVersionBump()
    }

    fun setPhysicsBody(objectId: String, mass: Float? = null, restitution: Float? = null, friction: Float? = null) {
        val body = physicsBodies[objectId] ?: return
        if (mass != null) body.mass = mass.coerceIn(0.01f, 1000f)
        if (restitution != null) body.restitution = restitution.coerceIn(0f, 1f)
        if (friction != null) body.friction = friction.coerceIn(0f, 1f)
        sceneVersionBump()
    }

    /**
     * Bake physics to animation keyframes: simulates from [fromFrame] to [toFrame] at the clip's fps
     * using a sphere proxy per body, writing LOCATION keys. Uses the verified PhysicsWorld.
     */
    fun bakePhysics(fromFrame: Int, toFrame: Int) {
        if (physicsBodies.isEmpty()) { statusMessage = "Enable physics on some objects first"; return }
        val c = activeClip
        pushUndo()
        val world = nexus.core.physics.PhysicsWorld(Vec3(0f, -9.81f, 0f))
        world.groundY = 0f
        val bodyMap = mutableMapOf<String, nexus.core.physics.RigidBody>()
        for ((id, spec) in physicsBodies) {
            val obj = scene.findObject(id) ?: continue
            val radius = (obj.mesh?.bounds()?.extents?.length() ?: 0.5f).coerceIn(0.1f, 5f) * 0.6f
            val rb = nexus.core.physics.RigidBody(
                nexus.core.physics.CollisionShape.SPHERE,
                obj.transform.position, Vec3.ZERO,
                mass = spec.mass, restitution = spec.restitution, friction = spec.friction, radius = radius
            )
            world.bodies.add(rb)
            bodyMap[id] = rb
        }
        val fps = c.fps
        val dt = 1f / fps
        for (frame in fromFrame..toFrame) {
            world.step(dt)
            for ((id, rb) in bodyMap) {
                val obj = scene.findObject(id) ?: continue
                obj.transform.position = rb.position
                AnimationPlayer.keyframe(scene, c, id, frame.toDouble(), listOf(AnimatedProperty.LOCATION))
            }
        }
        markDirty()
        statusMessage = "Baked physics frames $fromFrame–$toFrame"
    }

    // ---------------------------------------------------------------- import / export

    fun exportObj(file: File): Boolean {
        val obj = activeMeshObject() ?: run { statusMessage = "Select a mesh to export"; return false }
        return try {
            file.outputStream().use { nexus.core.io.ObjIO.write(obj.mesh!!, it, obj.name) }
            statusMessage = "Exported ${file.name}"
            true
        } catch (e: Exception) { statusMessage = "OBJ export failed: ${e.message}"; false }
    }

    fun exportStl(file: File): Boolean {
        val obj = activeMeshObject() ?: run { statusMessage = "Select a mesh"; return false }
        return try {
            file.outputStream().use { nexus.core.io.StlIO.writeBinary(obj.mesh!!, it, obj.name) }
            statusMessage = "Exported ${file.name}"
            true
        } catch (e: Exception) { statusMessage = "STL export failed: ${e.message}"; false }
    }

    fun exportPly(file: File): Boolean {
        val obj = activeMeshObject() ?: run { statusMessage = "Select a mesh"; return false }
        return try {
            file.outputStream().use { nexus.core.io.PlyIO.writeAscii(obj.mesh!!, it) }
            statusMessage = "Exported ${file.name}"
            true
        } catch (e: Exception) { statusMessage = "PLY export failed: ${e.message}"; false }
    }

    fun exportGlb(file: File): Boolean {
        val meshes = scene.meshObjects().mapIndexed { index, obj ->
            val slot = obj.materialSlots.firstOrNull()
            val matIndex = slot?.let { scene.materials.indexOfFirst { m -> m.id == it } } ?: -1
            obj.mesh!! to matIndex
        }
        if (meshes.isEmpty()) { statusMessage = "No meshes to export"; return false }
        return try {
            file.outputStream().use { nexus.core.io.GlbIO.write(meshes, scene.materials, it) }
            statusMessage = "Exported ${file.name} (${meshes.size} meshes)"
            true
        } catch (e: Exception) { statusMessage = "GLB export failed: ${e.message}"; false }
    }

    fun importObjBytes(bytes: ByteArray, name: String) {
        viewModelScope.launch {
            try {
                val mesh = withContext(Dispatchers.Default) { nexus.core.io.ObjIO.read(java.io.ByteArrayInputStream(bytes)) }
                pushUndo()
                val obj = SceneObject(name = name.removeSuffix(".obj"), type = SceneNodeType.MESH, mesh = mesh)
                val mat = scene.materials.firstOrNull()
                obj.materialSlots.add(mat?.id ?: Material.defaultPlastic().also { scene.materials.add(it) }.id)
                scene.addObject(obj)
                selectedIds = setOf(obj.id)
                markDirty(setOf(obj.id))
                statusMessage = "Imported ${mesh.vertexCount} verts, ${mesh.faceCount} faces"
            } catch (e: Exception) {
                statusMessage = "OBJ import failed: ${e.message}"
            }
        }
    }

    /** Export the current viewport to PNG/JPEG. Returns true on success. */
    suspend fun exportImage(renderer: com.nexus.studio.render.ViewportRenderer, file: File, width: Int, height: Int, jpeg: Boolean, transparent: Boolean): Boolean {
        isBusy = true
        val bitmap = withContext(Dispatchers.IO) { renderer.captureFrame(width, height, transparent) }
        val ok = if (bitmap != null) {
            try {
                if (jpeg) ImageExporter.saveJpeg(bitmap, file) else ImageExporter.savePng(bitmap, file, transparent)
                statusMessage = "Rendered ${file.name} (${width}×${height})"
                true
            } catch (e: Exception) { statusMessage = "Image save failed: ${e.message}"; false }
        } else { statusMessage = "Render failed (viewport not ready)"; false }
        isBusy = false
        return ok
    }

    /**
     * Export the active animation clip to MP4 (H.264, MediaCodec). Renders each frame through the GL renderer,
     * encodes I420, muxes to MP4. Runs on a background coroutine; updates [exportProgress] 0..1.
     */
    var exportProgress by mutableStateOf(-1f); private set   // -1 = idle

    suspend fun exportVideo(renderer: com.nexus.studio.render.ViewportRenderer, file: File, width: Int, height: Int, fps: Int, frameStart: Int, frameEnd: Int): Boolean {
        isBusy = true
        exportProgress = 0f
        val savedFrame = currentFrame
        val savedPlaying = isPlaying
        isPlaying = false
        val encoder = VideoExporter(file, width, height, fps, VideoExporter.bitrateFor(width, height, fps))
        return try {
            withContext(Dispatchers.Default) { encoder.start() }
            val clip = activeClip
            val total = (frameEnd - frameStart + 1).coerceAtMost(3600)
            for ((index, frame) in (frameStart..frameEnd).withIndex()) {
                setFrame(frame)
                val bitmap = withContext(Dispatchers.IO) { renderer.captureFrame(width, height, transparent = false) }
                    ?: throw IllegalStateException("GL capture failed at frame $frame")
                withContext(Dispatchers.Default) { encoder.encodeFrame(bitmap) }
                bitmap.recycle()
                exportProgress = (index + 1).toFloat() / total
            }
            withContext(Dispatchers.Default) { encoder.finish() }
            statusMessage = "Exported MP4 (${width}×${height}, $fps fps) to ${file.name}"
            true
        } catch (e: Exception) {
            try { encoder.finish() } catch (_: Exception) {}
            statusMessage = "Video export failed: ${e.message}"
            false
        } finally {
            setFrame(savedFrame)
            isPlaying = savedPlaying
            exportProgress = -1f
            isBusy = false
        }
    }

    // ---------------------------------------------------------------- snapshot for the GL thread

    fun buildSnapshot(): ViewportSnapshot {
        val objects = ArrayList<ObjectSnapshot>()
        for (obj in scene.objects) {
            if (obj.type != SceneNodeType.MESH) continue
            val mesh = obj.mesh ?: continue
            if (mesh.normals.size != mesh.vertexCount * 3) mesh.computeNormals()
            val normals = mesh.normals
            // wireframe index pairs from n-gon faces (dedup)
            val wire = buildWireIndices(mesh)
            objects.add(
                ObjectSnapshot(
                    id = obj.id,
                    visible = obj.visible,
                    geometryVersion = geometryVersionFor(obj.id),
                    positions = mesh.positionsArray(),
                    normals = normals.copyOf(),
                    uvs = mesh.uvsArray(),
                    triIndices = mesh.triangulatedIndices(),
                    wireIndices = wire,
                    material = materialSnapshotFor(obj),
                    model = scene.worldMatrix(obj),
                    selected = obj.id in selectedIds,
                    boundsMin = mesh.bounds().min,
                    boundsMax = mesh.bounds().max
                )
            )
        }

        val lights = ArrayList<LightSnapshot>()
        var ambient = Vec3(0.32f, 0.34f, 0.38f)
        for (obj in scene.objects) {
            if (obj.type != SceneNodeType.LIGHT || obj.light == null) continue
            val l = obj.light!!
            when (l.type) {
                nexus.core.lighting.LightType.AMBIENT -> ambient = Vec3(l.color.x * l.intensity, l.color.y * l.intensity, l.color.z * l.intensity)
                else -> {
                    val world = scene.worldMatrix(obj)
                    val pos = Vec3(world[3, 0], world[3, 1], world[3, 2])
                    // light forward = local -Z rotated by world
                    val dir = Vec3(-world[2, 0], -world[2, 1], -world[2, 2]).normalized()
                    val spotHalf = Math.toRadians((l.spotAngleDeg / 2f).toDouble())
                    val cosOuter = kotlin.math.cos(spotHalf).toFloat()
                    val cosInner = kotlin.math.cos(spotHalf * (1f - l.spotSoftness.coerceIn(0f, 0.95f))).toFloat()
                    lights.add(
                        LightSnapshot(
                            type = when (l.type) {
                                nexus.core.lighting.LightType.DIRECTIONAL -> 0
                                nexus.core.lighting.LightType.POINT -> 1
                                nexus.core.lighting.LightType.SPOT -> 2
                                else -> 1
                            },
                            color = l.color,
                            intensity = l.intensity,
                            direction = if (l.type == nexus.core.lighting.LightType.DIRECTIONAL) dir else dir,
                            position = pos,
                            range = l.range,
                            cosInner = cosInner,
                            cosOuter = cosOuter,
                            castShadows = l.castShadows
                        )
                    )
                }
            }
        }

        // camera (active scene camera) matrices
        val camObj = scene.objects.firstOrNull { it.id == scene.activeCameraId }
        val camData = camObj?.camera ?: CameraData()
        val camWorld = camObj?.let { scene.worldMatrix(it) } ?: Mat4.model(Vec3(6f, 5f, 8f), Vec3(-25f, 35f, 0f), Vec3.ONE)
        val camPos = Vec3(camWorld[3, 0], camWorld[3, 1], camWorld[3, 2])
        val camForward = Vec3(-camWorld[2, 0], -camWorld[2, 1], -camWorld[2, 2]).normalized()
        val camView = Mat4.lookAt(camPos, camPos + camForward, Vec3.UP)
        val camProj = camData.projectionMatrix(camData.renderWidth.toFloat() / camData.renderHeight.toFloat())

        val gizmoCenter = activeObject?.let { it.transform.position + (it.mesh?.bounds()?.center ?: Vec3.ZERO) } ?: Vec3.ZERO

        return ViewportSnapshot(
            version = sceneVersion.toLong(),
            objects = objects,
            lights = lights,
            ambient = ambient,
            shadingMode = shadingMode,
            showGrid = showGrid,
            showGizmo = showGizmo && activeTool != ActiveTool.SELECT || (showGizmo && selectedIds.isNotEmpty() && editorMode == EditorMode.OBJECT),
            gizmoMode = when (activeTool) {
                ActiveTool.MOVE -> GizmoMode.MOVE
                ActiveTool.ROTATE -> GizmoMode.ROTATE
                ActiveTool.SCALE -> GizmoMode.SCALE
                else -> GizmoMode.NONE
            },
            gizmoCenter = gizmoCenter,
            useOrbitCamera = !cameraViewActive,
            viewPreset = viewPreset,
            orbitTarget = orbitTarget,
            orbitYawDeg = orbitYawDeg,
            orbitPitchDeg = orbitPitchDeg,
            orbitDistance = orbitDistance,
            orbitFovDeg = orbitFovDeg,
            cameraView = camView,
            cameraProjection = camProj,
            qualityShadows = renderQuality == RenderQuality.HIGH || renderQuality == RenderQuality.ULTRA,
            transparentBackground = false,
            particles = emitters.map {
                val sys = it.system
                ParticleSnapshot(positions = sys.positions.copyOf(), colors = sys.colors.copyOf(), sizes = sys.sizes.copyOf(), count = sys.count)
            }
        )
    }

    private fun materialSnapshotFor(obj: SceneObject): MaterialSnapshot {
        val slotId = obj.materialSlots.firstOrNull()
        val mat = slotId?.let { scene.findMaterial(it) } ?: scene.materials.firstOrNull() ?: Material.defaultPlastic()
        return MaterialSnapshot(
            baseColor = mat.baseColor,
            metallic = mat.metallic,
            roughness = mat.roughness,
            specular = mat.specular,
            emission = mat.emission,
            emissionStrength = mat.emissionStrength,
            alpha = mat.alpha,
            doubleSided = mat.doubleSided
        )
    }

    private fun buildWireIndices(mesh: Mesh): IntArray {
        val edges = LinkedHashSet<Long>()
        for (f in mesh.faces) {
            for (i in f.indices) {
                val a = f[i]; val b = f[(i + 1) % f.size]
                val key = if (a < b) (a.toLong() shl 32) or b.toLong() else (b.toLong() shl 32) or a.toLong()
                edges.add(key)
            }
        }
        val out = IntArray(edges.size * 2)
        var o = 0
        for (key in edges) {
            out[o++] = (key shr 32).toInt()
            out[o++] = key.toInt()
        }
        return out
    }
}
