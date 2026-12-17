package com.amdlink.lan.net

import com.amdlink.lan.data.AppJson
import com.amdlink.lan.data.Telemetry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.add
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min
import kotlin.math.roundToInt

enum class ConnState { Disconnected, Connecting, Connected, Reconnecting }

data class GpStatus(val ok: Boolean, val msg: String)

class LinkClient(private val scope: CoroutineScope) {

    data class Target(val host: String, val port: Int, val token: String)

    private class CloseInfo(val httpCode: Int?, val message: String?)

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    private val _telemetry = MutableStateFlow<Telemetry?>(null)
    val telemetry: StateFlow<Telemetry?> = _telemetry.asStateFlow()

    private val _latency = MutableStateFlow<Long?>(null)
    val latencyMs: StateFlow<Long?> = _latency.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _authFailed = MutableStateFlow(false)
    val authFailed: StateFlow<Boolean> = _authFailed.asStateFlow()

    private val _gpStatus = MutableStateFlow<GpStatus?>(null)
    val gpStatus: StateFlow<GpStatus?> = _gpStatus.asStateFlow()

    @Volatile
    private var socket: WebSocket? = null

    @Volatile
    private var intervalMs = 1000

    /** Intervalo da telemetria enviada pelo PC (250–10000 ms). */
    fun setInterval(ms: Int) {
        intervalMs = ms.coerceIn(250, 10_000)
        send {
            put("t", "set_interval")
            put("ms", intervalMs)
        }
    }
    private var loopJob: Job? = null

    private val lock = Any()
    private var accX = 0f
    private var accY = 0f
    private var flushScheduled = false

    fun connect(target: Target) {
        disconnect()
        _authFailed.value = false
        _error.value = null
        loopJob = scope.launch(Dispatchers.IO) { runLoop(target) }
    }

    fun disconnect() {
        loopJob?.cancel()
        loopJob = null
        socket?.close(1000, "bye")
        socket = null
        _state.value = ConnState.Disconnected
        _latency.value = null
        _telemetry.value = null
        _gpStatus.value = null
    }

    private suspend fun runLoop(target: Target) {
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            _state.value = if (attempt == 0) ConnState.Connecting else ConnState.Reconnecting
            val closed = CompletableDeferred<CloseInfo>()
            val pingRef = AtomicReference<Job?>(null)
            val opened = AtomicReference(false)
            val url = "ws://${target.host}:${target.port}/ws?token=" + URLEncoder.encode(target.token, "UTF-8")

            val ws = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.set(true)
                    _state.value = ConnState.Connected
                    _error.value = null
                    webSocket.send(buildJsonObject {
                        put("t", "set_interval")
                        put("ms", intervalMs)
                    }.toString())
                    pingRef.set(scope.launch(Dispatchers.IO) {
                        while (isActive) {
                            webSocket.send(buildJsonObject {
                                put("t", "ping")
                                put("ts", nowMs())
                            }.toString())
                            delay(2000)
                        }
                    })
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleMessage(text)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(CloseInfo(null, if (reason.isBlank()) "Conexão encerrada" else reason))
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    closed.complete(CloseInfo(response?.code, t.message))
                }
            })
            socket = ws

            val info = try {
                closed.await()
            } finally {
                pingRef.get()?.cancel()
                ws.cancel()
                if (socket === ws) socket = null
            }

            _latency.value = null
            if (info.httpCode == 401 || info.httpCode == 403) {
                _authFailed.value = true
                _error.value = "Pareamento inválido ou revogado. Pareie novamente."
                _state.value = ConnState.Disconnected
                _telemetry.value = null
                return
            }
            _error.value = info.message ?: "Conexão perdida"
            if (opened.get()) attempt = 0
            attempt++
            _state.value = ConnState.Reconnecting
            delay(min(500L shl min(attempt, 4), 5000L))
        }
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    private fun handleMessage(text: String) {
        try {
            val obj = AppJson.parseToJsonElement(text).jsonObject
            when (obj["t"]?.jsonPrimitive?.content) {
                "telemetry" -> _telemetry.value = AppJson.decodeFromJsonElement(Telemetry.serializer(), obj)
                "pong" -> {
                    val ts = obj["ts"]?.jsonPrimitive?.longOrNull
                    if (ts != null) _latency.value = (nowMs() - ts).coerceAtLeast(0)
                }
                "gp_status" -> _gpStatus.value = GpStatus(
                    obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false,
                    obj["msg"]?.jsonPrimitive?.content ?: "",
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun send(build: JsonObjectBuilder.() -> Unit): Boolean {
        val s = socket ?: return false
        return s.send(buildJsonObject(build).toString())
    }

    // ---------- comandos de controle ----------

    /** Acumula deltas e envia em lotes (~8 ms) para suavizar o cursor e reduzir tráfego. */
    fun mouseMove(dx: Float, dy: Float) {
        synchronized(lock) {
            accX += dx
            accY += dy
            if (flushScheduled) return
            flushScheduled = true
        }
        scope.launch(Dispatchers.IO) {
            delay(8)
            flushMove()
        }
    }

    private fun flushMove() {
        val (sx, sy) = synchronized(lock) {
            val x = accX.roundToInt()
            val y = accY.roundToInt()
            accX -= x
            accY -= y
            flushScheduled = false
            x to y
        }
        if (sx != 0 || sy != 0) {
            send {
                put("t", "mouse_move")
                put("dx", sx)
                put("dy", sy)
            }
        }
    }

    fun click(button: String = "left", count: Int = 1) {
        send {
            put("t", "click")
            put("button", button)
            put("count", count)
        }
    }

    fun scroll(ticks: Int) {
        send {
            put("t", "scroll")
            put("dy", ticks)
        }
    }

    fun key(vararg keys: String) {
        send {
            put("t", "key")
            putJsonArray("keys") { keys.forEach { add(it) } }
        }
    }

    // ---------- gamepad virtual ----------
    fun gpProbe() {
        send { put("t", "gp_probe") }
    }

    fun gpReset() {
        send { put("t", "gp_reset") }
    }

    fun gpState(lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float, buttons: Set<String>) {
        send {
            put("t", "gp_state")
            put("lx", r3(lx))
            put("ly", r3(ly))
            put("rx", r3(rx))
            put("ry", r3(ry))
            put("lt", r3(lt))
            put("rt", r3(rt))
            putJsonArray("buttons") { buttons.forEach { add(it) } }
        }
    }

    private fun r3(v: Float): Double = (v * 1000).roundToInt() / 1000.0

    fun text(value: String) {
        if (value.isEmpty()) return
        send {
            put("t", "text")
            put("text", value)
        }
    }
}
