package com.gal4mac.core

/**
 * 自动匹配 Steam 时用的搜索词。
 *
 * 文件夹名常常是简称或汉化组起的名字（例如 “Sanoba Witch”），主程序名反而接近正式名
 * （“SabbatOfTheWitch_crack.exe” → “Sabbat Of The Witch”），所以两者都试。
 */
object SteamNames {
    /** 主程序名里常见的、和游戏名无关的后缀。 */
    private val noiseSuffixes = Regex(
        "([ _.-]+(crack|cracked|chs|cht|cn|zh|jp|ja|en|eng|steam|launcher|patch|fix|x86|x64|win32|win64|dx9|dx11|dx12))+$",
        RegexOption.IGNORE_CASE,
    )
    /** 只用来启动或配置的程序，不代表游戏名。 */
    private val genericExecutables = setOf(
        "game", "start", "launcher", "setup", "config", "configtool", "settings", "play", "run", "main", "app",
        "unitycrashhandler32", "unitycrashhandler64", "nw", "electron",
    )

    fun queryCandidates(name: String, executable: String?): List<String> {
        val result = LinkedHashSet<String>()
        clean(name)?.let(result::add)
        executable?.let { exeName(it) }?.let(result::add)
        return result.toList()
    }

    /** “SabbatOfTheWitch_crack.exe” → “Sabbat Of The Witch”；通用名（Game.exe 等）返回 null。 */
    fun exeName(executable: String): String? {
        val base = executable.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        val stripped = base.replace(noiseSuffixes, "")
        if (stripped.lowercase() in genericExecutables) return null
        val spaced = stripped
            .replace(Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])"), " ")
            .replace(Regex("[_.]+"), " ")
        return clean(spaced)
    }

    private fun clean(text: String): String? =
        text.replace(Regex("\\s+"), " ").trim().takeIf { it.length >= 2 }
}
