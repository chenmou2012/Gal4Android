package com.gal4mac.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Galgame 引擎类型，与 Gal4Mac 的 EngineType 保持同样的原始值，方便共享库文件。 */
@Serializable
enum class EngineType(val displayName: String) {
    @SerialName("Unity") UNITY("Unity"),
    @SerialName("SiglusEngine") SIGLUS("SiglusEngine"),
    @SerialName("KiriKiri") KIRIKIRI("KiriKiri / KAG"),
    @SerialName("TyranoScript") TYRANO_SCRIPT("TyranoScript"),
    @SerialName("Ren'Py") RENPY("Ren'Py"),
    @SerialName("RealLive") REAL_LIVE("RealLive"),
    @SerialName("NScripter") NSCRIPTER("NScripter / ONScripter"),
    @SerialName("YU-RIS") YURIS("YU-RIS"),
    @SerialName("Artemis") ARTEMIS("Artemis"),
    @SerialName("Unknown") UNKNOWN("Unknown"),
}
