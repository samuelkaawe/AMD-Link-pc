package com.amdlink.lan.net

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.amdlink.lan.data.Transfer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicLong

/** Downloads (PC → celular, salvos em Download/AMDLink) e uploads (celular → PC) com progresso. */
class TransferManager(
    private val scope: CoroutineScope,
    private val api: FilesApi,
    private val context: Context,
) {
    private class Sink(val out: OutputStream, val finish: () -> Unit, val abort: () -> Unit, val where: String)

    private val _items = MutableStateFlow<List<Transfer>>(emptyList())
    val items: StateFlow<List<Transfer>> = _items.asStateFlow()
    private val ids = AtomicLong(1)

    private fun add(name: String, upload: Boolean): Long {
        val id = ids.getAndIncrement()
        _items.update { it + Transfer(id, name, upload) }
        return id
    }

    private fun patch(id: Long, f: (Transfer) -> Transfer) {
        _items.update { list -> list.map { if (it.id == id) f(it) else it } }
    }

    fun clearFinished() {
        _items.update { list -> list.filter { it.state == "running" } }
    }

    // ---------- download ----------
    fun download(root: String, path: String, name: String) {
        val id = add(name, upload = false)
        scope.launch(Dispatchers.IO) {
            var sink: Sink? = null
            try {
                api.openDownload(root, path).use { resp ->
                    if (!resp.isSuccessful) throw IOException("Erro ${resp.code} ao baixar")
                    val body = resp.body ?: throw IOException("Resposta vazia")
                    val total = body.contentLength()
                    patch(id) { it.copy(total = total) }
                    sink = openSink(name, resp.header("Content-Type"))
                    val s = sink!!
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastUi = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            s.out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 200) {
                                patch(id) { it.copy(done = done) }
                                lastUi = now
                            }
                        }
                    }
                    s.out.flush()
                    s.out.close()
                    s.finish()
                    patch(id) { it.copy(done = done, total = done, state = "done", msg = "Salvo em ${s.where}") }
                }
            } catch (e: Exception) {
                runCatching { sink?.out?.close() }
                runCatching { sink?.abort?.invoke() }
                patch(id) { it.copy(state = "error", msg = e.message ?: "Falha no download") }
            }
        }
    }

    private fun openSink(name: String, mime: String?): Sink {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safe)
                put(MediaStore.Downloads.MIME_TYPE, mime ?: "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AMDLink")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Não foi possível criar o arquivo em Downloads")
            val out = resolver.openOutputStream(uri) ?: throw IOException("Não foi possível gravar em Downloads")
            return Sink(
                out,
                finish = {
                    val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                },
                abort = { resolver.delete(uri, null, null) },
                where = "Downloads/AMDLink",
            )
        }
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        dir.mkdirs()
        var file = File(dir, safe)
        var n = 1
        while (file.exists()) {
            file = File(dir, "${file.nameWithoutExtension}_$n.${file.extension}".trimEnd('.'))
            n++
        }
        val f = file
        return Sink(FileOutputStream(f), finish = {}, abort = { f.delete() }, where = f.parent ?: "armazenamento do app")
    }

    // ---------- upload ----------
    fun upload(uris: List<Uri>, subdir: String = "") {
        val resolver = context.contentResolver
        uris.forEach { uri ->
            var name = "arquivo"
            var size = -1L
            try {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
            } catch (_: Exception) {
            }
            val id = add(name, upload = true)
            patch(id) { it.copy(total = size.coerceAtLeast(0)) }
            scope.launch(Dispatchers.IO) {
                try {
                    var lastUi = 0L
                    api.upload(
                        name = name, mime = resolver.getType(uri), size = size, subdir = subdir,
                        source = { resolver.openInputStream(uri) ?: throw IOException("Não foi possível ler o arquivo") },
                        onProgress = { done ->
                            val now = System.currentTimeMillis()
                            if (now - lastUi > 200) {
                                patch(id) { it.copy(done = done) }
                                lastUi = now
                            }
                        },
                    )
                    patch(id) { it.copy(done = it.total, state = "done", msg = "Enviado ao PC") }
                } catch (e: Exception) {
                    patch(id) { it.copy(state = "error", msg = e.message ?: "Falha no envio") }
                }
            }
        }
    }
}
