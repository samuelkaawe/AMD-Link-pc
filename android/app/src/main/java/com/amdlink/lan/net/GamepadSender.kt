package com.amdlink.lan.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Mantém o estado do gamepad virtual e o envia ao PC (≈60 Hz quando muda, keep-alive a cada 1 s). */
class GamepadSender(private val client: LinkClient, private val scope: CoroutineScope) {

    private data class Snap(
        val lx: Int, val ly: Int, val rx: Int, val ry: Int, val lt: Int, val rt: Int,
        val buttons: Set<String>,
    )

    private val lock = Any()
    private var lx = 0f
    private var ly = 0f
    private var rx = 0f
    private var ry = 0f
    private var lt = 0f
    private var rt = 0f
    private var tilt: Float? = null
    private val buttons = mutableSetOf<String>()
    private var job: Job? = null

    fun setLeftStick(x: Float, y: Float) {
        synchronized(lock) {
            lx = x
            ly = y
        }
    }

    fun setRightStick(x: Float, y: Float) {
        synchronized(lock) {
            rx = x
            ry = y
        }
    }

    fun setTrigger(left: Boolean, value: Float) {
        synchronized(lock) {
            if (left) lt = value else rt = value
        }
    }

    fun setButton(name: String, down: Boolean) {
        synchronized(lock) {
            if (down) buttons.add(name) else buttons.remove(name)
        }
    }

    /** Quando não nulo, substitui o eixo X do analógico esquerdo (volante por inclinação). */
    fun setTilt(value: Float?) {
        synchronized(lock) { tilt = value }
    }

    private fun snapshot(): Snap = synchronized(lock) {
        fun q(v: Float) = (v * 1000).roundToInt()
        Snap(q(tilt ?: lx), q(ly), q(rx), q(ry), q(lt), q(rt), buttons.toSet())
    }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            var last: Snap? = null
            var lastSentAt = 0L
            while (isActive) {
                val s = snapshot()
                val now = System.currentTimeMillis()
                if (s != last || now - lastSentAt > 1000) {
                    client.gpState(
                        s.lx / 1000f, s.ly / 1000f, s.rx / 1000f, s.ry / 1000f,
                        s.lt / 1000f, s.rt / 1000f, s.buttons,
                    )
                    last = s
                    lastSentAt = now
                }
                delay(16)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        synchronized(lock) {
            lx = 0f; ly = 0f; rx = 0f; ry = 0f; lt = 0f; rt = 0f
            tilt = null
            buttons.clear()
        }
        client.gpReset()
    }
}
