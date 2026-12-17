package com.amdlink.lan.ui

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.amdlink.lan.net.FilesApi
import com.amdlink.lan.ui.theme.Brand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

object ThumbCache {
    val cache = LruCache<String, ImageBitmap>(120)
}

/** Miniatura gerada pelo PC; mostra ícone se o arquivo não tiver miniatura. */
@Composable
fun RemoteThumb(api: FilesApi, root: String, path: String, version: Long, video: Boolean, modifier: Modifier = Modifier) {
    val key = "$root|$path|$version"
    var bmp by remember(key) { mutableStateOf(ThumbCache.cache.get(key)) }
    var failed by remember(key) { mutableStateOf(false) }
    LaunchedEffect(key) {
        if (bmp == null) {
            val bytes = api.thumb(root, path)
            val decoded = if (bytes == null) null else withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
            if (decoded != null) {
                ThumbCache.cache.put(key, decoded)
                bmp = decoded
            } else {
                failed = true
            }
        }
    }
    Box(modifier.background(Brand.Border), contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(b, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else if (failed) {
            Icon(if (video) Icons.Filled.Movie else Icons.Filled.InsertDriveFile, contentDescription = null, tint = Brand.Muted)
        }
    }
}

/** Visualizador de foto em tela cheia com zoom por pinça e arrasto. */
@Composable
fun ImageViewer(api: FilesApi, root: String, path: String, name: String, onDownload: () -> Unit, onClose: () -> Unit) {
    var bmp by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    var scale by remember(path) { mutableFloatStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(path) {
        try {
            val data = api.bytes(root, path)
            bmp = withContext(Dispatchers.Default) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 2600 || bounds.outHeight / sample > 2600) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(data, 0, data.size, opts)?.asImageBitmap()
            } ?: throw IllegalStateException("Formato de imagem não suportado")
        } catch (e: Exception) {
            error = e.message ?: "Falha ao abrir a imagem"
        }
    }

    ViewerFrame(name, onDownload, onClose) {
        val b = bmp
        when {
            b != null -> Image(
                b, contentDescription = name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .pointerInput(path) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            offset = if (scale <= 1f) Offset.Zero else offset + pan
                        }
                    }
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            )
            error != null -> Text(error ?: "", color = Brand.Warn, modifier = Modifier.padding(24.dp))
            else -> CircularProgressIndicator()
        }
    }
}

/** Reprodutor de vídeo (VideoView) lendo direto do PC com suporte a Range. */
@Composable
fun VideoViewer(api: FilesApi, root: String, path: String, name: String, onDownload: () -> Unit, onClose: () -> Unit) {
    var error by remember(path) { mutableStateOf<String?>(null) }
    val url = remember(path) { api.mediaUrl(root, path) }
    var holder by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(path) { onDispose { holder?.stopPlayback() } }

    ViewerFrame(name, onDownload, onClose) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                VideoView(ctx).also { vv ->
                    val mc = MediaController(ctx)
                    mc.setAnchorView(vv)
                    vv.setMediaController(mc)
                    vv.setOnPreparedListener { it.isLooping = false; vv.start() }
                    vv.setOnErrorListener { _, _, _ ->
                        error = "Não foi possível reproduzir este vídeo (formato/codec). Use Baixar."
                        true
                    }
                    vv.setVideoURI(Uri.parse(url))
                    holder = vv
                }
            },
        )
        error?.let { Text(it, color = Brand.Warn, modifier = Modifier.padding(24.dp)) }
    }
}

@Composable
private fun ViewerFrame(name: String, onDownload: () -> Unit, onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        content()
        Row(
            Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).align(Alignment.TopCenter),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, contentDescription = "Fechar", tint = Color.White) }
            Text(name, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.weight(1f))
            IconButton(onClick = onDownload) { Icon(Icons.Filled.Download, contentDescription = "Baixar", tint = Color.White) }
        }
    }
}

fun fmtSize(bytes: Long): String {
    val kb = bytes / 1024.0
    return when {
        kb >= 1024 * 1024 -> String.format(Locale.getDefault(), "%.2f GB", kb / 1024 / 1024)
        kb >= 1024 -> String.format(Locale.getDefault(), "%.1f MB", kb / 1024)
        kb >= 1 -> String.format(Locale.getDefault(), "%.0f KB", kb)
        else -> "$bytes B"
    }
}
