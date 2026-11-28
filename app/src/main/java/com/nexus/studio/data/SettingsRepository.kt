package com.nexus.studio.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "nexus_settings")

enum class RenderQuality { LOW, MEDIUM, HIGH, ULTRA }

data class NexusSettings(
    val defaultFps: Int = 24,
    val autosaveIntervalSec: Int = 120,
    val renderQuality: RenderQuality = RenderQuality.HIGH,
    val orbitSensitivity: Float = 1.0f,
    val zoomSensitivity: Float = 1.0f,
    val showStatistics: Boolean = false,
    val autoDepthOfField: Boolean = false,
    val gridSnapDefault: Boolean = false
)

/** All app settings, persisted locally with DataStore. No network keys exist. */
class SettingsRepository(private val context: Context) {
    private object Keys {
        val FPS = intPreferencesKey("fps")
        val AUTOSAVE = intPreferencesKey("autosave_interval")
        val QUALITY = intPreferencesKey("render_quality")   // ordinal
        val ORBIT = floatPreferencesKey("orbit_sensitivity")
        val ZOOM = floatPreferencesKey("zoom_sensitivity")
        val STATS = booleanPreferencesKey("show_stats")
        val DOF = booleanPreferencesKey("auto_dof")
        val SNAP = booleanPreferencesKey("grid_snap")
    }

    val settings: Flow<NexusSettings> = context.settingsStore.data.map { p ->
        NexusSettings(
            defaultFps = p[Keys.FPS] ?: 24,
            autosaveIntervalSec = p[Keys.AUTOSAVE] ?: 120,
            renderQuality = RenderQuality.values().getOrElse(p[Keys.QUALITY] ?: 2) { RenderQuality.HIGH },
            orbitSensitivity = p[Keys.ORBIT] ?: 1.0f,
            zoomSensitivity = p[Keys.ZOOM] ?: 1.0f,
            showStatistics = p[Keys.STATS] ?: false,
            autoDepthOfField = p[Keys.DOF] ?: false,
            gridSnapDefault = p[Keys.SNAP] ?: false
        )
    }

    suspend fun update(transform: (NexusSettings) -> NexusSettings) {
        context.settingsStore.edit { p ->
            val cur = NexusSettings(
                defaultFps = p[Keys.FPS] ?: 24,
                autosaveIntervalSec = p[Keys.AUTOSAVE] ?: 120,
                renderQuality = RenderQuality.values().getOrElse(p[Keys.QUALITY] ?: 2) { RenderQuality.HIGH },
                orbitSensitivity = p[Keys.ORBIT] ?: 1.0f,
                zoomSensitivity = p[Keys.ZOOM] ?: 1.0f,
                showStatistics = p[Keys.STATS] ?: false,
                autoDepthOfField = p[Keys.DOF] ?: false,
                gridSnapDefault = p[Keys.SNAP] ?: false
            )
            val next = transform(cur)
            p[Keys.FPS] = next.defaultFps
            p[Keys.AUTOSAVE] = next.autosaveIntervalSec
            p[Keys.QUALITY] = next.renderQuality.ordinal
            p[Keys.ORBIT] = next.orbitSensitivity
            p[Keys.ZOOM] = next.zoomSensitivity
            p[Keys.STATS] = next.showStatistics
            p[Keys.DOF] = next.autoDepthOfField
            p[Keys.SNAP] = next.gridSnapDefault
        }
    }
}
