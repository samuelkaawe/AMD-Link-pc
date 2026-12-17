package com.amdlink.lan.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel
import com.amdlink.lan.net.ConnState
import com.amdlink.lan.sensor.TiltSteering
import com.amdlink.lan.ui.theme.Brand
import java.util.Locale

@Composable
fun StreamScreen(vm: AppViewModel, onBack: () -> Unit) {
    LandscapeImmersive()
    val context = LocalContext.current
    val client = vm.client
    val stream = vm.stream
    val frame by stream.frame.collectAsStateWithLifecycle()
    val state by stream.state.collectAsStateWithLifecycle()
    val stats by stream.stats.collectAsStateWithLifecycle()
    val monitors by stream.monitors.collectAsStateWithLifecycle()
    val error by stream.error.collectAsStateWithLifecycle()
    val settings by vm.streamSettings.collectAsStateWithLifecycle()
    val file by vm.profiles.collectAsStateWithLifecycle()
    val profile = file.profiles.firstOrNull { it.id == file.active } ?: file.profiles.first()
    val sens by vm.sensitivity.collectAsStateWithLifecycle()
    val sensNow = rememberUpdatedState(sens)
    val gp by client.gpStatus.collectAsStateWithLifecycle()

    var overlay by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        vm.startStream()
        onDispose { vm.stopStream() }
    }

    val tilt = remember { TiltSteering(context, vm.gamepad) }
    DisposableEffect(overlay) {
        if (overlay) {
            vm.gamepad.start()
            client.gpProbe()
        }
        onDispose {
            tilt.stop()
            if (overlay) vm.gamepad.stop()
        }
    }
    LaunchedEffect(overlay, profile.tilt) {
        if (overlay) tilt.apply(profile.tilt) else tilt.apply(profile.tilt.copy(enabled = false))
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val img = frame
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = "Tela do PC",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().touchpadGestures(client, sensNow),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    when (state) {
                        ConnState.Connected -> "Aguardando o primeiro quadro…"
                        ConnState.Reconnecting -> "Reconectando ao stream…"
                        else -> "Conectando ao stream…"
                    } + (error?.let { "\n$it" } ?: ""),
                    color = Brand.Muted,
                )
            }
        }

        if (overlay) {
            GamepadLayer(
                profile = profile,
                sender = vm.gamepad,
                editMode = false,
                selected = null,
                onSelect = {},
                onElementChange = {},
            )
        }

        // ---- barra superior esquerda ----
        Surface(
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
            color = Color.Black.copy(alpha = 0.55f),
            shape = RoundedCornerShape(50),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Color.White)
                }
                IconButton(onClick = { overlay = !overlay }) {
                    Icon(
                        Icons.Filled.Gamepad, contentDescription = "Overlay do gamepad",
                        tint = if (overlay) Brand.Orange else Color.White,
                    )
                }
                IconButton(onClick = { panel = !panel }) {
                    Icon(
                        Icons.Filled.Settings, contentDescription = "Ajustes do stream",
                        tint = if (panel) Brand.Orange else Color.White,
                    )
                }
            }
        }

        // ---- estatísticas / latência ----
        val dotColor = when (state) {
            ConnState.Connected -> Brand.Good
            ConnState.Disconnected -> Brand.Muted
            else -> Brand.Warn
        }
        val estimated = (stats.rttMs?.div(2) ?: 0L) + stats.encodeMs + stats.decodeMs
        Surface(
            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
            color = Color.Black.copy(alpha = 0.55f),
            shape = RoundedCornerShape(12.dp),
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(8.dp).padding(end = 0.dp).background(dotColor, RoundedCornerShape(50)).padding(4.dp))
                Text(
                    String.format(
                        Locale.getDefault(), "  %d fps • %.1f Mbps • ping %s • ≈%d ms",
                        stats.fps, stats.mbps, stats.rttMs?.let { "$it ms" } ?: "—", estimated,
                    ),
                    color = Color.White, style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        if (overlay) {
            val status = gp
            if (status != null && !status.ok) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    color = Brand.Red.copy(alpha = 0.9f),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(status.msg, color = Color.White, modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (profile.tilt.enabled) {
                SteerIndicator(tilt.steerDeg, tilt.steerNorm, Modifier.align(Alignment.TopCenter).padding(top = 6.dp))
            }
        }

        if (panel) {
            Surface(
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 8.dp).width(310.dp).fillMaxHeight(0.86f),
                color = Brand.Surface.copy(alpha = 0.96f),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Ajustes do stream", color = Brand.Text, fontWeight = FontWeight.Bold)

                    ChipRow("FPS alvo", listOf(15, 24, 30, 45, 60).map { "$it" to it }, settings.fps) {
                        vm.updateStreamSettings(settings.copy(fps = it))
                    }
                    ChipRow(
                        "Escala (resolução)",
                        listOf("25%" to 0.25f, "50%" to 0.5f, "75%" to 0.75f, "100%" to 1f),
                        settings.scale,
                    ) { vm.updateStreamSettings(settings.copy(scale = it)) }

                    Text(
                        "Qualidade JPEG: ${settings.quality}" + if (stats.frameW > 0) "  •  ${stats.frameW}×${stats.frameH}" else "",
                        color = Brand.Muted, style = MaterialTheme.typography.labelMedium,
                    )
                    Slider(
                        value = settings.quality.toFloat(), valueRange = 30f..90f,
                        onValueChange = { vm.updateStreamSettings(settings.copy(quality = it.toInt())) },
                    )

                    ChipRow(
                        "Limite de bitrate",
                        listOf("Livre" to 0, "4 Mbps" to 4, "8 Mbps" to 8, "16 Mbps" to 16, "32 Mbps" to 32),
                        settings.bitrateMbps,
                    ) { vm.updateStreamSettings(settings.copy(bitrateMbps = it)) }

                    if (monitors.size > 1) {
                        ChipRow(
                            "Monitor",
                            monitors.map { "${it.index} (${it.w}×${it.h})" to it.index },
                            settings.monitor,
                        ) { vm.updateStreamSettings(settings.copy(monitor = it)) }
                    }
                    Text(
                        "Com o limite ativo o servidor reduz a qualidade automaticamente para respeitar o bitrate.",
                        color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
fun <T> ChipRow(title: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = Brand.Muted, style = MaterialTheme.typography.labelMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { (label, value) ->
                FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) })
            }
        }
    }
}
