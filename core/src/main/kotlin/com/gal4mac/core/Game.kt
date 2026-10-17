package com.gal4mac.core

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
) {
    val runner: Runner?
        get() = RunnerResolver.byId(runnerId) ?: RunnerResolver.candidates(engine).firstOrNull()
}
