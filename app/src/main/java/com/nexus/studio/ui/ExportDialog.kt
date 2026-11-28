package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.studio.render.ViewportRenderer
import com.nexus.studio.ui.theme.NexusColors
import com.nexus.studio.viewmodel.EditorViewModel
import kotlinx.coroutines.launch
import java.io.File

private data class Resolution(val label: String, val width: Int, val height: Int)

private val RESOLUTIONS = listOf(
    Resolution("720p", 1280, 720),
    Resolution("1080p", 1920, 1080),
    Resolution("1440p", 2560, 1440)
)

/** Export center: rendered images, animation videos, 3D model files and project archives. */
@Composable
fun ExportDialog(vm: EditorViewModel, renderer: ViewportRenderer, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var resolution by remember { mutableStateOf(RESOLUTIONS[1]) }
    var asJpeg by remember { mutableStateOf(false) }
    var transparent by remember { mutableStateOf(false) }
    var mp4Fps by remember { mutableIntStateOf(30) }
    var fileName by remember { mutableStateOf(vm.projectName.ifBlank { "nexus_render" }) }
    var lastExport by remember { mutableStateOf<File?>(null) }
    var lastMime by remember { mutableStateOf("image/png") }

    val exportProgress = vm.exportProgress
    val exporting = exportProgress >= 0f

    AlertDialog(
        onDismissRequest = { if (!exporting) onDismiss() },
        title = { Text("Export", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.width(300.dp).verticalScroll(rememberScrollState())) {
                // tab strip
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf("Image", "Video", "3D", "Project").forEachIndexed { index, label ->
                        NexusChip(label, selected = tab == index, onClick = { tab = index }, modifier = Modifier.weight(1f))
                    }
                }
                HorizontalDivider(color = NexusColors.Grid, modifier = Modifier.padding(vertical = 10.dp))

                when (tab) {
                    0 -> {
                        SectionLabel("Resolution")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RESOLUTIONS.forEach { r -> NexusChip(r.label, selected = resolution == r, onClick = { resolution = r }) }
                        }
                        SectionLabel("Format")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NexusChip("PNG", selected = !asJpeg, onClick = { asJpeg = false })
                            NexusChip("JPEG", selected = asJpeg, onClick = { asJpeg = true; transparent = false })
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Transparent background", color = NexusColors.TextDim, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = transparent, onCheckedChange = { transparent = it }, enabled = !asJpeg)
                        }
                        SectionLabel("File name")
                        TextField(value = fileName, onValueChange = { fileName = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.padding(top = 10.dp))
                        PanelButton(
                            label = if (exporting) "Rendering…" else "Render image",
                            onClick = {
                                val ext = if (asJpeg) "jpg" else "png"
                                val file = Exports.newExportFile(ctx, fileName, ext)
                                scope.launch {
                                    val ok = vm.exportImage(renderer, file, resolution.width, resolution.height, asJpeg, transparent && !asJpeg)
                                    if (ok) { lastExport = file; lastMime = if (asJpeg) "image/jpeg" else "image/png" }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    1 -> {
                        SectionLabel("Resolution")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            RESOLUTIONS.forEach { r -> NexusChip(r.label, selected = resolution == r, onClick = { resolution = r }) }
                        }
                        SectionLabel("Frame rate")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(24, 30, 60).forEach { f -> NexusChip("${f}fps", selected = mp4Fps == f, onClick = { mp4Fps = f }) }
                        }
                        SectionLabel("File name")
                        TextField(value = fileName, onValueChange = { fileName = it }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text(
                            "Renders frames ${vm.activeClip.frameStart}–${vm.activeClip.frameEnd} of \"${vm.activeClip.name}\" through the viewport.",
                            color = NexusColors.TextFaint, fontSize = 10.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        if (exporting) {
                            LinearProgressIndicator(
                                progress = { exportProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                color = NexusColors.Accent
                            )
                            Text("Encoding… ${(exportProgress * 100).toInt()}%", color = NexusColors.TextDim, fontSize = 10.sp,
                                modifier = Modifier.padding(top = 2.dp))
                        }
                        Spacer(Modifier.padding(top = 10.dp))
                        PanelButton(
                            label = if (exporting) "Encoding…" else "Export MP4 (H.264)",
                            onClick = {
                                if (exporting) return@PanelButton
                                val file = Exports.newExportFile(ctx, fileName, "mp4")
                                scope.launch {
                                    val ok = vm.exportVideo(
                                        renderer, file, resolution.width, resolution.height, mp4Fps,
                                        vm.activeClip.frameStart, vm.activeClip.frameEnd
                                    )
                                    if (ok) { lastExport = file; lastMime = "video/mp4" }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    2 -> {
                        Text(
                            "Uses the current scene/selection. GLB exports all meshes with materials; OBJ, STL, PLY export the active mesh.",
                            color = NexusColors.TextFaint, fontSize = 10.sp
                        )
                        Spacer(Modifier.padding(top = 8.dp))
                        PanelButton("Export scene as GLB", onClick = {
                            val file = Exports.newExportFile(ctx, fileName.ifBlank { "scene" }, "glb")
                            if (vm.exportGlb(file)) { lastExport = file; lastMime = "model/gltf-binary" }
                        }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                        PanelButton("Active mesh as OBJ", onClick = {
                            val file = Exports.newExportFile(ctx, fileName.ifBlank { "mesh" }, "obj")
                            if (vm.exportObj(file)) { lastExport = file; lastMime = "text/plain" }
                        }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                        PanelButton("Active mesh as STL (binary)", onClick = {
                            val file = Exports.newExportFile(ctx, fileName.ifBlank { "mesh" }, "stl")
                            if (vm.exportStl(file)) { lastExport = file; lastMime = "model/stl" }
                        }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                        PanelButton("Active mesh as PLY (ASCII)", onClick = {
                            val file = Exports.newExportFile(ctx, fileName.ifBlank { "mesh" }, "ply")
                            if (vm.exportPly(file)) { lastExport = file; lastMime = "application/octet-stream" }
                        }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                    }
                    3 -> {
                        Text(
                            "Exports the current project (scene + all animation clips) as a portable .nexus3d archive.",
                            color = NexusColors.TextFaint, fontSize = 10.sp
                        )
                        Spacer(Modifier.padding(top = 8.dp))
                        PanelButton("Save project & export archive", onClick = {
                            vm.saveProject {
                                val id = vm.projectId
                                if (id != null) vm.repo.exportArchive(id)?.let { src ->
                                    val file = Exports.newExportFile(ctx, fileName.ifBlank { vm.projectName }, "nexus3d")
                                    src.copyTo(file, overwrite = true)
                                    lastExport = file
                                    lastMime = "application/octet-stream"
                                    vm.statusMessage = "Exported ${file.name}"
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                    }
                }

                lastExport?.let { file ->
                    HorizontalDivider(color = NexusColors.Grid, modifier = Modifier.padding(vertical = 10.dp))
                    Text("Saved to exports/${file.name}", color = NexusColors.Accent, fontSize = 10.sp, maxLines = 1)
                    PanelButton("Share ${file.extension.uppercase()}…", onClick = {
                        Exports.shareFile(ctx, file, lastMime, "Share ${file.name}")
                    }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, enabled = !exporting) { Text("Done") } }
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(text.uppercase(), color = NexusColors.TextFaint, fontSize = 9.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
}
