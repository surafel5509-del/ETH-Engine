package com.nexus.studio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexus.studio.data.CrashReporter
import com.nexus.studio.ui.theme.NexusColors
import com.nexus.studio.viewmodel.EditorViewModel

private sealed interface Route {
    data object Browser : Route
    data object Editor : Route
    data object Settings : Route
}

/** Single-Activity navigation: browser ⇄ editor ⇄ settings, sharing one ViewModel. */
@Composable
fun AppNavigation() {
    val ctx = LocalContext.current
    val vm: EditorViewModel = viewModel()
    var route by remember { mutableStateOf<Route>(Route.Browser) }
    // A crash report from a previous session, if any: offer to share or dismiss it.
    var pendingCrash by remember { mutableStateOf(CrashReporter.pendingReport(ctx)) }

    pendingCrash?.let { report ->
        AlertDialog(
            onDismissRequest = { CrashReporter.clearPending(ctx); pendingCrash = null },
            title = { Text("Previous session crashed") },
            text = {
                Box(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    Text(report.take(1500), fontSize = 10.sp, color = NexusColors.TextDim)
                }
            },
            confirmButton = {
                TextButton(onClick = { CrashReporter.shareReport(ctx); CrashReporter.clearPending(ctx); pendingCrash = null }) { Text("Share report") }
            },
            dismissButton = {
                TextButton(onClick = { CrashReporter.clearPending(ctx); pendingCrash = null }) { Text("Dismiss") }
            }
        )
    }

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
