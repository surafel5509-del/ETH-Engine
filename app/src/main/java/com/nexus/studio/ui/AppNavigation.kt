package com.nexus.studio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexus.studio.viewmodel.EditorViewModel

private sealed interface Route {
    data object Browser : Route
    data object Editor : Route
    data object Settings : Route
}

/** Single-Activity navigation: browser ⇄ editor ⇄ settings, sharing one ViewModel. */
@Composable
fun AppNavigation() {
    val vm: EditorViewModel = viewModel()
    var route by remember { mutableStateOf<Route>(Route.Browser) }

    when (route) {
        Route.Browser -> ProjectBrowserScreen(
            vm = vm,
            onOpenEditor = { route = Route.Editor },
            onOpenSettings = { route = Route.Settings }
        )
        Route.Editor -> {
            BackHandler { vm.autosaveNow(); route = Route.Browser }
            EditorScreen(vm = vm, onExit = { route = Route.Browser })
        }
        Route.Settings -> {
            BackHandler { route = Route.Browser }
            SettingsScreen(vm = vm, onBack = { route = Route.Browser })
        }
    }
}
