package com.gal4mac.core.localsend

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val LOCALSEND_PORT = 53317
const val LOCALSEND_GROUP = "224.0.0.167"

/** LocalSend v2 协议的设备信息。发送方带来的字段可能不全，所以全部有默认值。 */
@Serializable
data class DeviceInfo(
    val alias: String,
    val version: String = "2.0",
    val deviceModel: String? = null,
    val deviceType: String = "mobile",
    val fingerprint: String = "",
    val port: Int = LOCALSEND_PORT,
    val protocol: String = "http",
    val download: Boolean = false,
    val announce: Boolean? = null,
)

@Serializable
data class FileMeta(
    val id: String,
    val fileName: String,
    val size: Long = 0,
    val fileType: String = "",
    val sha256: String? = null,
)

@Serializable
data class PrepareUploadRequest(val info: DeviceInfo, val files: Map<String, FileMeta>)

@Serializable
data class PrepareUploadResponse(val sessionId: String, val files: Map<String, String>)

internal val protocolJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}
