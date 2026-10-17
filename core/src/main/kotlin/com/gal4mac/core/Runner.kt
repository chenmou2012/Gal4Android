package com.gal4mac.core

/** Android 上实际负责运行游戏的程序。 */
enum class RunnerKind {
    /** App 内置 WebView，直接运行 HTML5 游戏。 */
    BUILT_IN_WEBVIEW,
    /** 引擎的原生 Android 解释器，性能和兼容性都好于 Wine。 */
    NATIVE_INTERPRETER,
    /** x86 转译 + Wine，运行 Windows 原版 exe。 */
    WINE,
}

data class Runner(
    val id: String,
    val displayName: String,
    val kind: RunnerKind,
    /** 外部运行器的包名；内置运行器为 null。 */
    val packageName: String?,
    val hint: String,
    /** 可以按需下载的安装包；null 表示只能让用户自行安装。 */
    val download: RunnerDownload? = null,
)

/**
 * 运行器安装包的固定版本。
 *
 * 只从项目的官方 GitHub Release 下载，并固定版本和 SHA-256，
 * 避免上游被替换后静默安装未知的 APK。
 */
data class RunnerDownload(
    val version: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    /** 给用户看的来源说明。 */
    val source: String,
    /** 安装包声明的 targetSdkVersion。 */
    val targetSdk: Int,
) {
    /** Android 14 (API 34) 起系统拒绝安装 targetSdk 低于 23 的应用。 */
    fun isInstallable(deviceSdk: Int): Boolean = deviceSdk < 34 || targetSdk >= 23
}

// 上游 Release 没有提供校验值，这是 2026-10-04 首次下载时计算的结果。
private const val KIRIKIROID2_SHA256 = "7df08d36726e8640cf1f78b0154d19f8a24ccb090be97b9ec7b9de2e55acba5a"

/** 按引擎选择运行器。 */
object RunnerResolver {
    val TYRANO_WEBVIEW = Runner(
        id = "webview",
        displayName = "内置 WebView",
        kind = RunnerKind.BUILT_IN_WEBVIEW,
        packageName = null,
        hint = "直接在本 App 内运行 TyranoScript 的 HTML5 资源。",
    )
    val KIRIKIROID2 = Runner(
        id = "kirikiroid2",
        displayName = "Kirikiroid2",
        kind = RunnerKind.NATIVE_INTERPRETER,
        packageName = "org.tvp.kirikiri2_free_10309",
        hint = "在 Kirikiroid2 中打开游戏目录。封包加密或依赖 Windows 插件 (dll) 的游戏可能无法运行。",
        download = RunnerDownload(
            version = "1.3.9",
            url = "https://github.com/zeas2/Kirikiroid2/releases/download/1.3.9/Kirikiroid2_1.3.9.apk",
            sizeBytes = 32_304_636,
            sha256 = KIRIKIROID2_SHA256,
            source = "github.com/zeas2/Kirikiroid2",
            // 清单里没有声明 targetSdkVersion，按 minSdkVersion 处理。
            targetSdk = 11,
        ),
    )
    val JOIPLAY = Runner(
        id = "joiplay",
        displayName = "JoiPlay",
        kind = RunnerKind.NATIVE_INTERPRETER,
        packageName = "cyou.joiplay.joiplay",
        hint = "需要同时安装 JoiPlay 的 Ren'Py 插件，然后在 JoiPlay 中添加游戏目录。",
    )
    val ONSCRIPTER = Runner(
        id = "onscripter",
        displayName = "ONScripter",
        kind = RunnerKind.NATIVE_INTERPRETER,
        packageName = "com.onscripter.plus",
        hint = "在 ONScripter 中选择游戏目录。",
    )
    val WINLATOR = Runner(
        id = "winlator",
        displayName = "Winlator",
        kind = RunnerKind.WINE,
        packageName = "com.winlator",
        hint = "已在 Winlator 中打开游戏目录，点主程序即可运行。",
        download = RunnerDownload(
            version = "11.2",
            url = "https://github.com/brunodev85/winlator/releases/download/v11.2.0/Winlator_11.2.apk",
            sizeBytes = 157_549_075,
            sha256 = "ea5c81bf0e5b90a6b9ccb8007121ab6738c8646a5a60b341ce0ac2b33f1d100a",
            source = "github.com/brunodev85/winlator",
            targetSdk = 28,
        ),
    )

    /**
     * 内嵌在本 App 里的修改版 Winlator（:winlator 模块），不需要另外安装。
     * 自动创建每个游戏专属的容器并直接运行 exe，退出时回调游玩时长。
     */
    val RUNTIME = Runner(
        id = "runtime",
        displayName = "内置 Wine",
        kind = RunnerKind.WINE,
        packageName = null,
        hint = "正在启动游戏…",
    )

    val all = listOf(RUNTIME, TYRANO_WEBVIEW, KIRIKIROID2, JOIPLAY, ONSCRIPTER, WINLATOR)

    /**
     * 候选运行器，第一个是默认项。所有能识别的引擎默认都走内置 Wine，
     * 保持和 Mac 版一致的运行环境；原生解释器作为可手动切换的备选。
     */
    fun candidates(engine: EngineType): List<Runner> = when (engine) {
        EngineType.UNKNOWN -> emptyList()
        EngineType.TYRANO_SCRIPT -> listOf(RUNTIME, WINLATOR, TYRANO_WEBVIEW)
        EngineType.KIRIKIRI -> listOf(RUNTIME, WINLATOR, KIRIKIROID2)
        EngineType.RENPY -> listOf(RUNTIME, WINLATOR, JOIPLAY)
        EngineType.NSCRIPTER -> listOf(RUNTIME, WINLATOR, ONSCRIPTER)
        else -> listOf(RUNTIME, WINLATOR)
    }

    fun byId(id: String?): Runner? = all.firstOrNull { it.id == id }
}
