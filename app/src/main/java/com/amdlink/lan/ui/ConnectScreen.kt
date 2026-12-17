package com.amdlink.lan.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel
import com.amdlink.lan.ui.theme.Brand

@Composable
fun ConnectScreen(vm: AppViewModel) {
    val discovered by vm.discovered.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    val error by vm.pairError.collectAsStateWithLifecycle()
    var host by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("AMD LINK LAN", color = Brand.Red, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text("Conectar ao PC", color = Brand.Text, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Abra o servidor no Windows e use \"Mostrar IP e PIN\" no ícone da bandeja do sistema.",
            color = Brand.Muted,
            style = MaterialTheme.typography.bodyMedium,
        )

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("PCs encontrados", color = Brand.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (scanning) CircularProgressIndicator(modifier = Modifier.padding(2.dp), strokeWidth = 2.dp)
            TextButton(onClick = vm::scan, enabled = !scanning) { Text("Buscar novamente") }
        }

        if (discovered.isEmpty() && !scanning) {
            Text(
                "Nenhum PC respondeu. Confira se celular e PC estão no mesmo Wi-Fi e se o firewall liberou o servidor, ou digite o IP abaixo.",
                color = Brand.Muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        discovered.forEach { pc ->
            BrandCard(Modifier.fillMaxWidth().clickable { host = "${pc.host}:${pc.port}" }) {
                Column(Modifier.padding(14.dp)) {
                    Text(pc.name, color = Brand.Text, fontWeight = FontWeight.SemiBold)
                    Text("${pc.host}:${pc.port}", color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        OutlinedTextField(
            value = host,
            onValueChange = { host = it },
            label = { Text("IP do PC (ex.: 192.168.0.10)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.filter(Char::isDigit).take(6) },
            label = { Text("PIN de 6 dígitos") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { Text(it, color = Brand.Red, style = MaterialTheme.typography.bodyMedium) }

        Button(
            onClick = { vm.pair(host, pin) },
            enabled = !pairing && host.isNotBlank() && pin.length == 6,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (pairing) "Pareando…" else "Parear e conectar")
        }
    }
}
