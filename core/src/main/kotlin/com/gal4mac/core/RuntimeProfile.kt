package com.gal4mac.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 每个游戏在内置 Wine 里的容器配置，对应 Mac 版 EngineOptimizer 的 WineConfig。
 * 键名与 Winlator 的 Container.loadData 一致，只在容器第一次创建时使用。
 */
object RuntimeProfile {
    /**
     * Box64 的持久翻译缓存（DynaCache）：x86 代码翻译成 ARM 后存到磁盘，下次启动直接用，
     * 减少“第一次走到某段代码”时的卡顿（只对 64 位代码生效，32 位游戏本身不缓存，Wine 的部分仍然受益）。
     * 用默认目录 $HOME/.cache/box64（容器 home 下，启动前由运行时创建）；Winlator 不做路径映射，
     * 不能写成 /home/xuser/... 这样的容器内路径。
     */
    const val BOX64_CACHE_ENV_VARS = "BOX64_DYNACACHE=1"

    /** Winlator 11.2 的默认环境变量（Container.DEFAULT_ENV_VARS），在此基础上追加。 */
    private const val BASE_ENV_VARS = "ZINK_DESCRIPTORS=lazy ZINK_DEBUG=compact MESA_SHADER_CACHE_DISABLE=false " +
        "MESA_SHADER_CACHE_MAX_SIZE=512MB mesa_glthread=true WINEESYNC=1 TU_DEBUG=noconform " + BOX64_CACHE_ENV_VARS


    /** 每个游戏一个容器，名字里带游戏 ID，避免同名游戏共用存档和设置。 */
    fun containerName(game: Game): String = "Gal4Android ${game.name} [${game.id.take(8)}]"

    @Suppress("UNUSED_PARAMETER")
    fun containerConfig(engine: EngineType, locale: WineLocale = WineLocale.AUTOMATIC): JsonObject {
        val config = mutableMapOf<String, JsonPrimitive>(
            "screenSize" to JsonPrimitive("1280x720"),
            "envVars" to JsonPrimitive(envVars(locale)),
        )
        // 所有引擎都用 DXVK（Direct3D → Vulkan）。手机上的 WineD3D 要经过 OpenGL → Gladio → Vulkan 多一层转译，
        // 2026-10 在麒麟 9000 上实测吉里吉里游戏标题画面 18 帧，DXVK 25 帧；DirectDraw/GDI 游戏不受影响。
        config["dxwrapper"] = JsonPrimitive("dxvk")
        return JsonObject(config)
    }

    /** 按游戏的引擎和语言环境生成容器配置。 */
    fun containerConfig(game: Game): JsonObject = containerConfig(game.engine, game.locale)

    /** 传给运行时的 JSON 字符串。 */
    fun containerConfigJson(engine: EngineType): String = containerConfig(engine).toString()

    /** 传给运行时的 JSON 字符串，包含游戏的语言环境。 */
    fun containerConfigJson(game: Game): String = containerConfig(game).toString()

    /** 指定语言环境时追加 LC_ALL / LANG，让 Wine 按对应的代码页显示文字（与 Mac 版相同）。 */
    private fun envVars(locale: WineLocale): String {
        val unix = locale.unixLocale ?: return BASE_ENV_VARS
        return "$BASE_ENV_VARS LC_ALL=$unix LANG=$unix"
    }

    /** 主程序的 Unix 路径；游戏不在内部存储或没识别出主程序时返回 null。 */
    fun execPath(game: Game): String? {
        val dir = StoragePaths.toFilePath(game.location) ?: return null
        val exe = game.executable ?: return null
        return "$dir/$exe"
    }
}
