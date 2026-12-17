package com.amdlink.lan.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class FileEntry(
    val name: String,
    val dir: Boolean = false,
    val size: Long = 0,
    val mtime: Long = 0,
    val mime: String = "",
) {
    val isImage get() = mime.startsWith("image/")
    val isVideo get() = mime.startsWith("video/")
}

@Serializable
data class DirListing(
    val root: String = "",
    val path: String = "",
    val parent: String? = null,
    val entries: List<FileEntry> = emptyList(),
)

@Serializable
data class RootInfo(val id: String, val name: String)

@Serializable
data class RootsResponse(val roots: List<RootInfo> = emptyList())

@Serializable
data class CaptureResult(val name: String = "", val root: String = "captures", val path: String = "")

@Serializable
data class ClipStatus(
    val recording: Boolean = false,
    val seconds: Double = 0.0,
    val name: String? = null,
    val error: String? = null,
)

@Serializable
data class ServerSettings(
    @SerialName("server_name") val serverName: String = "",
    val version: String = "",
    @SerialName("upload_dir") val uploadDir: String = "",
    @SerialName("captures_dir") val capturesDir: String = "",
    val devices: List<String> = emptyList(),
    val video: Boolean = false,
)

data class Transfer(
    val id: Long,
    val name: String,
    val upload: Boolean,
    val done: Long = 0,
    val total: Long = 0,
    val state: String = "running", // running | done | error
    val msg: String = "",
)
