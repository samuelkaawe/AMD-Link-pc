package com.amdlink.lan.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel
import com.amdlink.lan.net.ConnState
import com.amdlink.lan.ui.theme.Brand
import java.util.Locale

@Composable
fun HubScreen(vm: AppViewModel, onOpenTouchpad: () -> Unit, onOpenGamepad: () -> Unit, onOpenStream: () -> Unit, onOpenMedia: () -> Unit, onOpenPerf: () -> Unit) {
    val client = vm.client
    val saved by vm.saved.collectAsStateWithLifecycle()
    val state by client.state.collectAsStateWithLifecycle()
    val latency by client.latencyMs.collectAsStateWithLifecycle()
    val tele by client.telemetry.collectAsStateWithLifecycle()
    val error by client.error.collectAsStateWithLifecycle()
    val authFailed by client.authFailed.collectAsStateWithLifecycle()
    val connected = state == ConnState.Connected

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("AMD LINK LAN", color = Brand.Red, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)

        // ---- Conexão ----
        BrandCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(saved?.name ?: "PC", color = Brand.Text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("${saved?.host}:${saved?.port}", color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    StatusPill(state, latency)
                }
                if (!connected && error != null) {
                    Text(error ?: "", color = Brand.Warn, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (authFailed) {
                        Button(onClick = vm::forget, modifier = Modifier.weight(1f)) { Text("Parear novamente") }
                    } else if (state == ConnState.Disconnected) {
                        Button(onClick = vm::reconnect, modifier = Modifier.weight(1f)) { Text("Conectar") }
                    } else {
                        OutlinedButton(onClick = vm::disconnect, modifier = Modifier.weight(1f)) { Text("Desconectar") }
                    }
                    TextButton(onClick = vm::forget) { Text("Esquecer PC", color = Brand.Muted) }
                }
            }
        }

        // ---- Métricas ----
        val t = tele
        val gpuLoad = t?.gpu?.load
        val gpuSub = buildList {
            t?.gpu?.name?.let { add(it) }
            t?.gpu?.temp?.let { add(String.format(Locale.getDefault(), "%.0f °C", it)) }
            val used = t?.gpu?.vramUsedMb
            val total = t?.gpu?.vramTotalMb
            if (used != null && total != null) add(String.format(Locale.getDefault(), "VRAM %.1f/%.1f GB", used / 1024, total / 1024))
        }.joinToString(" • ").ifEmpty { "Sensor de GPU indisponível" }

        val cpuSub = buildList {
            t?.cpu?.freqMhz?.let { add(String.format(Locale.getDefault(), "%.2f GHz", it / 1000)) }
            t?.cpu?.temp?.let { add(String.format(Locale.getDefault(), "%.0f °C", it)) }
            if ((t?.cpu?.cores ?: 0) > 0) add("${t?.cpu?.cores} threads")
        }.joinToString(" • ").ifEmpty { "—" }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            MetricCard("CPU", fmtPct(t?.cpu?.load), cpuSub, t?.cpu?.load?.let { (it / 100).toFloat() }, Modifier.weight(1f))
            MetricCard("GPU", fmtPct(gpuLoad), gpuSub, gpuLoad?.let { (it / 100).toFloat() }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            MetricCard(
                "RAM",
                if (t == null) "—" else String.format(Locale.getDefault(), "%.1f / %.1f GB", t.ram.usedGb, t.ram.totalGb),
                if (t == null) "—" else fmtPct(t.ram.percent) + " em uso",
                t?.ram?.percent?.let { (it / 100).toFloat() },
                Modifier.weight(1f),
            )
            MetricCard(
                "Disco",
                fmtPct(t?.disk?.percent),
                if (t == null) "—" else "L ${fmtRate(t.disk.readBps)} • G ${fmtRate(t.disk.writeBps)}",
                t?.disk?.percent?.let { (it / 100).toFloat() },
                Modifier.weight(1f),
            )
        }
        MetricCard(
            "Rede",
            if (t == null) "—" else "↓ ${fmtRate(t.net.downBps)}",
            if (t == null) "—" else "↑ ${fmtRate(t.net.upBps)}",
            null,
            Modifier.fillMaxWidth(),
        )

        // ---- Módulos ----
        Text("Módulos", color = Brand.Text, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            ModuleTile(
                ModuleIcons.Remote, "Touchpad e teclado", if (connected) "Mouse, atalhos e texto" else "Conecte-se ao PC",
                enabled = connected, modifier = Modifier.weight(1f), onClick = onOpenTouchpad,
            )
            ModuleTile(
                ModuleIcons.Gamepad, "Gamepad", if (connected) "Controles virtuais e volante" else "Conecte-se ao PC",
                enabled = connected, modifier = Modifier.weight(1f), onClick = onOpenGamepad,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            ModuleTile(
                ModuleIcons.Stream, "Streaming", if (connected) "Tela do PC com overlay" else "Conecte-se ao PC",
                enabled = connected, modifier = Modifier.weight(1f), onClick = onOpenStream,
            )
            ModuleTile(
                ModuleIcons.Files, "Mídia e arquivos", if (connected) "Pastas, envio e capturas" else "Conecte-se ao PC",
                enabled = connected, modifier = Modifier.weight(1f), onClick = onOpenMedia,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            ModuleTile(
                ModuleIcons.Perf, "Desempenho e ajustes", "Gráficos e configurações",
                enabled = true, modifier = Modifier.weight(1f), onClick = onOpenPerf,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        }
    }
}
