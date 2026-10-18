package com.gal4mac.android

import android.content.Context
import com.gal4mac.core.Game
import com.gal4mac.core.SteamNames
import com.gal4mac.core.child
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 在后台给游戏自动关联 Steam（封面、云存档都依赖它）。
 *
 * - 游戏目录里有 steam_appid.txt 时直接用其中的 AppID。
 * - 否则用文件夹名和主程序名分别搜索，只有名字完全一致（忽略大小写、空格和符号）才关联。
 *   前缀相同也不行（“Test Game” 会匹配到 “Test Game 1”），宁可不匹配也不要匹配错；
 *   没匹配上的可以在详情里手动关联。
 * - 自动匹配只在游戏还没有封面时下载 Steam 封面，不覆盖用户自己选的图。
 * - 网络失败不算“已尝试”，下次启动再试；正常搜索过一次的游戏不再重复搜索。
 */
object SteamAutoMatch {
    private const val PREFS = "steam_auto_match"
    private const val KEY_TRIED = "tried"
    /** 名字完全一致（忽略大小写和符号）。 */
    private const val EXACT = 1.0
    /** 太短的名字（如 “AB”）容易撞名，不自动搜索。 */
    private const val MIN_QUERY_CHARS = 4

    private val mutex = Mutex()

    /**
     * 处理还没关联、也没尝试过的游戏。同一时间只跑一个；返回本次新关联的游戏数。
     * [games] 每次取最新的游戏列表，[update] 写回游戏库。
     */
    suspend fun run(context: Context, games: () -> List<Game>, update: (Game, (Game) -> Game) -> Unit): Int {
        if (!mutex.tryLock()) return 0
        try {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            var matched = 0
            while (true) {
                val tried = prefs.getStringSet(KEY_TRIED, emptySet()).orEmpty()
                val game = games().firstOrNull { it.steamAppId == null && it.id !in tried } ?: break
                val appId = try {
                    findAppId(app, game)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    // 连不上 Steam：停下，等下次启动或下次加游戏时再试。
                    break
                }
                prefs.edit().putStringSet(KEY_TRIED, tried + game.id).apply()
                if (appId == null) continue
                update(game) { it.copy(steamAppId = appId) }
                matched++
                downloadCoverIfMissing(app, game, appId)
            }
            return matched
        } finally {
            mutex.unlock()
        }
    }

    /** 用户手动取消关联后，不要再自动关联回去；改名后允许重新尝试。 */
    fun markTried(context: Context, game: Game, tried: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = prefs.getStringSet(KEY_TRIED, emptySet()).orEmpty()
        prefs.edit().putStringSet(KEY_TRIED, if (tried) set + game.id else set - game.id).apply()
    }

    private suspend fun findAppId(context: Context, game: Game): Int? {
        appIdFile(context, game)?.let { return it }
        for (query in SteamNames.queryCandidates(game.name, game.executable)) {
            if (query.count { it.isLetterOrDigit() } < MIN_QUERY_CHARS) continue
            val exact = SteamMetadata.search(query).filter { it.score >= EXACT }
            // 同名的不止一个（重制版、不同发行商）时也不猜。
            if (exact.size == 1) return exact.single().appId
        }
        return null
    }

    /** Steam 版游戏常带 steam_appid.txt，里面只有 AppID。 */
    private suspend fun appIdFile(context: Context, game: Game): Int? = withContext(Dispatchers.IO) {
        runCatching {
            val tree = GameFiles.open(context, game.location)
            tree.child("steam_appid.txt")?.openStream()?.use { it.reader().readText() }
                ?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        }.getOrNull()
    }

    private suspend fun downloadCoverIfMissing(context: Context, game: Game, appId: Int) {
        if (Covers.file(context, game).exists()) return
        val temp = File(context.cacheDir, "steam-poster-${game.id}.jpg")
        try {
            if (SteamMetadata.downloadPoster(appId, temp)) {
                withContext(Dispatchers.IO) { Covers.importFile(context, game, temp) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 封面下不来不影响关联，详情里还能手动换。
        } finally {
            temp.delete()
        }
    }
}
