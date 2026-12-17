package com.amdlink.lan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel
import com.amdlink.lan.ui.theme.Brand
import kotlin.math.abs

private data class Shortcut(val label: String, val keys: List<String>)

private val SHORTCUTS = listOf(
    Shortcut("Ctrl+C", listOf("ctrl", "c")),
    Shortcut("Ctrl+V", listOf("ctrl", "v")),
    Shortcut("Ctrl+X", listOf("ctrl", "x")),
    Shortcut("Ctrl+Z", listOf("ctrl", "z")),
    Shortcut("Ctrl+A", listOf("ctrl", "a")),
    Shortcut("Alt+Tab", listOf("alt", "tab")),
    Shortcut("Win", listOf("win")),
    Shortcut("Win+D", listOf("win", "d")),
    Shortcut("Esc", listOf("esc")),
    Shortcut("Enter", listOf("enter")),
    Shortcut("⌫", listOf("backspace")),
    Shortcut("Del", listOf("delete")),
    Shortcut("F11", listOf("f11")),
    Shortcut("Vol −", listOf("volume_down")),
    Shortcut("Vol +", listOf("volume_up")),
    Shortcut("Mudo", listOf("volume_mute")),
    Shortcut("⏮", listOf("prev")),
    Shortcut("⏯", listOf("play_pause")),
    Shortcut("⏭", listOf("next")),
)

@Composable
fun TouchpadScreen(vm: AppViewModel, onBack: () -> Unit) {
    val client = vm.client
    val state by client.state.collectAsStateWithLifecycle()
    val latency by client.latencyMs.collectAsStateWithLifecycle()
    val sens by vm.sensitivity.collectAsStateWithLifecycle()
    val sensNow = rememberUpdatedState(sens)
    var text by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Brand.Text) }
            Text("Controle remoto", color = Brand.Text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            StatusPill(state, latency)
        }

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brand.Surface)
                .border(1.dp, Brand.Border, RoundedCornerShape(20.dp))
                .touchpadGestures(client, sensNow),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Touchpad\n1 dedo: mover • toque: clique\n2 dedos: rolar • toque: botão direito",
                color = Brand.Muted,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { client.click("left") }, modifier = Modifier.weight(1f)) { Text("Clique esq.") }
            OutlinedButton(onClick = { client.click("right") }, modifier = Modifier.weight(1f)) { Text("Clique dir.") }
            OutlinedButton(onClick = { client.click("left", 2) }, modifier = Modifier.weight(1f)) { Text("Duplo") }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Velocidade", color = Brand.Muted, style = MaterialTheme.typography.labelMedium)
            Slider(value = sens, onValueChange = vm::setSensitivity, valueRange = 0.5f..4f, modifier = Modifier.weight(1f))
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(SHORTCUTS) { sc ->
                AssistChip(onClick = { client.key(*sc.keys.toTypedArray()) }, label = { Text(sc.label) })
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Digitar no PC…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    client.text(text)
                    text = ""
                }),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = {
                client.text(text)
                text = ""
            }, enabled = text.isNotEmpty()) { Text("Enviar") }
        }
    }
}
