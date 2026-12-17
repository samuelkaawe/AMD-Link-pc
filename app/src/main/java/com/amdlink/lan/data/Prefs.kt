package com.amdlink.lan.data

import android.content.Context
import android.os.Build

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("amdlink", Context.MODE_PRIVATE)

    var saved: SavedPc?
        get() {
            val token = sp.getString("token", null) ?: return null
            val host = sp.getString("host", null) ?: return null
            return SavedPc(sp.getString("name", null) ?: host, host, sp.getInt("port", 47800), token)
        }
        set(value) {
            val e = sp.edit()
            if (value == null) {
                e.remove("token").remove("host").remove("port").remove("name")
            } else {
                e.putString("token", value.token).putString("host", value.host)
                    .putInt("port", value.port).putString("name", value.name)
            }
            e.apply()
        }

    val deviceName: String
        get() = sp.getString("device", null) ?: (Build.MODEL ?: "Android")

    var sensitivity: Float
        get() = sp.getFloat("sens", 1.6f)
        set(value) {
            sp.edit().putFloat("sens", value).apply()
        }

    var profilesJson: String?
        get() = sp.getString("profiles", null)
        set(value) {
            sp.edit().putString("profiles", value).apply()
        }

    var streamSettings: StreamSettings
        get() = StreamSettings(
            fps = sp.getInt("st_fps", 30),
            scale = sp.getFloat("st_scale", 0.5f),
            quality = sp.getInt("st_quality", 60),
            bitrateMbps = sp.getInt("st_bitrate", 0),
            monitor = sp.getInt("st_monitor", 1),
        )
        set(v) {
            sp.edit().putInt("st_fps", v.fps).putFloat("st_scale", v.scale).putInt("st_quality", v.quality)
                .putInt("st_bitrate", v.bitrateMbps).putInt("st_monitor", v.monitor).apply()
        }

    var telemetryMs: Int
        get() = sp.getInt("tele_ms", 1000)
        set(value) {
            sp.edit().putInt("tele_ms", value).apply()
        }
}
