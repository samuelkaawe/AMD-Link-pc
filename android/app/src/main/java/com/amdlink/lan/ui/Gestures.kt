package com.amdlink.lan.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import com.amdlink.lan.net.LinkClient
import kotlin.math.abs

/** 1 dedo: mover • toque: clique • 2 dedos: rolar • toque com 2 dedos: botão direito. */
fun Modifier.touchpadGestures(client: LinkClient, sensitivity: State<Float>): Modifier =
    pointerInput(client) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val t0 = down.uptimeMillis
            var tLast = t0
            var travelled = 0f
            var maxPointers = 1
            var scrollPx = 0f
            do {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                if (pressed.size > maxPointers) maxPointers = pressed.size
                tLast = event.changes.maxOf { it.uptimeMillis }
                if (maxPointers >= 2) {
                    if (pressed.size >= 2) {
                        val dy = pressed.map { it.positionChange().y }.average().toFloat()
                        travelled += abs(dy)
                        scrollPx += dy
                        val ticks = (scrollPx / 28f).toInt()
                        if (ticks != 0) {
                            client.scroll(ticks)
                            scrollPx -= ticks * 28f
                        }
                    }
                } else if (pressed.size == 1) {
                    val d = pressed[0].positionChange()
                    travelled += abs(d.x) + abs(d.y)
                    if (d != Offset.Zero) {
                        val s = sensitivity.value
                        client.mouseMove(d.x * s, d.y * s)
                    }
                }
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })

            if (travelled < 14f && tLast - t0 < 260) {
                if (maxPointers >= 2) client.click("right") else client.click("left")
            }
        }
    }
