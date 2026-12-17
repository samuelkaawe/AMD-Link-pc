package com.amdlink.lan.data

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
data class PadElement(
    val type: String,
    val x: Float,
    val y: Float,
    val size: Float = 1f,
    val visible: Boolean = true,
)

@Serializable
data class TiltConfig(
    val enabled: Boolean = false,
    /** Graus de esterçamento "batente a batente" (ex.: 180 = ±90° no celular gira o volante todo). */
    val rangeDeg: Float = 180f,
    val deadzoneDeg: Float = 2f,
    val invert: Boolean = false,
)

@Serializable
data class PadProfile(
    val id: String,
    val name: String,
    val elements: List<PadElement>,
    val tilt: TiltConfig = TiltConfig(),
    val opacity: Float = 0.85f,
)

@Serializable
data class ProfilesFile(val active: String, val profiles: List<PadProfile>)

data class StreamSettings(
    val fps: Int = 30,
    val scale: Float = 0.5f,
    val quality: Int = 60,
    val bitrateMbps: Int = 0,
    val monitor: Int = 1,
)

object PadTypes {
    val all = listOf("STICK_L", "STICK_R", "DPAD", "A", "B", "X", "Y", "LB", "RB", "LT", "RT", "START", "BACK", "L3", "R3")

    /** Tamanho base em dp (largura, altura). */
    fun baseSize(type: String): Pair<Float, Float> = when (type) {
        "STICK_L", "STICK_R" -> 150f to 150f
        "DPAD" -> 140f to 140f
        "A", "B", "X", "Y" -> 60f to 60f
        "LB", "RB", "LT", "RT" -> 84f to 46f
        else -> 56f to 34f
    }

    fun label(type: String): String = when (type) {
        "STICK_L" -> "Analógico esquerdo"
        "STICK_R" -> "Analógico direito"
        "DPAD" -> "Direcional"
        "LB" -> "Gatilho LB"
        "RB" -> "Gatilho RB"
        "LT" -> "Gatilho LT"
        "RT" -> "Gatilho RT"
        "START" -> "Start"
        "BACK" -> "Back"
        "L3" -> "L3 (clique do analógico)"
        "R3" -> "R3 (clique do analógico)"
        else -> "Botão $type"
    }
}

object DefaultProfiles {
    private fun el(type: String, x: Float, y: Float, size: Float = 1f, visible: Boolean = true) =
        PadElement(type, x, y, size, visible)

    fun xbox() = PadProfile(
        id = "xbox",
        name = "Padrão Xbox",
        elements = listOf(
            el("STICK_L", 0.13f, 0.58f), el("DPAD", 0.32f, 0.82f, 0.9f),
            el("STICK_R", 0.68f, 0.80f, 0.9f),
            el("A", 0.89f, 0.80f), el("B", 0.965f, 0.62f), el("X", 0.81f, 0.62f), el("Y", 0.89f, 0.44f),
            el("LB", 0.19f, 0.12f), el("RB", 0.81f, 0.12f), el("LT", 0.07f, 0.12f), el("RT", 0.93f, 0.12f),
            el("BACK", 0.44f, 0.91f), el("START", 0.56f, 0.91f),
            el("L3", 0.40f, 0.74f, visible = false), el("R3", 0.60f, 0.74f, visible = false),
        ),
    )

    fun racing() = PadProfile(
        id = "racing",
        name = "Corrida (inclinação)",
        elements = listOf(
            el("STICK_L", 0.13f, 0.58f, visible = false), el("DPAD", 0.32f, 0.82f, 0.9f, visible = false),
            el("STICK_R", 0.68f, 0.80f, 0.9f, visible = false),
            el("A", 0.88f, 0.28f), el("B", 0.95f, 0.46f), el("X", 0.81f, 0.46f), el("Y", 0.88f, 0.64f),
            el("LB", 0.10f, 0.50f, 1.1f), el("RB", 0.19f, 0.12f, visible = false),
            el("LT", 0.10f, 0.84f, 1.4f), el("RT", 0.90f, 0.84f, 1.4f),
            el("BACK", 0.44f, 0.91f), el("START", 0.56f, 0.91f),
            el("L3", 0.40f, 0.74f, visible = false), el("R3", 0.60f, 0.74f, visible = false),
        ),
        tilt = TiltConfig(enabled = true, rangeDeg = 180f, deadzoneDeg = 2f, invert = false),
    )

    fun file() = ProfilesFile(active = "xbox", profiles = listOf(xbox(), racing()))
}

fun wrapDeg(a: Float): Float {
    var v = a % 360f
    if (v > 180f) v -= 360f
    if (v < -180f) v += 360f
    return v
}

/** Converte a rotação do celular (graus em relação à calibração) em eixo -1..1. */
fun steerValue(delta: Float, t: TiltConfig): Float {
    val half = (t.rangeDeg / 2f).coerceAtLeast(5f)
    val dz = t.deadzoneDeg.coerceIn(0f, half - 1f)
    val a = abs(delta)
    if (a <= dz) return 0f
    val mag = ((a - dz) / (half - dz)).coerceAtMost(1f)
    val v = if (delta < 0) -mag else mag
    return if (t.invert) -v else v
}
