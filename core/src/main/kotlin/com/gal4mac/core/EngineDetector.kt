package com.gal4mac.core

/**
 * 引擎检测器，移植自 Gal4Mac 的 EngineDetector。
 *
 * 每次检测只列一次根目录，避免在 SAF 上反复跨进程查询。
 */
class EngineDetector {

    fun detect(dir: FileTree): EngineType {
        val entries = dir.children()
        val names = entries.map { it.name.lowercase() }
        fun has(name: String) = name.lowercase() in names
        fun hasDir(name: String) = entries.any { it.isDirectory && it.name.equals(name, ignoreCase = true) }
        val exes = names.filter { it.endsWith(".exe") }

        // CLANNAD 的 Steam 版可执行文件名为 SiglusEngine_Steam.exe，但实际是 RealLive。
        if (dir.name.equals("CLANNAD", ignoreCase = true)) return EngineType.REAL_LIVE

        if (exes.any { "siglusengine" in it }) return EngineType.SIGLUS
        if (exes.any(::isRealLiveExe)) return EngineType.REAL_LIVE

        if ((has("Gameexe.dat") || has("GameexeZH.dat")) &&
            (has("Scene.pck") || has("SceneZH.pck")) && hasDir("gan")
        ) return EngineType.SIGLUS

        if (has("krkr.exe") || has("TVP.exe") || has("tvpglfr.dat") || names.any { ".xp3" in it }) {
            return EngineType.KIRIKIRI
        }

        if (has("UnityPlayer.dll") || names.any { "unitycrashhandler" in it } ||
            entries.any { it.isDirectory && it.name.endsWith("_Data") }
        ) return EngineType.UNITY

        if (has("tyrano.exe") || has("nw.exe") || has("first.ks") ||
            dir.resolve("data/first.ks") != null || dir.resolve("data/scenario/first.ks") != null
        ) return EngineType.TYRANO_SCRIPT

        if (hasDir("renpy") || (hasDir("game") && names.any { it.endsWith(".sh") } && runShMentionsRenpy(dir))) {
            return EngineType.RENPY
        }

        if (has("nscripter.exe") || has("nscript.dat")) return EngineType.NSCRIPTER
        if (has("yuris.exe")) return EngineType.YURIS
        if (has("Artemis.exe") || has("月姫.exe")) return EngineType.ARTEMIS

        return EngineType.UNKNOWN
    }

    /** 选出主程序 exe；Android 上只有 Wine 路线用得到，原生运行器不需要它。 */
    fun findExecutable(dir: FileTree, engine: EngineType): String? {
        val exes = dir.children().filter { !it.isDirectory && it.name.endsWith(".exe", ignoreCase = true) }
        val primary = exes.filter { exe ->
            val lower = exe.name.lowercase()
            NON_PRIMARY_KEYWORDS.none { it in lower }
        }
        val fallback = primary.firstOrNull()?.name ?: exes.firstOrNull()?.name
        return when (engine) {
            EngineType.UNITY ->
                primary.firstOrNull { it.name.equals("${dir.name}.exe", ignoreCase = true) }?.name
                    ?: primary.maxByOrNull { it.size }?.name
                    ?: exes.firstOrNull()?.name
            EngineType.SIGLUS -> primary.firstOrNull { "siglus" in it.name.lowercase() }?.name ?: fallback
            EngineType.REAL_LIVE -> primary.firstOrNull { isRealLiveExe(it.name.lowercase()) }?.name ?: fallback
            EngineType.KIRIKIRI -> primary.firstOrNull { it.name.equals("krkr.exe", ignoreCase = true) }?.name ?: fallback
            else -> fallback
        }
    }

    private fun isRealLiveExe(lowerName: String) = lowerName == "avgr.exe" || "reallive" in lowerName

    private fun runShMentionsRenpy(dir: FileTree): Boolean =
        dir.child("run.sh")?.openStream()?.use { it.readBytes().decodeToString() }
            ?.contains("renpy", ignoreCase = true) == true

    private companion object {
        val NON_PRIMARY_KEYWORDS = listOf("crash", "handler", "setup", "unins", "update", "patch", "install")
    }
}
