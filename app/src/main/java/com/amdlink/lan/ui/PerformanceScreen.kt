package com.amdlink.lan.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel
import com.amdlink.lan.data.ServerSettings
import com.amdlink.lan.net.ConnState
import com.amdlink.lan.ui.theme.Brand
import kotlinx.coroutines.launch
import java.util.Locale

private const val WINDOW = 120

@Composable
fun LineChart(series: List<Pair<List<Float>, Color>>, maxY: Float?, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        for (i in 1..3) drawLine(Brand.Border, Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1f)
        val top = maxY ?: ((series.flatMap { it.first }.maxOrNull() ?: 1f).coerceAtLeast(1f) * 1.15f)
        series.forEach { (vals, color) ->
            if (vals.size >= 2) {
                val path = Path()
                val n = vals.size
                vals.forEachIndexed { i, v ->
                    val x = w * (WINDOW - n + i) / (WINDOW - 1f)
                    val y = h - (v.coerceIn(0f, top) / top) * h
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 3f))
            }
        }
    }
}

@Composable
private fun HistoryCard(title: String, now: String, series: List<Pair<List<Float>, Color>>, maxY: Float?) {
    BrandCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = Brand.Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(now, color = Brand.Text, fontWeight = FontWeight.Bold)
            }
            LineChart(series, maxY, Modifier.fillMaxWidth().height(72.dp))
        }
    }
}

@Composable
fun PerformanceScreen(vm: AppViewModel, onBack: () -> Unit) {
    val state by vm.client.state.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val interval by vm.telemetryMs.collectAsStateWithLifecycle()
    val sens by vm.sensitivity.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val last = history.lastOrNull()

    var server by remember { mutableStateOf<ServerSettings?>(null) }
    var nameField by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state) {
        if (state == ConnState.Connected) {
            try {
                val s = vm.files.serverSettings()
                server = s
                if (nameField.isEmpty()) nameField = s.serverName
            } catch (e: Exception) {
                message = e.message
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Brand.Text)
            }
            Text("Desempenho e ajustes", color = Brand.Text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            StatusPill(state, null)
        }

        HistoryCard("CPU", fmtPct(last?.cpu?.load), listOf(history.map { it.cpu.load.toFloat() } to Brand.Red), 100f)
        HistoryCard("GPU", fmtPct(last?.gpu?.load), listOf(history.map { (it.gpu.load ?: 0.0).toFloat() } to Brand.Orange), 100f)
        HistoryCard("RAM", fmtPct(last?.ram?.percent), listOf(history.map { it.ram.percent.toFloat() } to Color(0xFF3B82F6)), 100f)
        HistoryCard(
            "Rede (↓ vermelho • ↑ laranja)",
            if (last == null) "—" else "↓ ${fmtRate(last.net.downBps)}",
            listOf(
                history.map { (it.net.downBps / 1024).toFloat() } to Brand.Red,
                history.map { (it.net.upBps / 1024).toFloat() } to Brand.Orange,
            ),
            null,
        )
        HistoryCard(
            "Disco (leitura vermelho • gravação laranja)",
            if (last == null) "—" else "L ${fmtRate(last.disk.readBps)}",
            listOf(
                history.map { (it.disk.readBps / 1024).toFloat() } to Brand.Red,
                history.map { (it.disk.writeBps / 1024).toFloat() } to Brand.Orange,
            ),
            null,
        )

        // ---- ajustes do app ----
        Text("Ajustes do app", color = Brand.Text, fontWeight = FontWeight.SemiBold)
        BrandCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipRow(
                    "Atualização da telemetria",
                    listOf("0,5 s" to 500, "1 s" to 1000, "2 s" to 2000, "5 s" to 5000),
                    interval,
                ) { vm.setTelemetryInterval(it) }
                Text(
                    String.format(Locale.getDefault(), "Velocidade do mouse: %.1fx", sens),
                    color = Brand.Muted, style = MaterialTheme.typography.labelMedium,
                )
                Slider(value = sens, valueRange = 0.5f..4f, onValueChange = vm::setSensitivity)
            }
        }

        // ---- ajustes do servidor ----
        Text("Servidor (PC)", color = Brand.Text, fontWeight = FontWeight.SemiBold)
        BrandCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val s = server
                if (s == null) {
                    Text(
                        if (state == ConnState.Connected) "Carregando…" else "Conecte-se ao PC para ver os ajustes do servidor.",
                        color = Brand.Muted,
                    )
                } else {
                    OutlinedTextField(
                        value = nameField, onValueChange = { nameField = it.take(40) },
                        label = { Text("Nome do PC") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            enabled = nameField.isNotBlank() && nameField != s.serverName,
                            onClick = {
                                scope.launch {
                                    try {
                                        vm.files.updateServer(nameField.trim(), false)
                                        server = vm.files.serverSettings()
                                        message = "Nome atualizado."
                                    } catch (e: Exception) {
                                        message = e.message
                                    }
                                }
                            },
                        ) { Text("Salvar nome") }
                        OutlinedButton(
                            enabled = s.devices.size > 1,
                            onClick = {
                                scope.launch {
                                    try {
                                        val n = vm.files.updateServer(null, true)
                                        server = vm.files.serverSettings()
                                        message = "$n dispositivo(s) desvinculado(s)."
                                    } catch (e: Exception) {
                                        message = e.message
                                    }
                                }
                            },
                        ) { Text("Desparear outros") }
                    }
                    Text(
                        "Dispositivos pareados (${s.devices.size}): " + s.devices.joinToString(", "),
                        color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
                    )
                    Text("Envios: ${s.uploadDir}", color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
                    Text("Capturas: ${s.capturesDir}", color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Versão ${s.version}" + if (!s.video) " • gravação de clipes indisponível (instale opencv-python-headless)" else "",
                        color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
                    )
                }
                message?.let { Text(it, color = Brand.Warn, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Box(Modifier.height(8.dp))
    }
}
