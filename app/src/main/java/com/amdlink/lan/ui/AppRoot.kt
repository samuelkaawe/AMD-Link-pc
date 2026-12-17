package com.amdlink.lan.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel

@Composable
fun AppRoot(vm: AppViewModel) {
    val saved by vm.saved.collectAsStateWithLifecycle()
    var route by rememberSaveable { mutableStateOf("hub") }

    if (saved == null) {
        ConnectScreen(vm)
        return
    }
    when (route) {
        "touchpad" -> {
            BackHandler { route = "hub" }
            TouchpadScreen(vm, onBack = { route = "hub" })
        }
        "gamepad" -> {
            BackHandler { route = "hub" }
            GamepadScreen(vm, onBack = { route = "hub" })
        }
        "stream" -> {
            BackHandler { route = "hub" }
            StreamScreen(vm, onBack = { route = "hub" })
        }
        "media" -> {
            BackHandler { route = "hub" }
            MediaScreen(vm, onBack = { route = "hub" })
        }
        "perf" -> {
            BackHandler { route = "hub" }
            PerformanceScreen(vm, onBack = { route = "hub" })
        }
        else -> HubScreen(
            vm,
            onOpenTouchpad = { route = "touchpad" },
            onOpenGamepad = { route = "gamepad" },
            onOpenStream = { route = "stream" },
            onOpenMedia = { route = "media" },
            onOpenPerf = { route = "perf" },
        )
    }
}
