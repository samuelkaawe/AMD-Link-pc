package com.amdlink.lan.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.amdlink.lan.AppViewModel
import com.amdlink.lan.data.ClipStatus
import com.amdlink.lan.data.DirListing
import com.amdlink.lan.data.FileEntry
import com.amdlink.lan.data.RootInfo
import com.amdlink.lan.net.ConnState
import com.amdlink.lan.ui.theme.Brand
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ViewItem(val root: String, val path: String, val name: String, val video: Boolean)

private fun fmtDate(sec: Long): String = SimpleDateFormat("dd/MM/yy HH:mm", Locale.getDefault()).format(Date(sec * 1000))

@Composable
fun MediaScreen(vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val state by vm.client.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var viewer by remember { mutableStateOf<ViewItem?>(null) }

    val open: (String, String, FileEntry) -> Unit = { root, path, e ->
        viewer = ViewItem(root, path, e.name, e.isVideo)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar", tint = Brand.Text)
                }
                Text("Mídia e arquivos", color = Brand.Text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                StatusPill(state, null)
            }
            TabRow(selectedTabIndex = tab, containerColor = Brand.Bg, contentColor = Brand.Orange) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Arquivos") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Capturas") })
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (tab == 0) FilesTab(vm, open) else CapturesTab(vm, open)
            }
            TransferBar(vm)
        }

        val v = viewer
        if (v != null) {
            BackHandler { viewer = null }
            val download = {
                vm.transfers.download(v.root, v.path, v.name)
                Toast.makeText(context, "Baixando ${v.name}…", Toast.LENGTH_SHORT).show()
            }
            if (v.video) {
                VideoViewer(vm.files, v.root, v.path, v.name, download) { viewer = null }
            } else {
                ImageViewer(vm.files, v.root, v.path, v.name, download) { viewer = null }
            }
        }
    }
}

@Composable
private fun FilesTab(vm: AppViewModel, onOpen: (String, String, FileEntry) -> Unit) {
    val api = vm.files
    var roots by remember { mutableStateOf<List<RootInfo>>(emptyList()) }
    var rootId by rememberSaveable { mutableStateOf<String?>(null) }
    var path by rememberSaveable { mutableStateOf("") }
    var listing by remember { mutableStateOf<DirListing?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.transfers.upload(uris)
    }

    LaunchedEffect(reload) {
        try {
            roots = api.roots()
            error = null
        } catch (e: Exception) {
            error = e.message
        }
    }
    LaunchedEffect(rootId, path, reload) {
        val id = rootId
        if (id == null) {
            listing = null
            return@LaunchedEffect
        }
        loading = true
        try {
            listing = api.list(id, path)
            error = null
        } catch (e: Exception) {
            error = e.message
            listing = null
        }
        loading = false
    }

    BackHandler(enabled = rootId != null) {
        if (path.isEmpty()) {
            rootId = null
        } else {
            path = listing?.parent ?: path.substringBeforeLast('/', "")
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Upload, contentDescription = null)
                Text("  Enviar ao PC")
            }
            IconButton(onClick = { reload++ }) { Icon(Icons.Filled.Refresh, contentDescription = "Atualizar", tint = Brand.Text) }
        }
        Text(
            if (rootId == null) "Pastas compartilhadas do PC" else (roots.firstOrNull { it.id == rootId }?.name ?: "") + "/" + path,
            color = Brand.Muted, style = MaterialTheme.typography.labelMedium,
        )
        error?.let { Text(it, color = Brand.Warn, style = MaterialTheme.typography.bodySmall) }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        val id = rootId
        if (id == null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(roots) { r ->
                    BrandCard(Modifier.fillMaxWidth().clickable { rootId = r.id; path = "" }) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Folder, contentDescription = null, tint = Brand.Orange)
                            Text("  ${r.name}", color = Brand.Text, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else {
            val entries = listing?.entries.orEmpty()
            if (entries.isEmpty() && !loading && error == null) {
                Text("Pasta vazia.", color = Brand.Muted)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(entries, key = { it.name }) { e ->
                    val full = if (path.isEmpty()) e.name else "$path/${e.name}"
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.Surface)
                            .clickable {
                                when {
                                    e.dir -> path = full
                                    e.isImage || e.isVideo -> onOpen(id, full, e)
                                    else -> vm.transfers.download(id, full, e.name)
                                }
                            }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (e.dir) {
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Folder, contentDescription = null, tint = Brand.Orange)
                            }
                        } else if (e.isImage || e.isVideo) {
                            RemoteThumb(api, id, full, e.mtime, e.isVideo, Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)))
                        } else {
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = Brand.Muted)
                            }
                        }
                        Column(Modifier.weight(1f).padding(start = 10.dp)) {
                            Text(e.name, color = Brand.Text, maxLines = 1)
                            Text(
                                if (e.dir) fmtDate(e.mtime) else "${fmtSize(e.size)} • ${fmtDate(e.mtime)}",
                                color = Brand.Muted, style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (!e.dir) {
                            IconButton(onClick = { vm.transfers.download(id, full, e.name) }) {
                                Icon(Icons.Filled.Download, contentDescription = "Baixar", tint = Brand.Text)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapturesTab(vm: AppViewModel, onOpen: (String, String, FileEntry) -> Unit) {
    val api = vm.files
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var status by remember { mutableStateOf(ClipStatus()) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun refresh() {
        try {
            items = api.list("captures", "").entries.filter { !it.dir }.sortedByDescending { it.mtime }
        } catch (e: Exception) {
            message = e.message
        }
    }

    LaunchedEffect(Unit) {
        refresh()
        try {
            status = api.captureStatus()
        } catch (_: Exception) {
        }
    }
    LaunchedEffect(status.recording) {
        while (status.recording) {
            delay(1000)
            try {
                status = api.captureStatus()
                if (!status.recording) {
                    status.error?.let { message = it }
                    refresh()
                }
            } catch (_: Exception) {
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onClick = {
                    scope.launch {
                        busy = true
                        message = null
                        try {
                            api.screenshot(vm.streamSettings.value.monitor)
                            refresh()
                        } catch (e: Exception) {
                            message = e.message
                        }
                        busy = false
                    }
                },
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null)
                Text("  Capturar tela")
            }
            if (!status.recording) {
                OutlinedButton(
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            busy = true
                            message = null
                            try {
                                api.clipStart(20, 0.75f, vm.streamSettings.value.monitor)
                                status = api.captureStatus()
                            } catch (e: Exception) {
                                message = e.message
                            }
                            busy = false
                        }
                    },
                ) {
                    Icon(Icons.Filled.Videocam, contentDescription = null)
                    Text("  Gravar clipe")
                }
            } else {
                Button(
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                api.clipStop()
                                status = ClipStatus()
                                refresh()
                            } catch (e: Exception) {
                                message = e.message
                            }
                            busy = false
                        }
                    },
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    val s = status.seconds.toInt()
                    Text(String.format(Locale.getDefault(), "  Parar %d:%02d", s / 60, s % 60))
                }
            }
        }
        Text("Clipes: 20 fps, 75% da resolução, até 2 minutos.", color = Brand.Muted, style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, color = Brand.Warn, style = MaterialTheme.typography.bodySmall) }

        if (items.isEmpty()) {
            Text("Nenhuma captura ainda.", color = Brand.Muted)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(110.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(items, key = { it.name }) { e ->
                Column(Modifier.clickable { onOpen("captures", e.name, e) }) {
                    RemoteThumb(
                        api, "captures", e.name, e.mtime, e.isVideo,
                        Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)),
                    )
                    Text(e.name, color = Brand.Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TransferBar(vm: AppViewModel) {
    val items by vm.transfers.items.collectAsStateWithLifecycle()
    if (items.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().background(Brand.Surface).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Transferências", color = Brand.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            TextButton(onClick = vm.transfers::clearFinished) { Text("Limpar concluídas") }
        }
        items.takeLast(3).forEach { t ->
            Column {
                Text(
                    (if (t.upload) "↑ " else "↓ ") + t.name + when (t.state) {
                        "done" -> "  •  ${t.msg}"
                        "error" -> "  •  ${t.msg}"
                        else -> if (t.total > 0) "  •  ${fmtSize(t.done)} / ${fmtSize(t.total)}" else ""
                    },
                    color = if (t.state == "error") Brand.Warn else Brand.Text,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2,
                )
                if (t.state == "running") {
                    if (t.total > 0) {
                        LinearProgressIndicator(progress = { (t.done.toFloat() / t.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}
