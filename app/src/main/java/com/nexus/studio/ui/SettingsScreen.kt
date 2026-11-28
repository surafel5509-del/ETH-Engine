package com.nexus.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.studio.data.NexusSettings
import com.nexus.studio.data.RenderQuality
import com.nexus.studio.ui.theme.NexusColors
import com.nexus.studio.viewmodel.EditorViewModel
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: EditorViewModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val settings by vm.settingsRepo.settings.collectAsStateWithLifecycle(initialValue = NexusSettings())

    Column(Modifier.fillMaxSize().background(NexusColors.Background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = NexusColors.Text)
            }
            Text("Settings", color = NexusColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp))
        }
        HorizontalDivider(color = NexusColors.Grid)

        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {

            PanelSection("Rendering") {
                Text("Render quality", color = NexusColors.TextDim, fontSize = 11.sp)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RenderQuality.entries.forEach { quality ->
                        NexusChip(quality.name.lowercase().replaceFirstChar { it.uppercase() },
                            selected = settings.renderQuality == quality,
                            onClick = { scope.launch { vm.settingsRepo.update { it.copy(renderQuality = quality) } } })
                    }
                }
                SettingsSwitchRow(
                    title = "Auto depth of field",
                    subtitle = "Rack focus to the selection when rendering",
                    checked = settings.autoDepthOfField,
                    onCheckedChange = { checked -> scope.launch { vm.settingsRepo.update { it.copy(autoDepthOfField = checked) } } }
                )
            }

            PanelSection("Playback") {
                SliderRow(
                    "Default clip frame rate",
                    settings.defaultFps.toFloat(),
                    { v -> scope.launch { vm.settingsRepo.update { it.copy(defaultFps = v.toInt().coerceIn(1, 120)) } } },
                    1f..120f,
                    format = { "${it.toInt()} fps" }
                )
            }

            PanelSection("Files & Autosave") {
                Text("Autosave interval", color = NexusColors.TextDim, fontSize = 11.sp)
                Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(30 to "30s", 60 to "1m", 120 to "2m", 300 to "5m").forEach { (seconds, label) ->
                        NexusChip(label,
                            selected = settings.autosaveIntervalSec == seconds,
                            onClick = { scope.launch { vm.settingsRepo.update { it.copy(autosaveIntervalSec = seconds) } } })
                    }
                }
                Text(
                    "Autosaves are written to the app's private autosave folder when you leave a document with unsaved changes or at this interval while editing.",
                    color = NexusColors.TextFaint, fontSize = 9.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            PanelSection("Viewport") {
                SliderRow("Orbit sensitivity", settings.orbitSensitivity,
                    { v -> scope.launch { vm.settingsRepo.update { it.copy(orbitSensitivity = v) } } },
                    0.2f..2.5f)
                SliderRow("Zoom sensitivity", settings.zoomSensitivity,
                    { v -> scope.launch { vm.settingsRepo.update { it.copy(zoomSensitivity = v) } } },
                    0.2f..2.5f)
                SettingsSwitchRow(
                    title = "Show statistics overlay",
                    subtitle = "Vertex/face counts and frame in the viewport corner",
                    checked = settings.showStatistics,
                    onCheckedChange = { checked -> scope.launch { vm.settingsRepo.update { it.copy(showStatistics = checked) } } }
                )
                SettingsSwitchRow(
                    title = "Snap to grid by default",
                    subtitle = "New transforms snap to the grid step",
                    checked = settings.gridSnapDefault,
                    onCheckedChange = { checked -> scope.launch { vm.settingsRepo.update { it.copy(gridSnapDefault = checked) } } }
                )
            }

            PanelSection("About") {
                AboutLine("Version", "1.0.0 (build 1)")
                AboutLine("Mode", "100% offline — no INTERNET permission declared")
                AboutLine("Engine", "NEXUS core · GLES 3.0 viewport")
                AboutLine("Storage", "Projects live in the app's private storage as .nexus3d archives")
                AboutLine("License", "All rights reserved. Assets you create are yours.")
                Spacer(Modifier.padding(top = 12.dp))
                Text(
                    "NEXUS 3D STUDIO",
                    color = NexusColors.TextFaint, fontSize = 10.sp, fontWeight = FontWeight.Black,
                    letterSpacing = 3.sp
                )
            }
            Spacer(Modifier.padding(bottom = 32.dp))
        }
    }
}

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = NexusColors.Text, fontSize = 12.sp)
            Text(subtitle, color = NexusColors.TextFaint, fontSize = 9.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AboutLine(key: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(key, color = NexusColors.TextFaint, fontSize = 11.sp, modifier = androidx.compose.ui.Modifier.padding(end = 12.dp))
        Text(value, color = NexusColors.TextDim, fontSize = 11.sp)
    }
}
