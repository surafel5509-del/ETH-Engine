package com.nexus.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.provides
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nexus.studio.ui.AppNavigation
import com.nexus.studio.ui.theme.NexusAppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Fully offline app. setContent is the only entry; no network calls are made anywhere.
        // Provide the lifecycle/activity-result owners explicitly: composition in this app
        // reads LocalLifecycleOwner (collectAsStateWithLifecycle), and implicit provision is
        // not guaranteed on every activity-compose/runtime combination.
        setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides this,
                LocalActivityResultRegistryOwner provides this
            ) {
                NexusAppTheme {
                    AppNavigation()
                }
            }
        }
    }
}
