package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nexus.core.scene.ActiveTool
import nexus.core.scene.ShadingMode
import nexus.core.scene.ViewPreset
import com.nexus.studio.ui.theme.NexusColors
import com.nexus.studio.viewmodel.EditorViewModel

private val SHADING_LABEL = mapOf(
    ShadingMode.WIREFRAME to "Wireframe",
    ShadingMode.SOLID to "Solid",
    ShadingMode.MATERIAL_PREVIEW to "Material",
    ShadingMode.RENDERED to "Rendered"
)
private val VIEW_LABEL = mapOf(
    ViewPreset.PERSPECTIVE to "Persp", ViewPreset.FRONT to "Front", ViewPreset.BACK to "Back",
    ViewPreset.RIGHT to "Right", ViewPreset.LEFT to "Left", ViewPreset.TOP to "Top", ViewPreset.BOTTOM to "Bottom"
)

/** Vertical tool rail on the left edge of the editor. */
@Composable
fun ToolRail(vm: EditorViewModel, panelOpen: Boolean, onTogglePanel: () -> Unit) {
    Column(
        modifier = Modifier.width(54.dp).fillMaxSize().background(NexusColors.Panel)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, androidx.compose.ui.Alignment.Top)
    ) {
        RailButton(Icons.Default.TouchApp, "Select (orbit camera)", vm.activeTool == ActiveTool.SELECT) { vm.activeTool = ActiveTool.SELECT }
        RailButton(Icons.Default.OpenWith, "Move", vm.activeTool == ActiveTool.MOVE) { vm.activeTool = ActiveTool.MOVE }
        RailButton(Icons.Default.RotateRight, "Rotate", vm.activeTool == ActiveTool.ROTATE) { vm.activeTool = ActiveTool.ROTATE }
        RailButton(Icons.Default.ZoomOutMap, "Scale", vm.activeTool == ActiveTool.SCALE) { vm.activeTool = ActiveTool.SCALE }

        HorizontalDivider(Modifier.width(32.dp).padding(vertical = 4.dp), color = NexusColors.Grid)

        RailButton(Icons.Default.GridView, "Toggle grid", vm.showGrid) { vm.showGrid = !vm.showGrid }
        RailButton(Icons.Default.Info, "Toggle viewport stats", vm.showStats) { vm.showStats = !vm.showStats }

        Spacer(Modifier.weight(1f))

        // shading chip
        val shadingOrder = listOf(ShadingMode.WIREFRAME, ShadingMode.SOLID, ShadingMode.MATERIAL_PREVIEW, ShadingMode.RENDERED)
        val nextShading = shadingOrder[(shadingOrder.indexOf(vm.shadingMode) + 1) % shadingOrder.size]
        RailChipButton(SHADING_LABEL.getValue(vm.shadingMode)) { vm.shadingMode = nextShading }

        // view preset chip
        val viewOrder = listOf(ViewPreset.PERSPECTIVE, ViewPreset.FRONT, ViewPreset.RIGHT, ViewPreset.TOP, ViewPreset.BACK, ViewPreset.LEFT, ViewPreset.BOTTOM)
        val nextView = viewOrder[(viewOrder.indexOf(vm.viewPreset) + 1) % viewOrder.size]
        RailChipButton(VIEW_LABEL.getValue(vm.viewPreset)) { vm.applyViewPreset(nextView) }

        // frame / focus / scene-camera
        RailButton(Icons.Filled.Fullscreen, "Frame all", false) { vm.frameAll() }
        RailButton(Icons.Filled.CenterFocusStrong, "Focus selected", false) { vm.focusSelected() }
        RailButton(Icons.Default.CameraAlt, "Scene camera view", vm.cameraViewActive) { vm.toggleCameraView() }

        HorizontalDivider(Modifier.width(32.dp).padding(vertical = 4.dp), color = NexusColors.Grid)
        RailButton(
            icon = if (panelOpen) Icons.Filled.ChevronLeft else Icons.Filled.ChevronRight,
            contentDescription = if (panelOpen) "Hide panel" else "Show panel",
            active = false,
            onClick = onTogglePanel
        )
    }
}

@Composable
private fun RailChipButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .height(34.dp)
            .background(NexusColors.PanelAlt, RoundedCornerShape(8.dp))
            .border(1.dp, NexusColors.Grid, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 9.sp, color = NexusColors.Text, maxLines = 1)
    }
}

/** Bottom status strip: mesh stats + selection + camera. */
@Composable
fun StatusStrip(vm: EditorViewModel) {
    val obj = vm.activeObject
    val mesh = (obj as? nexus.core.scene.SceneObject)?.mesh
    Row(
        modifier = Modifier.fillMaxWidth().height(26.dp).background(NexusColors.PanelAlt).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (mesh != null) {
            Text(
                "${mesh.vertexCount} verts · ${mesh.faceCount} faces",
                color = NexusColors.TextDim, fontSize = 10.sp
            )
            Text(
                "  ·  tri ${mesh.triangulatedIndices().size / 3}",
                color = NexusColors.TextFaint, fontSize = 10.sp
            )
        } else {
            Text("No mesh selected", color = NexusColors.TextFaint, fontSize = 10.sp)
        }
        Spacer(Modifier.weight(1f))
        if (vm.selectedIds.isNotEmpty()) {
            Text("${vm.selectedIds.size} selected", color = NexusColors.Accent, fontSize = 10.sp)
            Text("  ·  ", color = NexusColors.TextFaint, fontSize = 10.sp)
        }
        Text(
            if (vm.cameraViewActive) "CAMERA" else "ORBIT",
            color = if (vm.cameraViewActive) NexusColors.Warning else NexusColors.TextFaint,
            fontSize = 10.sp, fontWeight = FontWeight.Bold
        )
    }
}

/** Transport bar: playback controls + timeline position + keyframe actions. */
@Composable
fun TimelineBar(vm: EditorViewModel) {
    val clip = vm.activeClip
    Row(
        modifier = Modifier.fillMaxWidth().height(60.dp).background(NexusColors.Panel).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { vm.setFrame(clip.frameStart) }) { Icon(Icons.Default.SkipPrevious, "Go to start", tint = NexusColors.Text) }
        IconButton(onClick = { vm.setFrame(currentOf(vm) - 10) }) { Icon(Icons.Default.KeyboardArrowLeft, "Back 10 frames", tint = NexusColors.Text) }
        IconButton(onClick = { vm.stepFrame(-1) }) { Icon(androidx.compose.material.icons.Icons.Default.KeyboardArrowLeft, "Previous frame", tint = NexusColors.TextDim) }

        Box(
            modifier = Modifier.size(44.dp).background(NexusColors.AccentSoft, RoundedCornerShape(12.dp))
                .clickable { vm.togglePlayback() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (vm.isPlaying) "Pause" else "Play",
                tint = NexusColors.Accent, modifier = Modifier.size(26.dp)
            )
        }

        IconButton(onClick = { vm.stepFrame(1) }) { Icon(androidx.compose.material.icons.Icons.Default.KeyboardArrowRight, "Next frame", tint = NexusColors.TextDim) }
        IconButton(onClick = { vm.setFrame(currentOf(vm) + 10) }) { Icon(Icons.Default.KeyboardArrowRight, "Forward 10 frames", tint = NexusColors.Text) }
        IconButton(onClick = { vm.setFrame(clip.frameEnd) }) { Icon(Icons.Default.SkipNext, "Go to end", tint = NexusColors.Text) }

        Column(Modifier.padding(horizontal = 10.dp)) {
            Text("${vm.currentFrame}", color = NexusColors.Accent, fontSize = 16.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
            Text("/ ${clip.frameEnd} · ${clip.fps}fps", color = NexusColors.TextFaint, fontSize = 9.sp)
        }

        IconButton(onClick = { vm.loopPlayback = !vm.loopPlayback }) {
            Icon(Icons.Default.Repeat, "Toggle loop", tint = if (vm.loopPlayback) NexusColors.Accent else NexusColors.TextFaint)
        }

        HorizontalDivider(Modifier.height(28.dp).width(1.dp).padding(horizontal = 4.dp), color = NexusColors.Grid)

        // insert / remove keyframe diamond buttons
        Text(
            "◆+",
            color = NexusColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.clickable { vm.addKeyframeToSelection() }.padding(horizontal = 10.dp, vertical = 12.dp)
        )
        Text(
            "◆−",
            color = NexusColors.TextDim, fontSize = 15.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.clickable { vm.removeKeyframeAtCurrent() }.padding(horizontal = 10.dp, vertical = 12.dp)
        )
        Spacer(Modifier.weight(1f))
        Text(
            clip.name,
            color = NexusColors.TextFaint, fontSize = 10.sp, maxLines = 1
        )
    }
}

private fun currentOf(vm: EditorViewModel) = vm.currentFrame

/** Contents of the "+" add menu: primitives, procedural assets, lights, cameras, emitters. */
@Composable
fun AddMenuContents(vm: EditorViewModel, onDismiss: () -> Unit) {
    val primitives = nexus.core.mesh.Primitives.ALL
    primitives.forEach { name ->
        androidx.compose.material3.DropdownMenuItem(
            text = { Text(name) },
            leadingIcon = { Icon(Icons.Default.ViewInAr, contentDescription = null, tint = NexusColors.TextDim) },
            onClick = { vm.addPrimitive(name); onDismiss() }
        )
    }
    androidx.compose.material3.DropdownMenuItem(
        text = { Text("Point Light") },
        leadingIcon = { Icon(Icons.Default.LightMode, null, tint = NexusColors.Warning) },
        onClick = { vm.addLight(nexus.core.lighting.LightType.POINT); onDismiss() }
    )
    androidx.compose.material3.DropdownMenuItem(
        text = { Text("Spot Light") },
        leadingIcon = { Icon(Icons.Default.LightMode, null, tint = NexusColors.Warning) },
        onClick = { vm.addLight(nexus.core.lighting.LightType.SPOT); onDismiss() }
    )
    androidx.compose.material3.DropdownMenuItem(
        text = { Text("Directional Light (Sun)") },
        leadingIcon = { Icon(Icons.Default.LightMode, null, tint = NexusColors.Warning) },
        onClick = { vm.addLight(nexus.core.lighting.LightType.DIRECTIONAL); onDismiss() }
    )
    androidx.compose.material3.DropdownMenuItem(
        text = { Text("Camera") },
        leadingIcon = { Icon(Icons.Default.CameraAlt, null, tint = NexusColors.TextDim) },
        onClick = { vm.addCamera(); onDismiss() }
    )
    nexus.core.particles.ParticlePreset.values().forEach { preset ->
        androidx.compose.material3.DropdownMenuItem(
            text = { Text("${preset.name.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() } } Emitter") },
            leadingIcon = { Icon(Icons.Default.Whatshot, null, tint = NexusColors.Danger) },
            onClick = { vm.addEmitter(preset); onDismiss() }
        )
    }
}
