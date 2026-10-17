package com.gal4mac.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 每个游戏在内置 Wine 里的容器配置，对应 Mac 版 EngineOptimizer 的 WineConfig。
 * 键名与 Winlator 的 Container.loadData 一致，只在容器第一次创建时使用。
 */
object RuntimeProfile {
    /** Winlator 11.2 的默认环境变量（Container.DEFAULT_ENV_VARS），在此基础上追加。 */
    private const val BASE_ENV_VARS = "ZINK_DESCRIPTORS=lazy ZINK_DEBUG=compact MESA_SHADER_CACHE_DISABLE=false " +
        "MESA_SHADER_CACHE_MAX_SIZE=512MB mesa_glthread=true WINEESYNC=1 TU_DEBUG=noconform"

    /** 每个游戏一个容器，名字里带游戏 ID，避免同名游戏共用存档和设置。 */
    fun containerName(game: Game): String = "Gal4Android ${game.name} [${game.id.take(8)}]"

    fun containerConfig(engine: EngineType): JsonObject {
        val config = mutableMapOf<String, JsonPrimitive>(
            "screenSize" to JsonPrimitive("1280x720"),
            "envVars" to JsonPrimitive(BASE_ENV_VARS),
        )
        when (engine) {
            // 2D 引擎：WineD3D 走 OpenGL，比 DXVK 更省资源也更稳定，和 Mac 版的经验一致。
            EngineType.KIRIKIRI, EngineType.SIGLUS, EngineType.REAL_LIVE, EngineType.NSCRIPTER,
            EngineType.YURIS, EngineType.ARTEMIS, EngineType.TYRANO_SCRIPT, EngineType.RENPY ->
                config["dxwrapper"] = JsonPrimitive("wined3d")
            // Unity 等 3D 引擎保持 Winlator 默认的 DXVK。
            else -> Unit
        }
        return JsonObject(config)
    }

    /** 传给运行时的 JSON 字符串。 */
    fun containerConfigJson(engine: EngineType): String = containerConfig(engine).toString()

    /** 主程序的 Unix 路径；游戏不在内部存储或没识别出主程序时返回 null。 */
    fun execPath(game: Game): String? {
        val dir = StoragePaths.toFilePath(game.location) ?: return null
        val exe = game.executable ?: return null
        return "$dir/$exe"
    }
}
