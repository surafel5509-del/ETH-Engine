package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nexus.core.scene.SceneNodeType
import nexus.core.scene.SceneObject
import nexus.core.sculpt.Brush
import com.nexus.studio.ui.theme.NexusColors
import com.nexus.studio.viewmodel.EditorMode
import com.nexus.studio.viewmodel.EditorViewModel

/** Right-hand properties panel: transforms, outliner, material, rigging, physics, or mode-specific ops. */
@Composable
fun SidePanel(vm: EditorViewModel, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.background(NexusColors.Panel)
            .verticalScroll(rememberScrollState())
            .padding(10.dp)
    ) {
        when (vm.editorMode) {
            EditorMode.OBJECT -> {
                TransformSection(vm)
                HorizontalDivider(color = NexusColors.Grid, modifier = Modifier.padding(vertical = 8.dp))
                OutlinerSection(vm)
                HorizontalDivider(color = NexusColors.Grid, modifier = Modifier.padding(vertical = 8.dp))
                MaterialSection(vm)
                HorizontalDivider(color = NexusColors.Grid, modifier = Modifier.padding(vertical = 8.dp))
                RiggingSection(vm)
                HorizontalDivider(color = NexusColors.Grid, modifier = Modifier.padding(vertical = 8.dp))
                PhysicsSection(vm)
            }
            EditorMode.EDIT -> EditModePanel(vm)
            EditorMode.SCULPT -> SculptModePanel(vm)
        }
        Spacer(Modifier.padding(bottom = 24.dp))
    }
}

// ===================================================================== transform

@Composable
private fun TransformSection(vm: EditorViewModel) {
    val obj = vm.activeObject
    PanelSection("Transform") {
        if (obj == null) {
            Text("Nothing selected — tap a mesh in the viewport", color = NexusColors.TextFaint, fontSize = 11.sp)
            return@PanelSection
        }
        Vec3Row("Position", obj.transform.position.x, obj.transform.position.y, obj.transform.position.z) { x, y, z ->
            vm.setTransformNumeric(obj.id, position = nexus.core.math.Vec3(x, y, z), rotationDeg = null, scale = null)
        }
        Vec3Row("Rotation °", obj.transform.rotationDeg.x, obj.transform.rotationDeg.y, obj.transform.rotationDeg.z) { x, y, z ->
            vm.setTransformNumeric(obj.id, position = null, rotationDeg = nexus.core.math.Vec3(x, y, z), scale = null)
        }
        Vec3Row("Scale", obj.transform.scale.x, obj.transform.scale.y, obj.transform.scale.z) { x, y, z ->
            vm.setTransformNumeric(obj.id, position = null, rotationDeg = null, scale = nexus.core.math.Vec3(x, y, z))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Snap ×" + "%.2f".format(vm.gridSnapStep), color = NexusColors.TextDim, fontSize = 10.sp, modifier = Modifier.padding(end = 6.dp))
            androidx.compose.material3.Slider(
                value = vm.gridSnapStep,
                onValueChange = { vm.gridSnapStep = it },
                valueRange = 0.05f..2f,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = vm.snapToGrid, onCheckedChange = { vm.snapToGrid = it })
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PanelButton("Duplicate", onClick = { vm.duplicateSelection() })
            PanelButton("Delete", onClick = { vm.deleteSelection() }, danger = true)
        }
    }
}

// ===================================================================== outliner

@Composable
private fun OutlinerSection(vm: EditorViewModel) {
    PanelSection("Outliner") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text("All", color = NexusColors.Accent, fontSize = 10.sp,
                modifier = Modifier.clickable { vm.selectAll() }.padding(6.dp))
            Text("None", color = NexusColors.TextDim, fontSize = 10.sp,
                modifier = Modifier.clickable { vm.clearSelection() }.padding(6.dp))
        }
        vm.scene.objects.forEach { obj ->
            val selected = obj.id in vm.selectedIds
            Row(
                modifier = Modifier.fillMaxWidth()
                    .background(if (selected) NexusColors.AccentSoft else NexusColors.PanelAlt, RoundedCornerShape(8.dp))
                    .clickable { vm.select(obj.id, additive = vm.multiSelect) }
                    .padding(start = 8.dp, end = 2.dp, top = 3.dp, bottom = 3.dp)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    when (obj.type) {
                        SceneNodeType.LIGHT -> Icons.Default.LightMode
                        SceneNodeType.CAMERA -> Icons.Default.CameraAlt
                        else -> Icons.Default.ViewInAr
                    },
                    contentDescription = null, tint = if (selected) NexusColors.Accent else NexusColors.TextDim,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    obj.name, color = if (selected) NexusColors.Accent else NexusColors.Text,
                    fontSize = 11.sp, maxLines = 1,
                    modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                )
                IconButton(onClick = { vm.toggleVisibility(obj.id) }, modifier = Modifier.size(26.dp)) {
                    Icon(if (obj.visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                        contentDescription = "Toggle visibility", tint = NexusColors.TextDim, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { vm.toggleLock(obj.id) }, modifier = Modifier.size(26.dp)) {
                    Icon(if (obj.locked) Icons.Default.Lock else Icons.Default.LockOpen,
                        contentDescription = "Toggle lock", tint = NexusColors.TextDim, modifier = Modifier.size(16.dp))
                }
            }
        }
        if (vm.scene.objects.isEmpty()) {
            Text("Empty scene", color = NexusColors.TextFaint, fontSize = 11.sp)
        }
    }
}

// ===================================================================== material

@Composable
private fun MaterialSection(vm: EditorViewModel) {
    val obj = vm.activeObject
    val meshObj = if (obj?.type == SceneNodeType.MESH) obj else null
    PanelSection("Material") {
        if (meshObj == null) {
            Text("Select a mesh to edit its material", color = NexusColors.TextFaint, fontSize = 11.sp)
            return@PanelSection
        }
        val slotId = meshObj.materialSlots.firstOrNull()
        val mat = slotId?.let { id -> vm.scene.findMaterial(id) } ?: vm.scene.materials.firstOrNull()
        if (mat == null) {
            Text("No material", color = NexusColors.TextFaint, fontSize = 11.sp)
            return@PanelSection
        }
        Text(mat.name, color = NexusColors.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text("Assign a preset (creates an editable copy):", color = NexusColors.TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
        val presets = nexus.core.material.Material.PRESETS
        Column(verticalArrangement = Arrangement.spacedBy(4.dp, androidx.compose.ui.Alignment.Top), modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)) {
            presets.chunked(3).forEach { rowPresets ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    rowPresets.forEach { preset ->
                        NexusChip(
                            label = preset.name,
                            selected = false,
                            onClick = {
                                val copy = vm.createMaterialFromPreset(preset.name)
                                vm.selectedIds.forEach { id -> vm.assignMaterial(id, copy.id) }
                                vm.statusMessage = "Assigned ${copy.name}"
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(3 - rowPresets.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        val edited = slotId?.let { id -> vm.scene.findMaterial(id) } ?: mat
        SliderRow("Red", edited.baseColor.x, { v -> vm.updateMaterial(edited.id) { it.baseColor = nexus.core.math.Vec3(v, it.baseColor.y, it.baseColor.z) } }, 0f..1f)
        SliderRow("Green", edited.baseColor.y, { v -> vm.updateMaterial(edited.id) { it.baseColor = nexus.core.math.Vec3(it.baseColor.x, v, it.baseColor.z) } }, 0f..1f)
        SliderRow("Blue", edited.baseColor.z, { v -> vm.updateMaterial(edited.id) { it.baseColor = nexus.core.math.Vec3(it.baseColor.x, it.baseColor.y, v) } }, 0f..1f)
        SliderRow("Metallic", edited.metallic, { v -> vm.updateMaterial(edited.id) { it.metallic = v } }, 0f..1f)
        SliderRow("Roughness", edited.roughness, { v -> vm.updateMaterial(edited.id) { it.roughness = v } }, 0f..1f)
        SliderRow("Specular", edited.specular, { v -> vm.updateMaterial(edited.id) { it.specular = v } }, 0f..1f)
        SliderRow("Emission strength", edited.emissionStrength, { v -> vm.updateMaterial(edited.id) { it.emissionStrength = v } }, 0f..5f)
        SliderRow("Alpha", edited.alpha, { v -> vm.updateMaterial(edited.id) { it.alpha = v } }, 0.05f..1f)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Double sided", color = NexusColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Switch(checked = edited.doubleSided, onCheckedChange = { checked -> vm.updateMaterial(edited.id) { it.doubleSided = checked } })
        }
    }
}

// ===================================================================== rigging

private val BONE_ORDER = listOf(
    "Pelvis", "Spine", "Chest", "Neck", "Head",
    "UpperArm.L", "LowerArm.L", "Hand.L",
    "UpperArm.R", "LowerArm.R", "Hand.R",
    "Thigh.L", "Shin.L", "Foot.L",
    "Thigh.R", "Shin.R", "Foot.R"
)

@Composable
private fun RiggingSection(vm: EditorViewModel) {
    val obj = vm.activeObject
    if (obj?.type != SceneNodeType.MESH) return
    var ikSide by remember { mutableStateOf("L") }

    PanelSection("Rigging") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PanelButton("+ Rig", onClick = { vm.addHumanoidRig() }, modifier = Modifier.weight(1f))
            PanelButton("Bind", onClick = { vm.bindSkinToActiveObject() }, modifier = Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PanelButton("Bake Pose", onClick = { vm.applyPoseToActiveObject() }, modifier = Modifier.weight(1f))
            PanelButton("Reset Pose", onClick = { vm.resetPose() }, modifier = Modifier.weight(1f))
        }

        val skel = vm.skeleton
        if (skel != null) {
            Text("Pose (degrees)", color = NexusColors.TextFaint, fontSize = 10.sp,
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
            skel.bones
                .sortedBy { bone -> BONE_ORDER.indexOf(bone.name).let { if (it < 0) 999 else it } }
                .forEach { bone ->
                    val rot = bone.poseRotationDeg
                    Text(bone.name, color = NexusColors.TextDim, fontSize = 9.sp,
                        modifier = Modifier.padding(top = 3.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        BoneAxisSlider("X", rot.x, Modifier.weight(1f)) { v -> vm.setBoneRotation(bone.name, 0, v) }
                        BoneAxisSlider("Y", rot.y, Modifier.weight(1f)) { v -> vm.setBoneRotation(bone.name, 1, v) }
                        BoneAxisSlider("Z", rot.z, Modifier.weight(1f)) { v -> vm.setBoneRotation(bone.name, 2, v) }
                    }
                }

            Text("IK target (${if (ikSide == "L") "Left" else "Right"} arm)", color = NexusColors.TextFaint, fontSize = 10.sp,
                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                NexusChip("Left", ikSide == "L", { ikSide = "L" })
                NexusChip("Right", ikSide == "R", { ikSide = "R" })
                NexusChip("Solve IK", selected = false, onClick = { vm.solveArmIK(ikSide) })
            }
            SliderRow("Target X", vm.ikTarget.x, { v -> vm.ikTarget = v.let { x -> nexus.core.math.Vec3(x, vm.ikTarget.y, vm.ikTarget.z) } }, -3f..3f)
            SliderRow("Target Y", vm.ikTarget.y, { v -> vm.ikTarget = nexus.core.math.Vec3(vm.ikTarget.x, v, vm.ikTarget.z) }, 0f..3f)
            SliderRow("Target Z", vm.ikTarget.z, { v -> vm.ikTarget = nexus.core.math.Vec3(vm.ikTarget.x, vm.ikTarget.y, v) }, -3f..3f)
        } else {
            Text("No rig yet — add a humanoid rig, bind the mesh, then pose the bones.", color = NexusColors.TextFaint, fontSize = 10.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun BoneAxisSlider(label: String, degrees: Float, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    Column(modifier) {
        Text(label + " " + "%.0f°".format(degrees), color = NexusColors.TextFaint, fontSize = 8.sp)
        androidx.compose.material3.Slider(
            value = degrees,
            onValueChange = onChange,
            valueRange = -180f..180f,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

// ===================================================================== physics

@Composable
private fun PhysicsSection(vm: EditorViewModel) {
    val obj = vm.activeObject
    PanelSection("Physics") {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Physics simulation", color = NexusColors.Text, fontSize = 11.sp)
                Text("Impulse solver · gravity · ground plane", color = NexusColors.TextFaint, fontSize = 9.sp)
            }
            Switch(checked = vm.physicsEnabled, onCheckedChange = { vm.togglePhysics() })
        }
        if (obj != null && obj.type == SceneNodeType.MESH) {
            val body = vm.physicsBodies[obj.id]
            if (body == null) {
                PanelButton("Add rigid body", onClick = { vm.togglePhysicsBody(obj.id) }, modifier = Modifier.padding(top = 6.dp))
            } else {
                SliderRow("Mass", body.mass, { v -> vm.setPhysicsBody(obj.id, mass = v) }, 0.1f..50f)
                SliderRow("Restitution", body.restitution, { v -> vm.setPhysicsBody(obj.id, restitution = v) }, 0f..1f)
                SliderRow("Friction", body.friction, { v -> vm.setPhysicsBody(obj.id, friction = v) }, 0f..1f)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PanelButton("Remove body", onClick = { vm.togglePhysicsBody(obj.id) }, modifier = Modifier.weight(1f))
                    PanelButton("Bake → keys", onClick = { vm.bakePhysics(vm.currentFrame, vm.activeClip.frameEnd) }, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

// ===================================================================== edit mode (mesh ops)

@Composable
private fun EditModePanel(vm: EditorViewModel) {
    val obj = vm.activeObject
    val mesh = (obj as? SceneObject)?.mesh
    PanelSection("Edit Mesh") {
        if (mesh == null) {
            Text("Select a mesh, then tap its faces in the viewport", color = NexusColors.TextFaint, fontSize = 11.sp)
            return@PanelSection
        }
        Text(
            if (vm.selectedFaces.isEmpty()) "Tap faces to select (append with multi-select)" else "${vm.selectedFaces.size} face(s) selected",
            color = if (vm.selectedFaces.isEmpty()) NexusColors.TextDim else NexusColors.Accent,
            fontSize = 11.sp
        )
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PanelButton("All faces", onClick = { vm.selectAllFaces() }, modifier = Modifier.weight(1f))
            PanelButton("Clear", onClick = { vm.clearFaceSelection() }, modifier = Modifier.weight(1f))
        }

        var extrude by remember { mutableStateOf(0.35f) }
        var inset by remember { mutableStateOf(0.15f) }
        var bevel by remember { mutableStateOf(0.15f) }

        SliderRow("Extrude depth", extrude, { extrude = it }, 0.05f..2f)
        PanelButton("Extrude", onClick = { vm.extrudeSelectedFaces(extrude) }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))

        SliderRow("Inset amount", inset, { inset = it }, 0.01f..0.45f)
        PanelButton("Inset", onClick = { vm.insetSelectedFaces(inset) }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))

        SliderRow("Bevel width", bevel, { bevel = it }, 0.01f..0.45f)
        PanelButton("Bevel", onClick = { vm.bevelSelectedFaces(bevel) }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))

        PanelButton("Subdivide", onClick = { vm.subdivideSelectedFaces() }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
        PanelButton("Delete faces", onClick = { vm.deleteSelectedFaces() }, danger = true, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))

        HorizontalDivider(color = NexusColors.Grid, modifier = Modifier.padding(vertical = 8.dp))
        PanelButton("Merge by distance", onClick = { vm.mergeVerticesByDistance() }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
        PanelButton("Separate shells", onClick = { vm.separateActiveMesh() }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))
        PanelButton("Join selected meshes", onClick = { vm.joinSelectedMeshes() }, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp))

        Text("Mirror", color = NexusColors.TextDim, fontSize = 10.sp, modifier = Modifier.padding(top = 6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NexusChip("X", selected = false, onClick = { vm.mirrorSelectedMesh(0) })
            NexusChip("Y", selected = false, onClick = { vm.mirrorSelectedMesh(1) })
            NexusChip("Z", selected = false, onClick = { vm.mirrorSelectedMesh(2) })
        }
        Text(
            "Edits apply directly to mesh geometry; use Undo to revert strokes and ops.",
            color = NexusColors.TextFaint, fontSize = 9.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}

// ===================================================================== sculpt mode

@Composable
private fun SculptModePanel(vm: EditorViewModel) {
    val obj = vm.activeObject
    PanelSection("Sculpt") {
        if (obj?.type != SceneNodeType.MESH) {
            Text("Select a mesh, then drag on it to sculpt", color = NexusColors.TextFaint, fontSize = 11.sp)
            return@PanelSection
        }
        Text("Brush", color = NexusColors.TextDim, fontSize = 10.sp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp, androidx.compose.ui.Alignment.Top), modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)) {
            Brush.values().toList().chunked(4).forEach { rowBrushes ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    rowBrushes.forEach { brush ->
                        NexusChip(
                            label = brush.name.lowercase().replaceFirstChar { it.uppercase() },
                            selected = vm.sculptBrush == brush,
                            onClick = { vm.sculptBrush = brush },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
        SliderRow("Radius", vm.sculptRadius, { vm.sculptRadius = it }, 0.1f..2f)
        SliderRow("Strength", vm.sculptStrength, { vm.sculptStrength = it }, 0.05f..1f)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Invert (subtract)", color = NexusColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Switch(checked = vm.sculptInvert, onCheckedChange = { vm.sculptInvert = it })
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Symmetry X", color = NexusColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Switch(checked = vm.sculptSymmetryX, onCheckedChange = { vm.sculptSymmetryX = it })
        }
        PanelButton("Clear mask", onClick = { vm.clearSculptMask() }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        Text(
            "Strokes displace real vertices and respect the sculpt mask. Two-finger drag orbits; pinch zooms.",
            color = NexusColors.TextFaint, fontSize = 9.sp,
            modifier = Modifier.padding(top = 8.dp)
        )
    }
}
