package com.amdlink.lan.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Brand {
    val Bg = Color(0xFF0B0D10)
    val Surface = Color(0xFF14181F)
    val Border = Color(0xFF232A35)
    val Red = Color(0xFFED1C24)
    val Orange = Color(0xFFFF5A1F)
    val Text = Color(0xFFF2F4F7)
    val Muted = Color(0xFF8A94A6)
    val Good = Color(0xFF2ECC71)
    val Warn = Color(0xFFF5A623)
}

@Composable
fun AMDLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Brand.Red,
            onPrimary = Color.White,
            secondary = Brand.Orange,
            onSecondary = Color.White,
            background = Brand.Bg,
            onBackground = Brand.Text,
            surface = Brand.Surface,
            onSurface = Brand.Text,
            surfaceVariant = Brand.Surface,
            onSurfaceVariant = Brand.Muted,
            outline = Brand.Border,
        ),
        content = content,
    )
}
