package com.gal4mac.core

import java.io.File

/** 一个可能的存档目录。[label] 是给普通用户看的说明。 */
data class SaveCandidate(val label: String, val directory: File)

/**
 * 各引擎的存档位置规则（移植自 Gal4Mac 的 SaveManager，并补充了 Wine 容器里的常见位置）。
 *
 * 纯 JVM 实现，只读文件系统，方便单元测试。
 */
object SaveRules {
    /** 游戏目录里常见的存档文件夹名（小写比较）。 */
    private val GENERIC_DIR_NAMES = listOf("savedata", "savedata_zh", "save", "saves", "savefile", "savefiles", "userdata")

    /** Wine 用户目录下不可能是游戏存档的文件夹。 */
    private val SYSTEM_DIR_NAMES = setOf(
        "microsoft", "temp", "wine", "openal", "unity", "nvidia", "nvidia corporation", "mozilla",
        "google", "crashdumps", "packages", "d3dscache", "fontcache", "applications", "connecteddevicesplatform",
        "squirreltemp", "virtualstore", "history", "temporary internet files", "renpy",
    )

    /**
     * 吉里吉里的 .cf（与主程序同名）里 datapath 指定的存档目录。值里的字符常写成 \xNN 转义，
     * 可以用 $(exepath)、$(appdatapath) 等宏；无法换算（例如 Wine 还没运行过）时跳过。
     */
    fun kirikiriDataPaths(gameDir: File, wineUser: File?): List<File> {
        val files = gameDir.listFiles()?.filter { it.isFile && it.name.endsWith(".cf", ignoreCase = true) && it.length() < 64 * 1024 }.orEmpty()
        return files.mapNotNull { file ->
            val line = runCatching { file.readLines() }.getOrDefault(emptyList())
                .firstOrNull { it.trimStart().startsWith("datapath") } ?: return@mapNotNull null
            val raw = line.substringAfter('=').trim().removeSurrounding("\"")
            resolveKirikiriPath(unescapeKirikiri(raw), gameDir, wineUser)
        }.distinct()
    }

    /** \xNN 是 UTF-8 字节（日文目录名会占好几个），按字节拼起来再解码。 */
    internal fun unescapeKirikiri(value: String): String {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < value.length) {
            if (value.startsWith("\\x", i) && i + 4 <= value.length) {
                val byte = value.substring(i + 2, i + 4).toIntOrNull(16)
                if (byte != null) {
                    out.write(byte)
                    i += 4
                    continue
                }
            }
            out.write(value.substring(i, i + 1).toByteArray(Charsets.UTF_8))
            i++
        }
        return out.toString("UTF-8")
    }

    internal fun resolveKirikiriPath(path: String, gameDir: File, wineUser: File?): File? {
        val macro = Regex("^\\$\\((\\w+)\\)[/\\\\]?(.*)$").find(path)
        val (base, rest) = if (macro == null) {
            // 没有宏：相对路径相对于游戏目录。
            if (path.startsWith("/") || path.contains(':')) return null
            gameDir to path
        } else {
            val root = when (macro.groupValues[1].lowercase()) {
                "exepath" -> gameDir
                "appdatapath", "vistapath" -> wineUser?.let { File(it, "AppData/Roaming") }
                "personalpath" -> wineUser?.let { File(it, "Documents") }
                "savedgamespath" -> wineUser?.let { File(it, "Saved Games") }
                else -> null
            } ?: return null
            root to macro.groupValues[2]
        }
        val parts = rest.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null
        return parts.fold(base) { dir, part -> childIgnoringCase(dir, part) }
    }

    /**
     * 按可能性从高到低列出候选目录（可能不存在）。
     *
     * @param gameDir 游戏所在目录；无法用文件路径访问时为 null。
     * @param wineUser Wine 容器里的用户目录（drive_c/users/xuser）；还没运行过时为 null。
     */
    fun candidates(engine: EngineType, gameDir: File?, gameName: String, wineUser: File?): List<SaveCandidate> {
        val result = mutableListOf<SaveCandidate>()
        fun gameSub(vararg names: String) {
            if (gameDir == null) return
            for (name in names) result += SaveCandidate(gameLabel(name), childIgnoringCase(gameDir, name))
        }
        val roaming = wineUser?.let { File(it, "AppData/Roaming") }
        val local = wineUser?.let { File(it, "AppData/Local") }
        val localLow = wineUser?.let { File(it, "AppData/LocalLow") }

        when (engine) {
            EngineType.KIRIKIRI -> {
                // 游戏目录里的 .cf 指定的存档位置优先（正式版常放在 AppData，汉化/破解版常改回 savedata）。
                if (gameDir != null) {
                    for (dir in kirikiriDataPaths(gameDir, wineUser)) {
                        val label = if (wineUser != null && dir.startsWith(wineUser)) wineLabel(wineUser, dir) else gameLabel(dir.relativeTo(gameDir).path)
                        result += SaveCandidate(label, dir)
                    }
                }
                gameSub("savedata")
            }
            EngineType.SIGLUS -> gameSub("savedata_zh", "savedata")
            EngineType.REAL_LIVE -> gameSub("SAVEDATA", "save")
            EngineType.UNITY -> {
                if (localLow != null) result += nested(localLow, wineUser, depth = 2)
                if (gameDir != null) {
                    gameDir.listFiles()?.filter { it.isDirectory && it.name.endsWith("_Data") }?.sortedBy { it.name }?.forEach { data ->
                        for (name in GENERIC_DIR_NAMES) {
                            val dir = childIgnoringCase(data, name)
                            if (dir.isDirectory) result += SaveCandidate(gameLabel("${data.name}/${dir.name}"), dir)
                        }
                    }
                }
                gameSub("SaveData", "Saves", "Save")
                if (localLow != null) result += SaveCandidate(wineLabel(wineUser, File(localLow, gameName)), File(localLow, gameName))
            }
            EngineType.TYRANO_SCRIPT -> {
                gameSub("savedata", "save")
                if (local != null) result += nested(local, wineUser, depth = 1)
                if (roaming != null) result += nested(roaming, wineUser, depth = 1)
            }
            EngineType.RENPY -> {
                gameSub("game/saves", "saves", "save")
                if (roaming != null) result += nested(File(roaming, "RenPy"), wineUser, depth = 1)
            }
            EngineType.NSCRIPTER -> gameSub("save", "savedata")
            else -> gameSub("savedata")
        }

        // 通用兜底：游戏目录里的常见文件夹名，以及 Wine 里的“我的文档”“保存的游戏”等。
        if (gameDir != null) {
            gameDir.listFiles()?.filter { it.isDirectory && it.name.lowercase() in GENERIC_DIR_NAMES }
                ?.sortedBy { GENERIC_DIR_NAMES.indexOf(it.name.lowercase()) }
                ?.forEach { result += SaveCandidate(gameLabel(it.name), it) }
        }
        if (wineUser != null) {
            for (documents in listOf("Documents", "My Documents")) {
                result += nested(File(wineUser, "$documents/My Games"), wineUser, depth = 1)
            }
            result += nested(File(wineUser, "Saved Games"), wineUser, depth = 1)
            for (documents in listOf("Documents", "My Documents")) {
                result += nested(File(wineUser, documents), wineUser, depth = 1)
                    .filterNot { it.directory.name.equals("My Games", ignoreCase = true) }
            }
            if (roaming != null && engine != EngineType.TYRANO_SCRIPT) result += nested(roaming, wineUser, depth = 1)
            if (localLow != null && engine != EngineType.UNITY) result += nested(localLow, wineUser, depth = 2)
        }
        return dedupe(result)
    }

    /** 把存在且有文件的目录排在前面，其余保持规则顺序；[existingOnly] 时去掉不存在的目录。 */
    fun rank(candidates: List<SaveCandidate>, existingOnly: Boolean = true): List<SaveCandidate> {
        val withFiles = candidates.filter { it.directory.isDirectory && hasFiles(it.directory) }
        val emptyDirs = candidates.filter { it.directory.isDirectory && it !in withFiles }
        val missing = if (existingOnly) emptyList() else candidates.filterNot { it.directory.isDirectory }
        return withFiles + emptyDirs + missing
    }

    /** 目录里（递归）有没有普通文件。 */
    fun hasFiles(directory: File): Boolean =
        directory.walkTopDown().maxDepth(8).any { it.isFile }

    /** 在 [parent] 里按名字找子项，忽略大小写（Android 文件系统区分大小写）；找不到时返回原名。 */
    fun childIgnoringCase(parent: File, relative: String): File {
        var current = parent
        for (part in relative.split('/').filter { it.isNotEmpty() }) {
            // 用目录列表里的真实名字（大小写不敏感的文件系统上 File.exists() 无法区分大小写）。
            val children = current.listFiles().orEmpty()
            current = children.firstOrNull { it.name == part }
                ?: children.firstOrNull { it.name.equals(part, ignoreCase = true) }
                ?: File(current, part)
        }
        return current
    }

    private fun nested(root: File, wineUser: File, depth: Int): List<SaveCandidate> {
        if (!root.isDirectory) return emptyList()
        // Wine 可能把“我的文档”等链接到手机存储，不能把那里的文件夹当成存档。
        if (!insideOf(root, wineUser)) return emptyList()
        val level1 = root.listFiles()?.filter { it.isDirectory && it.name.lowercase() !in SYSTEM_DIR_NAMES }
            ?.sortedByDescending { it.lastModified() } ?: return emptyList()
        if (depth <= 1) return level1.map { SaveCandidate(wineLabel(wineUser, it), it) }
        // Unity：LocalLow/<公司>/<产品>
        return level1.flatMap { company ->
            val products = company.listFiles()?.filter { it.isDirectory && it.name.lowercase() !in SYSTEM_DIR_NAMES }
                ?.sortedByDescending { it.lastModified() }.orEmpty()
            if (products.isEmpty()) listOf(SaveCandidate(wineLabel(wineUser, company), company))
            else products.map { SaveCandidate(wineLabel(wineUser, it), it) }
        }
    }

    private fun insideOf(dir: File, root: File): Boolean = runCatching {
        dir.canonicalPath.startsWith(root.canonicalPath + File.separator)
    }.getOrDefault(false)

    private fun gameLabel(name: String) = "游戏目录里的存档（$name）"

    private fun wineLabel(wineUser: File, dir: File): String {
        val relative = dir.path.removePrefix(wineUser.path).trimStart('/')
        return "Wine 里的存档：$relative"
    }

    private fun dedupe(list: List<SaveCandidate>): List<SaveCandidate> {
        val seen = HashSet<String>()
        return list.filter { seen.add(runCatching { it.directory.canonicalPath }.getOrDefault(it.directory.absolutePath)) }
    }
}
