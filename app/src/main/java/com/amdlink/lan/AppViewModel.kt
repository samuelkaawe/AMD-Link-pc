package com.amdlink.lan

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.amdlink.lan.data.AppJson
import com.amdlink.lan.data.DefaultProfiles
import com.amdlink.lan.data.DiscoveredPc
import com.amdlink.lan.data.PadProfile
import com.amdlink.lan.data.Prefs
import com.amdlink.lan.data.ProfilesFile
import com.amdlink.lan.data.SavedPc
import com.amdlink.lan.data.StreamSettings
import com.amdlink.lan.data.Telemetry
import com.amdlink.lan.net.Api
import com.amdlink.lan.net.Discovery
import com.amdlink.lan.net.FilesApi
import com.amdlink.lan.net.TransferManager
import com.amdlink.lan.net.GamepadSender
import com.amdlink.lan.net.LinkClient
import com.amdlink.lan.net.PairResult
import com.amdlink.lan.net.StreamClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)
    val client = LinkClient(viewModelScope)
    val stream = StreamClient(viewModelScope)
    val gamepad = GamepadSender(client, viewModelScope)
    val files = FilesApi { _saved.value?.let { LinkClient.Target(it.host, it.port, it.token) } }
    val transfers = TransferManager(viewModelScope, files, app)

    private val _saved = MutableStateFlow(prefs.saved)
    val saved: StateFlow<SavedPc?> = _saved.asStateFlow()

    private val _discovered = MutableStateFlow<List<DiscoveredPc>>(emptyList())
    val discovered: StateFlow<List<DiscoveredPc>> = _discovered.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _pairing = MutableStateFlow(false)
    val pairing: StateFlow<Boolean> = _pairing.asStateFlow()

    private val _pairError = MutableStateFlow<String?>(null)
    val pairError: StateFlow<String?> = _pairError.asStateFlow()

    private val _sensitivity = MutableStateFlow(prefs.sensitivity)
    val sensitivity: StateFlow<Float> = _sensitivity.asStateFlow()

    // ---------- desempenho ----------
    private val _history = MutableStateFlow<List<Telemetry>>(emptyList())
    val history: StateFlow<List<Telemetry>> = _history.asStateFlow()

    private val _telemetryMs = MutableStateFlow(prefs.telemetryMs)
    val telemetryMs: StateFlow<Int> = _telemetryMs.asStateFlow()

    fun setTelemetryInterval(ms: Int) {
        _telemetryMs.value = ms
        prefs.telemetryMs = ms
        client.setInterval(ms)
    }

    // ---------- streaming ----------
    private val _streamSettings = MutableStateFlow(prefs.streamSettings)
    val streamSettings: StateFlow<StreamSettings> = _streamSettings.asStateFlow()

    fun startStream() {
        val pc = _saved.value ?: return
        stream.start(LinkClient.Target(pc.host, pc.port, pc.token), _streamSettings.value)
    }

    fun stopStream() = stream.stop()

    fun updateStreamSettings(s: StreamSettings) {
        _streamSettings.value = s
        prefs.streamSettings = s
        stream.configure(s)
    }

    // ---------- perfis do gamepad ----------
    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<ProfilesFile> = _profiles.asStateFlow()
    private var saveJob: Job? = null

    private fun loadProfiles(): ProfilesFile {
        val json = prefs.profilesJson
        if (json != null) {
            try {
                val f = AppJson.decodeFromString(ProfilesFile.serializer(), json)
                if (f.profiles.isNotEmpty()) {
                    return f.copy(active = if (f.profiles.any { it.id == f.active }) f.active else f.profiles[0].id)
                }
            } catch (_: Exception) {
            }
        }
        return DefaultProfiles.file()
    }

    /** Atualiza na hora e grava em disco com um pequeno atraso (arrastar controles gera muitas mudanças). */
    private fun commitProfiles(f: ProfilesFile) {
        _profiles.value = f
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(400)
            prefs.profilesJson = AppJson.encodeToString(ProfilesFile.serializer(), f)
        }
    }

    fun activeProfile(): PadProfile {
        val f = _profiles.value
        return f.profiles.firstOrNull { it.id == f.active } ?: f.profiles.first()
    }

    fun selectProfile(id: String) {
        val f = _profiles.value
        if (f.profiles.any { it.id == id }) commitProfiles(f.copy(active = id))
    }

    fun updateProfile(p: PadProfile) {
        val f = _profiles.value
        commitProfiles(f.copy(profiles = f.profiles.map { if (it.id == p.id) p else it }))
    }

    fun addProfile(name: String) {
        val f = _profiles.value
        val copy = activeProfile().copy(id = UUID.randomUUID().toString(), name = name.trim().ifEmpty { "Perfil" })
        commitProfiles(f.copy(active = copy.id, profiles = f.profiles + copy))
    }

    fun renameActiveProfile(name: String) {
        updateProfile(activeProfile().copy(name = name.trim().ifEmpty { "Perfil" }))
    }

    fun deleteActiveProfile() {
        val f = _profiles.value
        if (f.profiles.size <= 1) return
        val rest = f.profiles.filter { it.id != f.active }
        commitProfiles(f.copy(active = rest.first().id, profiles = rest))
    }

    init {
        client.setInterval(prefs.telemetryMs)
        viewModelScope.launch {
            client.telemetry.collect { t ->
                if (t != null) _history.value = (_history.value + t).takeLast(120)
            }
        }
        val pc = prefs.saved
        if (pc != null) connect(pc) else scan()
    }

    private fun connect(pc: SavedPc) {
        client.connect(LinkClient.Target(pc.host, pc.port, pc.token))
    }

    fun reconnect() {
        _saved.value?.let { connect(it) }
    }

    fun disconnect() = client.disconnect()

    fun forget() {
        client.disconnect()
        prefs.saved = null
        _saved.value = null
        _pairError.value = null
        scan()
    }

    fun scan() {
        if (_scanning.value) return
        viewModelScope.launch {
            _scanning.value = true
            _discovered.value = Discovery.scan()
            _scanning.value = false
        }
    }

    fun pair(hostInput: String, pin: String) {
        val parsed = parseHost(hostInput)
        if (parsed == null) {
            _pairError.value = "Informe o IP do PC (ex.: 192.168.0.10)."
            return
        }
        if (pin.trim().length != 6) {
            _pairError.value = "O PIN tem 6 dígitos."
            return
        }
        val (host, port) = parsed
        viewModelScope.launch {
            _pairing.value = true
            _pairError.value = null
            when (val r = Api.pair(host, port, pin.trim(), prefs.deviceName)) {
                is PairResult.Ok -> {
                    val pc = SavedPc(r.name, host, port, r.token)
                    prefs.saved = pc
                    _saved.value = pc
                    connect(pc)
                }
                is PairResult.Fail -> _pairError.value = r.message
            }
            _pairing.value = false
        }
    }

    fun setSensitivity(value: Float) {
        _sensitivity.value = value
        prefs.sensitivity = value
    }

    private fun parseHost(input: String): Pair<String, Int>? {
        val s = input.trim()
        if (s.isEmpty()) return null
        val parts = s.split(":")
        val host = parts[0].trim()
        if (host.isEmpty()) return null
        val port = if (parts.size > 1) parts[1].trim().toIntOrNull() else 47800
        if (port == null || port !in 1..65535) return null
        return host to port
    }
}
