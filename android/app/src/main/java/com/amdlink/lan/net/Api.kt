package com.amdlink.lan.net

import com.amdlink.lan.data.AppJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

sealed class PairResult {
    data class Ok(val token: String, val name: String) : PairResult()
    data class Fail(val message: String) : PairResult()
}

object Api {
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    suspend fun pair(host: String, port: Int, pin: String, device: String): PairResult =
        withContext(Dispatchers.IO) {
            try {
                val body = buildJsonObject {
                    put("pin", pin)
                    put("device", device)
                }.toString().toRequestBody("application/json".toMediaType())
                val req = Request.Builder().url("http://$host:$port/api/pair").post(body).build()
                client.newCall(req).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    when {
                        resp.isSuccessful -> {
                            val o = AppJson.parseToJsonElement(text).jsonObject
                            val token = o["token"]?.jsonPrimitive?.content
                            if (token == null) {
                                PairResult.Fail("Resposta inválida do servidor.")
                            } else {
                                PairResult.Ok(token, o["name"]?.jsonPrimitive?.content ?: host)
                            }
                        }
                        resp.code == 403 -> PairResult.Fail("PIN incorreto.")
                        resp.code == 429 -> PairResult.Fail("Muitas tentativas. Aguarde um minuto.")
                        else -> PairResult.Fail("Erro do servidor (${resp.code}).")
                    }
                }
            } catch (e: Exception) {
                PairResult.Fail("Não foi possível alcançar o PC em $host:$port.")
            }
        }
}
