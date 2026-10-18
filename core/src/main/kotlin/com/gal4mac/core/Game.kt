package com.gal4mac.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
data class Game(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** SAF 树 URI（content://...）或本地绝对路径。 */
    val location: String,
    val engine: EngineType,
    val executable: String? = null,
    /** 用户手动选择的运行器；null 时使用 [RunnerResolver] 的推荐项。 */
    val runnerId: String? = null,
    /** 用 Winlator 运行时使用的容器 ID。Winlator 的容器 ID 从 1 开始，外部读不到列表，由用户指定。 */
    val winlatorContainerId: Int = 1,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayed: Long? = null,
    /** 累计游玩时长（秒），由运行时在游戏退出时回报。 */
    val playSeconds: Long = 0,
    /** 用户确认的 Steam 游戏 AppID；null 表示没有匹配。与 Gal4Mac 的 steamAppID 相同。 */
    val steamAppId: Int? = null,
    /** Wine 的语言环境。每个游戏一个容器，只在容器第一次创建时生效。 */
    val locale: WineLocale = WineLocale.AUTOMATIC,
) {
    val runner: Runner?
        get() = RunnerResolver.byId(runnerId) ?: RunnerResolver.candidates(engine).firstOrNull()
}

/** 与 Gal4Mac 的 WineLocale 相同的原始值，方便共享库文件。 */
@Serializable
enum class WineLocale(val displayName: String, val unixLocale: String?) {
    @SerialName("automatic") AUTOMATIC("自动", null),
    @SerialName("simplifiedChinese") SIMPLIFIED_CHINESE("简体中文", "zh_CN.UTF-8"),
    @SerialName("japanese") JAPANESE("日语", "ja_JP.UTF-8"),
}
