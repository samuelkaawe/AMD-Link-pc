package com.amdlink.lan.net

import com.amdlink.lan.data.AppJson
import com.amdlink.lan.data.CaptureResult
import com.amdlink.lan.data.ClipStatus
import com.amdlink.lan.data.DirListing
import com.amdlink.lan.data.RootInfo
import com.amdlink.lan.data.RootsResponse
import com.amdlink.lan.data.ServerSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

class ApiException(message: String) : Exception(message)

/** Cliente HTTP dos endpoints /api/files, /api/capture e /api/settings do servidor. */
class FilesApi(private val targetProvider: () -> LinkClient.Target?) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    // transferências longas: sem limite de escrita e leitura generosa
    private val transferHttp = http.newBuilder()
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private fun target(): LinkClient.Target = targetProvider() ?: throw ApiException("Nenhum PC pareado.")

    private fun url(path: String, params: Map<String, String> = emptyMap(), withToken: Boolean = false): HttpUrl {
        val t = target()
        val b = HttpUrl.Builder().scheme("http").host(t.host).port(t.port).addPathSegments(path.trimStart('/'))
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        if (withToken) b.addQueryParameter("token", t.token)
        return b.build()
    }

    private fun request(url: HttpUrl, method: String = "GET", body: RequestBody? = null): Request =
        Request.Builder().url(url).header("Authorization", "Bearer ${target().token}")
            .method(method, if (method == "GET") null else (body ?: "".toRequestBody())).build()

    private fun errorMessage(code: Int, body: String): String {
        val detail = try {
            AppJson.parseToJsonElement(body).jsonObject["detail"]?.jsonPrimitive?.content
        } catch (_: Exception) {
            null
        }
        return detail ?: when (code) {
            401 -> "Não autorizado. Pareie novamente."
            404 -> "Não encontrado."
            else -> "Erro do servidor ($code)."
        }
    }

    private suspend fun <T> call(req: Request, parse: (String) -> T): T = withContext(Dispatchers.IO) {
        try {
            http.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw ApiException(errorMessage(r.code, text))
                parse(text)
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException("Falha de rede: ${e.message ?: "sem resposta do PC"}")
        }
    }

    // ---------- arquivos ----------
    suspend fun roots(): List<RootInfo> =
        call(request(url("api/files/roots"))) { AppJson.decodeFromString(RootsResponse.serializer(), it).roots }

    suspend fun list(root: String, path: String): DirListing =
        call(request(url("api/files/list", mapOf("root" to root, "path" to path)))) {
            AppJson.decodeFromString(DirListing.serializer(), it)
        }

    /** URL direta (com token) para players como o VideoView, que não permitem cabeçalhos. */
    fun mediaUrl(root: String, path: String): String =
        url("api/files/download", mapOf("root" to root, "path" to path, "inline" to "1"), withToken = true).toString()

    suspend fun thumb(root: String, path: String, size: Int = 256): ByteArray? = withContext(Dispatchers.IO) {
        try {
            http.newCall(request(url("api/files/thumb", mapOf("root" to root, "path" to path, "size" to "$size")))).execute()
                .use { r -> if (r.isSuccessful) r.body?.bytes() else null }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun bytes(root: String, path: String): ByteArray = withContext(Dispatchers.IO) {
        try {
            http.newCall(request(url("api/files/download", mapOf("root" to root, "path" to path)))).execute().use { r ->
                if (!r.isSuccessful) throw ApiException(errorMessage(r.code, ""))
                r.body?.bytes() ?: throw ApiException("Resposta vazia.")
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException("Falha de rede: ${e.message ?: "sem resposta do PC"}")
        }
    }

    /** Abre o download (chamar em thread IO e fechar a Response). */
    fun openDownload(root: String, path: String): Response =
        transferHttp.newCall(request(url("api/files/download", mapOf("root" to root, "path" to path)))).execute()

    suspend fun upload(
        name: String,
        mime: String?,
        size: Long,
        subdir: String,
        source: () -> InputStream,
        onProgress: (Long) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val fileBody = object : RequestBody() {
            override fun contentType() = (mime ?: "application/octet-stream").toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                source().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                        total += n
                        onProgress(total)
                    }
                }
            }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("subdir", subdir)
            .addFormDataPart("file", name, fileBody)
            .build()
        try {
            transferHttp.newCall(request(url("api/files/upload"), "POST", body)).execute().use { r ->
                if (!r.isSuccessful) throw ApiException(errorMessage(r.code, r.body?.string().orEmpty()))
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw ApiException("Falha de rede: ${e.message ?: "sem resposta do PC"}")
        }
    }

    // ---------- capturas ----------
    suspend fun screenshot(monitor: Int = 1): CaptureResult =
        call(request(url("api/capture/screenshot", mapOf("monitor" to "$monitor")), "POST")) {
            AppJson.decodeFromString(CaptureResult.serializer(), it)
        }

    suspend fun clipStart(fps: Int = 20, scale: Float = 0.75f, monitor: Int = 1): CaptureResult {
        val body = buildJsonObject {
            put("fps", fps)
            put("scale", scale.toDouble())
            put("monitor", monitor)
        }.toString().toRequestBody("application/json".toMediaType())
        return call(request(url("api/capture/clip/start"), "POST", body)) {
            AppJson.decodeFromString(CaptureResult.serializer(), it)
        }
    }

    suspend fun clipStop(): CaptureResult =
        call(request(url("api/capture/clip/stop"), "POST")) { AppJson.decodeFromString(CaptureResult.serializer(), it) }

    suspend fun captureStatus(): ClipStatus =
        call(request(url("api/capture/status"))) { AppJson.decodeFromString(ClipStatus.serializer(), it) }

    // ---------- ajustes do servidor ----------
    suspend fun serverSettings(): ServerSettings =
        call(request(url("api/settings"))) { AppJson.decodeFromString(ServerSettings.serializer(), it) }

    suspend fun updateServer(name: String?, revokeOthers: Boolean): Int {
        val body = buildJsonObject {
            if (name != null) put("server_name", name)
            put("revoke_others", revokeOthers)
        }.toString().toRequestBody("application/json".toMediaType())
        return call(request(url("api/settings"), "POST", body)) {
            AppJson.parseToJsonElement(it).jsonObject["revoked"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        }
    }
}
