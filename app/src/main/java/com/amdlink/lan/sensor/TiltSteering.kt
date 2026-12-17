package com.amdlink.lan.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.amdlink.lan.data.TiltConfig
import com.amdlink.lan.data.steerValue
import com.amdlink.lan.data.wrapDeg
import com.amdlink.lan.net.GamepadSender
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Volante por inclinação: mede a rotação do celular no plano da tela (gravidade em X/Y),
 * funciona igual em qualquer orientação. Girar no sentido horário = esterçar para a direita.
 */
class TiltSteering(context: Context, private val sender: GamepadSender) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor: Sensor? =
        manager.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    val available: Boolean get() = sensor != null

    var steerDeg by mutableStateOf(0f)
        private set
    var steerNorm by mutableStateOf(0f)
        private set

    @Volatile private var cfg = TiltConfig()
    private var zero: Float? = null
    private var smooth: Float? = null
    private var running = false

    fun apply(config: TiltConfig) {
        cfg = config
        if (config.enabled && available) {
            if (!running) start()
        } else if (running) {
            stop()
        } else {
            sender.setTilt(null)
        }
    }

    private fun start() {
        val s = sensor ?: return
        manager.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
        running = true
    }

    fun calibrate() {
        zero = smooth
    }

    fun stop() {
        manager.unregisterListener(this)
        running = false
        zero = null
        smooth = null
        steerDeg = 0f
        steerNorm = 0f
        sender.setTilt(null)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val ax = event.values[0]
        val ay = event.values[1]
        if (hypot(ax, ay) < 3f) return // celular deitado: ângulo indefinido
        val raw = Math.toDegrees(atan2(ay.toDouble(), ax.toDouble())).toFloat()
        val prev = smooth
        val sm = if (prev == null) raw else wrapDeg(prev + wrapDeg(raw - prev) * 0.35f)
        smooth = sm
        val z = zero ?: sm.also { zero = it }
        val delta = wrapDeg(sm - z)
        val norm = steerValue(delta, cfg)
        steerDeg = delta
        steerNorm = norm
        sender.setTilt(norm)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
