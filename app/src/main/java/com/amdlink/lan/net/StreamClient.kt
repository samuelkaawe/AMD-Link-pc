package com.amdlink.lan.net

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.amdlink.lan.data.AppJson
import com.amdlink.lan.data.StreamSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.min

/** Cliente do canal /stream: recebe JPEGs, decodifica o mais recente e reconecta sozinho. */
class StreamClient(private val scope: CoroutineScope) {

    data class Stats(
        val fps: Int = 0,
        val mbps: Float = 0f,
        val rttMs: Long? = null,
        val encodeMs: Int = 0,
        val decodeMs: Int = 0,
        val frameW: Int = 0,
        val frameH: Int = 0,
    )

    data class MonitorInfo(val index: Int, val w: Int, val h: Int)

    private class CloseInfo(val httpCode: Int?, val message: String?)

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(ConnState.Disconnected)
    val state: StateFlow<ConnState> = _state.asStateFlow()

    private val _frame = MutableStateFlow<ImageBitmap?>(null)
    val frame: StateFlow<ImageBitmap?> = _frame.asStateFlow()

    private val _stats = MutableStateFlow(Stats())
    val stats: StateFlow<Stats> = _stats.asStateFlow()

    private val _monitors = MutableStateFlow<List<MonitorInfo>>(emptyList())
    val monitors: StateFlow<List<MonitorInfo>> = _monitors.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    @Volatile private var settings = StreamSettings()
    @Volatile private var socket: WebSocket? = null
    @Volatile private var rtt: Long? = null
    @Volatile private var lastEnc = 0
    @Volatile private var lastDec = 0
    @Volatile private var lastW = 0
    @Volatile private var lastH = 0
    private val frames = AtomicInteger(0)
    private val bytes = AtomicLong(0)
    private var loopJob: Job? = null

    fun start(target: LinkClient.Target, initial: StreamSettings) {
        stop()
        settings = initial
        _error.value = null
        val channel = Channel<ByteArray>(Channel.CONFLATED)
        loopJob = scope.launch(Dispatchers.IO) {
            val helpers = listOf(
                launch { decodeLoop(channel) },
                launch { statsLoop() },
            )
            try {
                runLoop(target, channel)
            } finally {
                helpers.forEach { it.cancel() }
                channel.close()
            }
        }
    }

    fun stop() {
        loopJob?.cancel()
        loopJob = null
        socket?.close(1000, "bye")
        socket = null
        _state.value = ConnState.Disconnected
        _frame.value = null
        _stats.value = Stats()
        _monitors.value = emptyList()
        rtt = null
    }

    fun configure(s: StreamSettings) {
        settings = s
        socket?.send(configJson(s))
    }

    private fun configJson(s: StreamSettings): String = buildJsonObject {
        put("t", "stream_config")
        put("fps", s.fps)
        put("scale", s.scale.toDouble())
        put("quality", s.quality)
        put("bitrate_kbps", s.bitrateMbps * 1000)
        put("monitor", s.monitor)
    }.toString()

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    private suspend fun runLoop(target: LinkClient.Target, channel: Channel<ByteArray>) {
        var attempt = 0
        while (currentCoroutineContext().isActive) {
            _state.value = if (attempt == 0) ConnState.Connecting else ConnState.Reconnecting
            val closed = CompletableDeferred<CloseInfo>()
            val pingRef = AtomicReference<Job?>(null)
            val opened = AtomicReference(false)
            val url = "ws://${target.host}:${target.port}/stream?token=" + URLEncoder.encode(target.token, "UTF-8")

            val ws = http.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    opened.set(true)
                    _state.value = ConnState.Connected
                    _error.value = null
                    webSocket.send(configJson(settings))
                    pingRef.set(scope.launch(Dispatchers.IO) {
                        while (isActive) {
                            webSocket.send(buildJsonObject {
                                put("t", "ping")
                                put("ts", nowMs())
                            }.toString())
                            delay(1000)
                        }
                    })
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleText(text)
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    this@StreamClient.bytes.addAndGet(bytes.size.toLong())
                    channel.trySend(bytes.toByteArray())
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(CloseInfo(null, if (reason.isBlank()) "Stream encerrado" else reason))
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

            rtt = null
            if (info.httpCode == 401 || info.httpCode == 403) {
                _error.value = "Pareamento inválido. Volte e pareie novamente."
                _state.value = ConnState.Disconnected
                return
            }
            _error.value = info.message ?: "Stream interrompido"
            if (opened.get()) attempt = 0
            attempt++
            _state.value = ConnState.Reconnecting
            delay(min(500L shl min(attempt, 4), 5000L))
        }
    }

    private fun handleText(text: String) {
        try {
            val obj = AppJson.parseToJsonElement(text).jsonObject
            when (obj["t"]?.jsonPrimitive?.content) {
                "pong" -> {
                    val ts = obj["ts"]?.jsonPrimitive?.longOrNull
                    if (ts != null) rtt = (nowMs() - ts).coerceAtLeast(0)
                }
                "stream_info" -> {
                    _monitors.value = obj["monitors"]?.jsonArray?.map {
                        val o = it.jsonObject
                        MonitorInfo(
                            o["index"]?.jsonPrimitive?.intOrNull ?: 1,
                            o["w"]?.jsonPrimitive?.intOrNull ?: 0,
                            o["h"]?.jsonPrimitive?.intOrNull ?: 0,
                        )
                    } ?: emptyList()
                    lastW = obj["frame_w"]?.jsonPrimitive?.intOrNull ?: 0
                    lastH = obj["frame_h"]?.jsonPrimitive?.intOrNull ?: 0
                }
                "stream_error" -> _error.value = obj["msg"]?.jsonPrimitive?.content ?: "Erro no stream"
            }
        } catch (_: Exception) {
        }
    }

    /** Decodifica só o quadro mais recente (CONFLATED): se o celular atrasar, descarta os velhos. */
    private suspend fun decodeLoop(channel: Channel<ByteArray>) {
        for (data in channel) {
            if (data.size <= 8) continue
            try {
                val hdr = ByteBuffer.wrap(data, 0, 8)
                hdr.int
                lastEnc = hdr.short.toInt() and 0xFFFF
                val t0 = System.nanoTime()
                val bmp = BitmapFactory.decodeByteArray(data, 8, data.size - 8) ?: continue
                lastDec = ((System.nanoTime() - t0) / 1_000_000).toInt()
                _frame.value = bmp.asImageBitmap()
                frames.incrementAndGet()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun statsLoop() {
        while (currentCoroutineContext().isActive) {
            delay(1000)
            val f = frames.getAndSet(0)
            val b = bytes.getAndSet(0)
            _stats.value = Stats(f, b * 8f / 1_000_000f, rtt, lastEnc, lastDec, lastW, lastH)
        }
    }
}
