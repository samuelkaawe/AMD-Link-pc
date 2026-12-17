package com.amdlink.lan.net

import com.amdlink.lan.data.AppJson
import com.amdlink.lan.data.DiscoveredPc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

object Discovery {
    private const val PORT = 47801

    /** Envia broadcast UDP e coleta as respostas dos servidores na LAN. */
    suspend fun scan(totalMs: Long = 1600): List<DiscoveredPc> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, DiscoveredPc>()
        try {
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.soTimeout = 250
                val payload = "AMDLINK_DISCOVER".toByteArray()
                val dest = InetAddress.getByName("255.255.255.255")
                val end = System.currentTimeMillis() + totalMs
                var nextSend = 0L
                val buf = ByteArray(1024)
                while (System.currentTimeMillis() < end) {
                    val now = System.currentTimeMillis()
                    if (now >= nextSend) {
                        try {
                            sock.send(DatagramPacket(payload, payload.size, dest, PORT))
                        } catch (_: Exception) {
                        }
                        nextSend = now + 500
                    }
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val obj = AppJson.parseToJsonElement(String(pkt.data, 0, pkt.length)).jsonObject
                        if (obj["app"]?.jsonPrimitive?.content == "amdlink") {
                            val host = pkt.address.hostAddress
                            if (host != null) {
                                val port = obj["port"]?.jsonPrimitive?.intOrNull ?: 47800
                                val name = obj["name"]?.jsonPrimitive?.content ?: host
                                found["$host:$port"] = DiscoveredPc(name, host, port)
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
        found.values.toList()
    }
}
