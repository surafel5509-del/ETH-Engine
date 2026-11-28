package com.nexus.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.nexus.studio.ui.AppNavigation
import com.nexus.studio.ui.theme.NexusAppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Fully offline app. setContent is the only entry; no network calls are made anywhere.
        setContent {
            NexusAppTheme {
                AppNavigation()
            }
        }
    }
}
