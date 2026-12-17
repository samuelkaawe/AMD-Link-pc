package com.amdlink.lan.ui

import java.util.Locale

fun fmtRate(bps: Double): String {
    val kb = bps / 1024.0
    return when {
        kb >= 1024.0 -> String.format(Locale.getDefault(), "%.1f MB/s", kb / 1024.0)
        kb >= 1.0 -> String.format(Locale.getDefault(), "%.0f KB/s", kb)
        else -> "0 KB/s"
    }
}

fun fmtPct(v: Double?): String = if (v == null) "—" else String.format(Locale.getDefault(), "%.0f%%", v)
