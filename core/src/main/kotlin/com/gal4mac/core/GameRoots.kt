package com.gal4mac.core

/**
 * 在一个目录里找出真正的游戏目录，移植自 Gal4Mac ArchiveExtractor.findGameDirectory。
 *
 * 压缩包解压后常常多套一两层文件夹（“游戏名/游戏名/game.exe”），也可能夹带运行库、补丁等目录。
 * 按层查找（浅的优先），找到能识别引擎或带主程序 exe 的目录。
 */
object GameRoots {
    private val skippedDirectories = setOf(
        "__macosx", "system volume information", "commonredist", "_commonredist", "redist", "directx",
        "vcredist", "crack", "patch", "update", "_setup", "manual", "ost", "soundtrack", "artbook",
    )
    private val installerKeywords = listOf("setup", "unins", "install")

    /** 这个目录本身是不是游戏目录：能识别引擎，或者有不是安装程序的 exe。 */
    fun isGame(dir: FileTree, detector: EngineDetector = EngineDetector()): Boolean =
        detector.detect(dir) != EngineType.UNKNOWN || hasMainExecutable(dir)

    fun hasMainExecutable(dir: FileTree): Boolean = dir.children().any { child ->
        val lower = child.name.lowercase()
        !child.isDirectory && lower.endsWith(".exe") && installerKeywords.none { it in lower }
    }

    /**
     * 返回游戏目录相对于 [root] 的路径（逐级的文件夹名）；空列表表示 [root] 本身；找不到时返回 null。
     * [maxDepth] 是最多往下找几层。
     */
    fun find(root: FileTree, maxDepth: Int = 3, detector: EngineDetector = EngineDetector()): List<String>? {
        var level = listOf(emptyList<String>() to root)
        for (depth in 0..maxDepth) {
            level.firstOrNull { (_, dir) -> isGame(dir, detector) }?.let { return it.first }
            if (depth == maxDepth) break
            level = level.flatMap { (path, dir) ->
                dir.children()
                    .filter { it.isDirectory && !it.name.startsWith(".") && it.name.lowercase() !in skippedDirectories }
                    .sortedBy { it.name.lowercase() }
                    .map { (path + it.name) to it }
            }
            if (level.isEmpty()) break
        }
        return null
    }
}
