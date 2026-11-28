package com.nexus.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** NEXUS dark studio palette. Chosen to match the GL viewport's deep blue-gray backdrop. */
object NexusColors {
    val Background = Color(0xFF0F1115)
    val Panel = Color(0xFF171A21)
    val PanelAlt = Color(0xFF1F232D)
    val PanelHi = Color(0xFF262B38)
    val Accent = Color(0xFF3DDC97)
    val AccentDim = Color(0xFF2AA874)
    val AccentSoft = Color(0x333DDC97)
    val Danger = Color(0xFFE05A4F)
    val Warning = Color(0xFFE8C468)
    val Text = Color(0xFFE8EAED)
    val TextDim = Color(0xFF9AA0A6)
    val TextFaint = Color(0xFF5B6270)
    val Grid = Color(0xFF2A2F3B)
}

private val NexusDark = darkColorScheme(
    primary = NexusColors.Accent,
    onPrimary = Color(0xFF07130C),
    secondary = NexusColors.PanelHi,
    onSecondary = NexusColors.Text,
    background = NexusColors.Background,
    onBackground = NexusColors.Text,
    surface = NexusColors.Panel,
    onSurface = NexusColors.Text,
    surfaceVariant = NexusColors.PanelAlt,
    onSurfaceVariant = NexusColors.TextDim,
    error = NexusColors.Danger,
    outline = NexusColors.Grid
)

@Composable
fun NexusAppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NexusDark, content = content)
}
