package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import nexus.core.scene.ActiveTool
import nexus.core.scene.ShadingMode
import nexus.core.scene.ViewPreset
import com.nexus.studio.render.ViewportRenderer
import com.nexus.studio.ui.theme.NexusColors
import com.nexus.studio.viewmodel.EditorMode
import com.nexus.studio.viewmodel.EditorViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val SHADING_CYCLE = listOf(ShadingMode.WIREFRAME, ShadingMode.SOLID, ShadingMode.MATERIAL_PREVIEW, ShadingMode.RENDERED)
private val VIEW_CYCLE = listOf(ViewPreset.PERSPECTIVE, ViewPreset.FRONT, ViewPreset.RIGHT, ViewPreset.TOP, ViewPreset.BACK, ViewPreset.LEFT, ViewPreset.BOTTOM)

@Composable
fun EditorScreen(vm: EditorViewModel, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val renderer = remember { ViewportRenderer() }
    val snackbar = remember { SnackbarHostState() }
    var panelOpen by remember { mutableStateOf(true) }
    var exportDialogOpen by remember { mutableStateOf(false) }
    var saveAsOpen by remember { mutableStateOf(false) }
    var saveAsName by remember { mutableStateOf("") }
    var addMenuOpen by remember { mutableStateOf(false) }
    var orbitSens by remember { mutableFloatStateOf(1f) }

    val sceneVersion = vm.sceneVersion  // recomposition trigger for the GL viewport
    @Suppress("UNUSED_VARIABLE") val tick = sceneVersion

    // settings → orbit sensitivity (once)
    LaunchedEffect(Unit) {
        orbitSens = vm.settingsRepo.settings.first().orbitSensitivity
    }

    // playback ticker
    LaunchedEffect(vm.isPlaying) {
        if (vm.isPlaying) {
            val frameDelayMs = (1000L / vm.activeClip.fps.coerceAtLeast(1))
            while (vm.isPlaying) {
                delay(frameDelayMs)
                vm.playbackTick()
            }
        }
    }

    // particles ticker (only runs while emitters exist)
    LaunchedEffect(Unit) {
        while (true) {
            delay(33)
            if (vm.emitters.isNotEmpty()) vm.updateEmitters(0.033f)
        }
    }

    // autosave every 30s while dirty (independent of the settings interval to be safe)
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            vm.autosaveNow()
        }
    }

    // snackbar surface for status messages
    LaunchedEffect(vm.statusMessage) {
        vm.statusMessage?.let { msg ->
            snackbar.showSnackbar(msg)
            vm.statusMessage = null
        }
    }

    // autosave recovery prompt when (re)entering the editor
    LaunchedEffect(vm.projectId) { vm.checkRecovery() }

    Surface(modifier = Modifier.fillMaxSize(), color = NexusColors.Background) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                EditorTopBar(
                    vm = vm,
                    onBack = onExit,
                    onSaveAs = { saveAsName = vm.projectName; saveAsOpen = true },
                    onExport = { exportDialogOpen = true },
                    addMenuOpen = addMenuOpen,
                    onToggleAddMenu = { addMenuOpen = !addMenuOpen },
                    onDismissAddMenu = { addMenuOpen = false }
                )
                // On compact (portrait-ish) windows the fixed 268dp panel would starve the
                // viewport, so size it proportionally and always fill the row's height.
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val compact = maxWidth < 560.dp
                    val panelWidth = if (compact) maxWidth * 0.55f else 268.dp
                    Row(Modifier.fillMaxSize()) {
                        ToolRail(vm = vm, panelOpen = panelOpen, onTogglePanel = { panelOpen = !panelOpen })
                        ViewportHost(
                            vm = vm,
                            renderer = renderer,
                            modifier = Modifier.weight(1f).fillMaxSize(),
                            orbitSensitivity = orbitSens
                        )
                        if (panelOpen) {
                            SidePanel(vm = vm, modifier = Modifier.width(panelWidth).fillMaxHeight())
                        }
                    }
                }
                StatusStrip(vm = vm)
                TimelineBar(vm = vm)
            }

            SnackbarHost(hostState = snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))

            if (vm.isBusy && vm.exportProgress < 0f) {
                Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = NexusColors.Accent)
                }
            }
        }
    }

    // ------------------------------------------------------------ dialogs
    if (exportDialogOpen) {
        ExportDialog(vm = vm, renderer = renderer, onDismiss = { exportDialogOpen = false })
    }

    if (saveAsOpen) {
        AlertDialog(
            onDismissRequest = { saveAsOpen = false },
            title = { Text("Save As") },
            text = {
                TextField(
                    value = saveAsName,
                    onValueChange = { saveAsName = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        vm.saveProjectAs(saveAsName) { saveAsOpen = false }
                    })
                )
            },
            confirmButton = { TextButton(onClick = { vm.saveProjectAs(saveAsName) { saveAsOpen = false } }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { saveAsOpen = false }) { Text("Cancel") } }
        )
    }

    vm.showRecoveryPrompt?.let { (message, _) ->
        AlertDialog(
            onDismissRequest = { vm.declineRecovery() },
            title = { Text("Recover unsaved changes?") },
            text = { Text("An autosave of this project is newer than your last manual save. Recover it?", color = NexusColors.TextDim) },
            confirmButton = { TextButton(onClick = { vm.acceptRecovery() }) { Text("Recover") } },
            dismissButton = { TextButton(onClick = { vm.declineRecovery() }) { Text("Discard") } }
        )
    }
}

// ================================================================= top bar

@Composable
private fun EditorTopBar(
    vm: EditorViewModel,
    onBack: () -> Unit,
    onSaveAs: () -> Unit,
    onExport: () -> Unit,
    addMenuOpen: Boolean,
    onToggleAddMenu: () -> Unit,
    onDismissAddMenu: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(54.dp)
            .background(NexusColors.Panel)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { vm.autosaveNow(); onBack() }) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Back to projects", tint = NexusColors.Text)
        }
        Column(Modifier.width(150.dp).padding(start = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(vm.projectName, color = NexusColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (vm.unsavedChanges) Text(" ●", color = NexusColors.Accent, fontSize = 13.sp)
            }
            Text(
                if (vm.unsavedChanges) "Unsaved changes" else "Saved",
                color = NexusColors.TextFaint, fontSize = 9.sp
            )
        }

        // mode tabs
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.Center
        ) {
            ModeTab("Object", vm.editorMode == EditorMode.OBJECT) { vm.editorMode = EditorMode.OBJECT; vm.clearFaceSelection() }
            ModeTab("Edit", vm.editorMode == EditorMode.EDIT) { vm.editorMode = EditorMode.EDIT }
            ModeTab("Sculpt", vm.editorMode == EditorMode.SCULPT) { vm.editorMode = EditorMode.SCULPT }
        }

        IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) {
            Icon(Icons.Default.Undo, contentDescription = "Undo", tint = if (vm.canUndo) NexusColors.Text else NexusColors.TextFaint)
        }
        IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) {
            Icon(Icons.Default.Redo, contentDescription = "Redo", tint = if (vm.canRedo) NexusColors.Text else NexusColors.TextFaint)
        }
        IconButton(onClick = { vm.saveProject() }) {
            Icon(Icons.Default.Save, contentDescription = "Save", tint = NexusColors.Text)
        }
        Box {
            IconButton(onClick = onToggleAddMenu) {
                Icon(Icons.Default.Add, contentDescription = "Add…", tint = NexusColors.Text)
            }
            DropdownMenu(expanded = addMenuOpen, onDismissRequest = onDismissAddMenu) {
                AddMenuContents(vm = vm, onDismiss = onDismissAddMenu)
            }
        }
        IconButton(onClick = onExport) {
            Icon(Icons.Default.Share, contentDescription = "Export…", tint = NexusColors.Accent)
        }
        IconButton(onClick = onSaveAs) {
            Icon(Icons.Default.MoreVert, contentDescription = "Save As…", tint = NexusColors.Text)
        }
    }
}

@Composable
private fun ModeTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .background(if (selected) NexusColors.AccentSoft else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) NexusColors.Accent else NexusColors.TextDim
        )
    }
}
