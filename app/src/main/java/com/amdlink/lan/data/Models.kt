package com.amdlink.lan.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val AppJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    encodeDefaults = true
}

@Serializable
data class CpuInfo(
    val load: Double = 0.0,
    @SerialName("freq_mhz") val freqMhz: Double? = null,
    val temp: Double? = null,
    val cores: Int = 0,
)

@Serializable
data class GpuInfo(
    val name: String? = null,
    val load: Double? = null,
    val temp: Double? = null,
    @SerialName("vram_used_mb") val vramUsedMb: Double? = null,
    @SerialName("vram_total_mb") val vramTotalMb: Double? = null,
)

@Serializable
data class RamInfo(
    @SerialName("used_gb") val usedGb: Double = 0.0,
    @SerialName("total_gb") val totalGb: Double = 0.0,
    val percent: Double = 0.0,
)

@Serializable
data class DiskInfo(
    val percent: Double = 0.0,
    @SerialName("read_bps") val readBps: Double = 0.0,
    @SerialName("write_bps") val writeBps: Double = 0.0,
)

@Serializable
data class NetInfo(
    @SerialName("down_bps") val downBps: Double = 0.0,
    @SerialName("up_bps") val upBps: Double = 0.0,
)

@Serializable
data class Telemetry(
    val host: String = "",
    val cpu: CpuInfo = CpuInfo(),
    val gpu: GpuInfo = GpuInfo(),
    val ram: RamInfo = RamInfo(),
    val disk: DiskInfo = DiskInfo(),
    val net: NetInfo = NetInfo(),
)

data class DiscoveredPc(val name: String, val host: String, val port: Int)

data class SavedPc(val name: String, val host: String, val port: Int, val token: String)
