package com.amdlink.lan.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.amdlink.lan.net.ConnState
import com.amdlink.lan.ui.theme.Brand

@Composable
fun BrandCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier,
        color = Brand.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Brand.Border),
        content = content,
    )
}

@Composable
fun MetricCard(
    title: String,
    value: String,
    sub: String,
    progress: Float?,
    modifier: Modifier = Modifier,
) {
    BrandCard(modifier) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Brand.Muted, style = MaterialTheme.typography.labelMedium)
            Text(value, color = Brand.Text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (progress != null) {
                Box(
                    Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Brand.Border),
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(6.dp)
                            .clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(Brand.Red, Brand.Orange))),
                    )
                }
            }
            Text(sub, color = Brand.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2)
        }
    }
}

@Composable
fun StatusPill(state: ConnState, latencyMs: Long?) {
    val (color, label) = when (state) {
        ConnState.Connected -> Brand.Good to (if (latencyMs != null) "Conectado • $latencyMs ms" else "Conectado")
        ConnState.Connecting -> Brand.Warn to "Conectando…"
        ConnState.Reconnecting -> Brand.Warn to "Reconectando…"
        ConnState.Disconnected -> Brand.Muted to "Desconectado"
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Brand.Surface).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, color = Brand.Text, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun ModuleTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    BrandCard(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(Brand.Red, Brand.Orange))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = androidx.compose.ui.graphics.Color.White)
            }
            Text(title, color = Brand.Text, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

object ModuleIcons {
    val Remote = Icons.Filled.Mouse
    val Gamepad = Icons.Filled.Gamepad
    val Stream = Icons.Filled.Cast
    val Files = Icons.Filled.Folder
    val Perf = Icons.Filled.Speed
}

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))
