package com.gal4mac.core

/** Android 上实际负责运行游戏的内置程序。 */
enum class RunnerKind {
    /** App 内置 WebView，直接运行 HTML5 游戏。 */
    BUILT_IN_WEBVIEW,
    /** 内置 Winlator / Wine，运行 Windows 原版 exe。 */
    WINE,
}

data class Runner(
    val id: String,
    val displayName: String,
    val kind: RunnerKind,
    val hint: String,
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

/** 按引擎选择内置运行器。 */
object RunnerResolver {
    val TYRANO_WEBVIEW = Runner(
        id = "webview",
        displayName = "内置 WebView",
        kind = RunnerKind.BUILT_IN_WEBVIEW,
        hint = "正在打开游戏…",
    )

    /**
     * 内嵌在本 App 里的修改版 Winlator（:winlator 模块），不需要另外安装。
     * 自动创建每个游戏专属的容器并直接运行 exe，退出时回调游玩时长。
     */
    val RUNTIME = Runner(
        id = "runtime",
        displayName = "内置 Winlator",
        kind = RunnerKind.WINE,
        hint = "正在启动游戏…",
    )

    val all = listOf(RUNTIME, TYRANO_WEBVIEW)

    /**
     * 候选运行器，第一个是默认项。所有能识别的引擎默认都走内置 Winlator；
     * 仅 TyranoScript 保留内置网页播放器作为备选，其余引擎全部统一走内置 Winlator。
     */
    fun candidates(engine: EngineType): List<Runner> = when (engine) {
        EngineType.UNKNOWN -> emptyList()
        EngineType.TYRANO_SCRIPT -> listOf(RUNTIME, TYRANO_WEBVIEW)
        else -> listOf(RUNTIME)
    }

    fun byId(id: String?): Runner? = all.firstOrNull { it.id == id }
}
