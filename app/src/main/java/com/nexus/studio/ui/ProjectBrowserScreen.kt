package com.nexus.studio.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.studio.R
import com.nexus.studio.data.room.ProjectEntity
import com.nexus.studio.ui.theme.NexusColors
import com.nexus.studio.viewmodel.EditorViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun humanBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB")
    var value = bytes / 1024.0
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) { value /= 1024.0; unit++ }
    return "%.1f %s".format(value, units[unit])
}

@Composable
fun ProjectBrowserScreen(
    vm: EditorViewModel,
    onOpenEditor: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val projects by vm.repo.observeProjects().collectAsStateWithLifecycle(initialValue = emptyList())
    var query by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<ProjectEntity?>(null) }

    val filtered by remember(projects, query) {
        derivedStateOf {
            if (query.isBlank()) projects
            else projects.filter { it.name.contains(query.trim(), ignoreCase = true) }
        }
    }

    // open-file launcher for importing .nexus3d archives
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { uri ->
            runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input -> input.readBytes() }
            }.getOrNull()?.let { bytes ->
                // archive import: repository validates the zip before persisting
                scope.launch {
                    val entity = runCatching { vm.repo.importProjectArchive("imported_project", bytes) }.getOrNull()
                    entity?.let { vm.openProject(it.id); onOpenEditor() }
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(NexusColors.Background)) {
        // ---------------------------------------------------------------- header
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(R.drawable.logo_mark),
                contentDescription = "NEXUS",
                tint = NexusColors.Accent,
                modifier = Modifier.size(38.dp)
            )
            Column(modifier = Modifier.padding(start = 12.dp).weight(1f)) {
                Text("NEXUS", color = NexusColors.Text, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                Text("3D STUDIO", color = NexusColors.TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
            }
            IconButton(onClick = { importLauncher.launch("*/*") }) {
                Icon(Icons.Filled.FileUpload, contentDescription = "Import .nexus3d", tint = NexusColors.Text)
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = NexusColors.Text)
            }
        }

        // ---------------------------------------------------------------- hero card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .background(NexusColors.PanelAlt, RoundedCornerShape(18.dp))
                .border(1.dp, NexusColors.AccentDim, RoundedCornerShape(18.dp))
                .clickable { showCreate = true }
                .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(54.dp).background(NexusColors.AccentSoft, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(androidx.compose.material.icons.Icons.Default.Add, contentDescription = null, tint = NexusColors.Accent, modifier = Modifier.size(30.dp))
            }
            Column(modifier = Modifier.padding(start = 16.dp).weight(1f)) {
                Text("New Project", color = NexusColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Empty scene · default camera · sun · starter materials", color = NexusColors.TextDim, fontSize = 11.sp)
            }
        }

        // ---------------------------------------------------------------- recent label + search
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("RECENT PROJECTS", color = NexusColors.TextDim, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
            Text("${projects.size}", color = NexusColors.TextFaint, fontSize = 11.sp)
        }
        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search projects…", fontSize = 13.sp) },
            leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Search, contentDescription = null, tint = NexusColors.TextDim) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = NexusColors.Panel,
                unfocusedContainerColor = NexusColors.Panel,
                focusedIndicatorColor = NexusColors.Accent,
                unfocusedIndicatorColor = NexusColors.Grid
            )
        )

        // ---------------------------------------------------------------- grid
        if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (query.isBlank()) "No projects yet" else "Nothing matches \"$query\"",
                        color = NexusColors.TextDim, fontSize = 15.sp
                    )
                    if (query.isBlank()) {
                        Text("Tap New Project to begin", color = NexusColors.TextFaint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, androidx.compose.ui.Alignment.Top)
            ) {
                items(filtered, key = { it.id }) { project ->
                    ProjectCard(
                        project = project,
                        onOpen = { vm.openProject(project.id); onOpenEditor() },
                        onRename = { renameTarget = project; renameText = project.name },
                        onDuplicate = { scope.launch { vm.repo.duplicateProject(project.id, project.name + " copy") } },
                        onExport = {
                            vm.repo.exportArchive(project.id)?.let {
                                Exports.shareFile(ctx, it, "application/octet-stream", "NEXUS project")
                            }
                        },
                        onDelete = { deleteTarget = project }
                    )
                }
            }
        }

        Text(
            "NEXUS 3D Studio 1.0.0 · 100% offline · no network permission",
            color = NexusColors.TextFaint, fontSize = 9.sp,
            modifier = Modifier.fillMaxWidth().padding(6.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }

    // ---------------------------------------------------------------- dialogs
    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("New Project") },
            text = {
                Column {
                    Text("Name your scene", color = NexusColors.TextDim, fontSize = 12.sp)
                    TextField(
                        value = newName,
                        onValueChange = { newName = it },
                        placeholder = { Text("My Scene") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = {
                            vm.newProject(newName.ifBlank { "Untitled" })
                            newName = ""; showCreate = false; onOpenEditor()
                        })
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.newProject(newName.ifBlank { "Untitled" })
                    newName = ""; showCreate = false; onOpenEditor()
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename project") },
            text = {
                TextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val to = renameText.ifBlank { target.name }
                    scope.launch { vm.repo.renameProject(target.id, to) }
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${target.name}\"?") },
            text = { Text("The .nexus3d file and its thumbnail will be permanently deleted. This cannot be undone.", color = NexusColors.TextDim) },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    scope.launch { vm.repo.deleteProject(id) }
                    deleteTarget = null
                }) { Text("Delete", color = NexusColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }
}


@Composable
private fun ProjectCard(
    project: ProjectEntity,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val dateText = remember(project.modifiedAt) {
        SimpleDateFormat("d MMM yyyy · HH:mm", Locale.getDefault()).format(Date(project.modifiedAt))
    }
    val thumbnail: Bitmap? = remember(project.thumbnailPath) {
        project.thumbnailPath?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
    }
    val initial = project.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "N"

    Column(
        modifier = Modifier
            .background(NexusColors.Panel, RoundedCornerShape(16.dp))
            .border(1.dp, NexusColors.Grid, RoundedCornerShape(16.dp))
            .clickable(onClick = onOpen)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(96.dp)
                .background(Brush.linearGradient(listOf(NexusColors.PanelHi, NexusColors.PanelAlt)), RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (thumbnail != null) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.graphics.painter.BitmapPainter(thumbnail.asImageBitmap()),
                    contentDescription = project.name,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(initial, color = NexusColors.Accent, fontSize = 40.sp, fontWeight = FontWeight.Black)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, top = 8.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(project.name, color = NexusColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("$dateText · ${humanBytes(project.sizeBytes)}", color = NexusColors.TextDim, fontSize = 9.sp, maxLines = 1)
            }
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                    Icon(androidx.compose.material.icons.Icons.Default.MoreVert, contentDescription = "Project options", tint = NexusColors.TextDim)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; onRename() }, leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Edit, null) })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onDuplicate() }, leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.ContentCopy, null) })
                    DropdownMenuItem(text = { Text("Export .nexus3d…") }, onClick = { menuOpen = false; onExport() }, leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Share, null) })
                    DropdownMenuItem(text = { Text("Delete", color = NexusColors.Danger) }, onClick = { menuOpen = false; onDelete() }, leadingIcon = { Icon(androidx.compose.material.icons.Icons.Default.Delete, null, tint = NexusColors.Danger) })
                }
            }
        }
    }
}
