package com.amdlink.lan.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel
import com.amdlink.lan.data.PadProfile
import com.amdlink.lan.data.PadTypes
import com.amdlink.lan.net.GamepadSender
import com.amdlink.lan.sensor.TiltSteering
import com.amdlink.lan.ui.theme.Brand
import java.util.Locale

@Composable
fun GamepadScreen(vm: AppViewModel, onBack: () -> Unit) {
    LandscapeImmersive()
    val context = LocalContext.current
    val file by vm.profiles.collectAsStateWithLifecycle()
    val profile = file.profiles.firstOrNull { it.id == file.active } ?: file.profiles.first()
    val gp by vm.client.gpStatus.collectAsStateWithLifecycle()
    val sender = vm.gamepad

    var edit by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) }

    val tilt = remember { TiltSteering(context, sender) }
    DisposableEffect(Unit) {
        sender.start()
        vm.client.gpProbe()
        onDispose {
            tilt.stop()
            sender.stop()
        }
    }
    LaunchedEffect(profile.tilt) { tilt.apply(profile.tilt) }

    Box(Modifier.fillMaxSize().background(Brand.Bg)) {
        GamepadLayer(
            profile = profile,
            sender = sender,
            editMode = edit,
            selected = selected,
            onSelect = { selected = it },
            onElementChange = { el ->
                vm.updateProfile(profile.copy(elements = profile.elements.map { if (it.type == el.type) el else it }))
            },
        )

        // ---- barra superior ----
        Surface(
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 4.dp),
            color = Brand.Surface.copy(alpha = 0.9f),
            shape = RoundedCornerShape(50),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Brand.Text)
                }
                Box {
                    TextButton(onClick = { menuOpen = true }) { Text("${profile.name} ▾", color = Brand.Text) }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        file.profiles.forEach { p ->
                            DropdownMenuItem(
                                text = { Text((if (p.id == profile.id) "✓ " else "") + p.name) },
                                onClick = { vm.selectProfile(p.id); selected = null; menuOpen = false },
                            )
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Novo perfil (cópia deste)") }, onClick = { menuOpen = false; dialog = "new" })
                        DropdownMenuItem(text = { Text("Renomear") }, onClick = { menuOpen = false; dialog = "rename" })
                        if (file.profiles.size > 1) {
                            DropdownMenuItem(
                                text = { Text("Excluir este perfil") },
                                onClick = { menuOpen = false; selected = null; vm.deleteActiveProfile() },
                            )
                        }
                    }
                }
                TextButton(onClick = { edit = !edit; selected = null }) {
                    Text(if (edit) "Concluir" else "Editar", color = Brand.Orange)
                }
                if (profile.tilt.enabled && tilt.available) {
                    TextButton(onClick = { tilt.calibrate() }) { Text("Calibrar", color = Brand.Text) }
                }
            }
        }

        // ---- avisos ----
        val status = gp
        if (status != null && !status.ok) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 56.dp).fillMaxWidth(0.5f),
                color = Brand.Red.copy(alpha = 0.9f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(status.msg, color = androidx.compose.ui.graphics.Color.White, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (profile.tilt.enabled && !edit) {
            SteerIndicator(tilt.steerDeg, tilt.steerNorm, Modifier.align(Alignment.TopCenter).padding(top = 56.dp))
        }

        if (edit) {
            EditorPanel(
                profile = profile,
                selected = selected,
                tiltAvailable = tilt.available,
                onChange = vm::updateProfile,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }

    when (dialog) {
        "new" -> NameDialog("Novo perfil", "", onDismiss = { dialog = null }) { name ->
            vm.addProfile(name)
            dialog = null
        }
        "rename" -> NameDialog("Renomear perfil", profile.name, onDismiss = { dialog = null }) { name ->
            vm.renameActiveProfile(name)
            dialog = null
        }
    }
}

@Composable
fun SteerIndicator(deg: Float, norm: Float, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            String.format(Locale.getDefault(), "Volante %+.0f°", deg),
            color = Brand.Text, style = MaterialTheme.typography.labelMedium,
        )
        Box(Modifier.width(160.dp).size(width = 160.dp, height = 6.dp).background(Brand.Border, RoundedCornerShape(3.dp))) {
            Box(
                Modifier
                    .offset(x = (76f + norm.coerceIn(-1f, 1f) * 76f).dp)
                    .size(width = 8.dp, height = 6.dp)
                    .background(Brand.Orange, RoundedCornerShape(3.dp)),
            )
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it.take(30) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun EditorPanel(
    profile: PadProfile,
    selected: String?,
    tiltAvailable: Boolean,
    onChange: (PadProfile) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.width(270.dp).fillMaxHeight(0.82f),
        color = Brand.Surface.copy(alpha = 0.96f),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("Editar layout", color = Brand.Text, fontWeight = FontWeight.Bold)
            Text("Arraste os controles; toque para selecionar.", color = Brand.Muted, style = MaterialTheme.typography.bodySmall)

            val el = profile.elements.firstOrNull { it.type == selected }
            if (el != null) {
                HorizontalDivider()
                Text(PadTypes.label(el.type), color = Brand.Orange, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Visível", color = Brand.Text, modifier = Modifier.weight(1f))
                    Switch(checked = el.visible, onCheckedChange = { v ->
                        onChange(profile.copy(elements = profile.elements.map { if (it.type == el.type) it.copy(visible = v) else it }))
                    })
                }
                Text(String.format(Locale.getDefault(), "Tamanho: %.0f%%", el.size * 100), color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
                Slider(value = el.size, valueRange = 0.5f..2.2f, onValueChange = { v ->
                    onChange(profile.copy(elements = profile.elements.map { if (it.type == el.type) it.copy(size = v) else it }))
                })
            }

            HorizontalDivider()
            Text("Volante por inclinação", color = Brand.Text, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (tiltAvailable) "Ativar" else "Sensor indisponível",
                    color = Brand.Text, modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = profile.tilt.enabled, enabled = tiltAvailable,
                    onCheckedChange = { onChange(profile.copy(tilt = profile.tilt.copy(enabled = it))) },
                )
            }
            Text(
                String.format(Locale.getDefault(), "Esterçamento total: %.0f° (±%.0f°)", profile.tilt.rangeDeg, profile.tilt.rangeDeg / 2),
                color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = profile.tilt.rangeDeg, valueRange = 30f..360f,
                onValueChange = { onChange(profile.copy(tilt = profile.tilt.copy(rangeDeg = it))) },
            )
            Text(
                String.format(Locale.getDefault(), "Zona morta: %.1f°", profile.tilt.deadzoneDeg),
                color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
            )
            Slider(
                value = profile.tilt.deadzoneDeg, valueRange = 0f..10f,
                onValueChange = { onChange(profile.copy(tilt = profile.tilt.copy(deadzoneDeg = it))) },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Inverter direção", color = Brand.Text, modifier = Modifier.weight(1f))
                Switch(
                    checked = profile.tilt.invert,
                    onCheckedChange = { onChange(profile.copy(tilt = profile.tilt.copy(invert = it))) },
                )
            }

            HorizontalDivider()
            Text(
                String.format(Locale.getDefault(), "Opacidade: %.0f%%", profile.opacity * 100),
                color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
            )
            Slider(value = profile.opacity, valueRange = 0.3f..1f, onValueChange = { onChange(profile.copy(opacity = it)) })
        }
    }
}
