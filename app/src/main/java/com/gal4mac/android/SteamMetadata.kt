package com.gal4mac.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Steam 商店搜索结果。score 为与搜索词的相似度（0~1），与 Gal4Mac 的算法相同。 */
data class SteamSearchResult(val appId: Int, val name: String, val score: Double, val thumbnailUrl: String?)

/** Steam 商店上的游戏信息。 */
data class SteamGameMetadata(
    val appId: Int,
    val name: String,
    /** 简介（已去掉 HTML）。 */
    val description: String?,
    val developers: List<String>,
    val releaseDate: String?,
    val headerUrl: String?,
    val backgroundUrl: String?,
) {
    /** 竖版海报（600x900），没有时用 [headerUrl]。 */
    val posterUrl: String get() = SteamMetadata.posterUrl(appId)
    /** 详情页顶部的大横幅。 */
    val heroUrl: String get() = SteamMetadata.heroUrl(appId)
    val storeUrl: String get() = "https://store.steampowered.com/app/$appId/"
}

/**
 * Steam 商店公开接口：搜索、游戏详情、海报。移植自 Gal4Mac 的 SteamMetadataService。
 * 所有 suspend 函数都在 IO 线程执行；网络失败抛出 [IOException]。
 */
object SteamMetadata {
    // 国内网络访问 Steam 经常很慢或不通：连接超时要短，失败尽快告诉用户，不要一直转圈。
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 12_000
    /** 一次搜索（含确认是不是游戏）最多等这么久。 */
    private const val SEARCH_DEADLINE_MS = 25_000L
    /** 确认单个结果是不是游戏，超时就先保留。 */
    private const val DETAIL_CHECK_MS = 6_000L

    /**
     * Steam 图片 CDN。各地区能连上的不一样（国内 akamai 通常最稳），依次尝试。
     * 新路径（store_item_assets）只在 shared.* 上有，旧的 cdn.* 用 steam/apps 路径。
     */
    private val imageBases = listOf(
        "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps",
        "https://shared.fastly.steamstatic.com/store_item_assets/steam/apps",
        "https://shared.cloudflare.steamstatic.com/store_item_assets/steam/apps",
        "https://cdn.akamai.steamstatic.com/steam/apps",
        "https://cdn.cloudflare.steamstatic.com/steam/apps",
    )
    private fun imageUrls(appId: Int, file: String) = imageBases.map { "$it/$appId/$file" }
    private val locales = listOf("schinese" to "CN", "english" to "US")
    private val detailsCache = LruCache<Int, SteamGameMetadata>(64)
    private val imageCache = LruCache<String, Bitmap>(8 * 1024 * 1024)

    fun posterUrl(appId: Int) =
        "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$appId/library_600x900.jpg"

    fun heroUrl(appId: Int) =
        "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$appId/library_hero.jpg"

    /** 搜索 Steam 游戏，按相似度排序，最多 8 个，只保留“游戏”（不含 DLC、原声等）。 */
    suspend fun search(query: String): List<SteamSearchResult> = withContext(Dispatchers.IO) {
        val term = query.trim()
        if (term.isEmpty()) return@withContext emptyList()
        try {
            withTimeout(SEARCH_DEADLINE_MS) { searchNow(term) }
        } catch (e: TimeoutCancellationException) {
            throw SocketTimeoutException("搜索 Steam 超时")
        }
    }

    private suspend fun searchNow(term: String): List<SteamSearchResult> {
        val collected = LinkedHashMap<Int, SteamSearchResult>()
        for ((language, country) in locales) {
            val url = "https://store.steampowered.com/api/storesearch/?term=${encode(term)}&l=$language&cc=$country"
            val items = JSONObject(fetchText(url)).optJSONArray("items") ?: continue
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val type = item.optString("type", "")
                if (type.isNotEmpty() && type != "app") continue
                val id = item.optInt("id", 0)
                val name = item.optString("name", "")
                if (id <= 0 || name.isEmpty()) continue
                val thumb = item.optString("tiny_image", "").takeIf { it.startsWith("https://") }
                val match = SteamSearchResult(id, name, similarity(term, name), thumb)
                if (match.score > (collected[id]?.score ?: -1.0)) collected[id] = match
            }
            // 中文搜索有结果就不再搜英文，少一次可能很慢的请求。
            if (collected.isNotEmpty()) break
        }
        val candidates = collected.values.sortedWith(order).take(8)
        return coroutineScope {
            candidates.map { candidate ->
                async {
                    // 详情读不到（网络慢或抖动）时保留；确认不是游戏时去掉。
                    val keep = try {
                        withTimeoutOrNull(DETAIL_CHECK_MS) { details(candidate.appId) != null } ?: true
                    } catch (_: IOException) {
                        true
                    }
                    candidate.takeIf { keep }
                }
            }.awaitAll().filterNotNull().sortedWith(order)
        }
    }

    /** 游戏详情；不是游戏或不存在时返回 null。结果在内存中缓存。 */
    suspend fun details(appId: Int): SteamGameMetadata? = withContext(Dispatchers.IO) {
        if (appId <= 0) return@withContext null
        detailsCache.get(appId)?.let { return@withContext it }
        for ((language, country) in locales) {
            val url = "https://store.steampowered.com/api/appdetails/?appids=$appId&l=$language&cc=$country"
            val root = JSONObject(fetchText(url))
            val entry = root.optJSONObject(appId.toString()) ?: continue
            if (!entry.optBoolean("success", false)) continue
            val data = entry.optJSONObject("data") ?: continue
            if (data.optString("type") != "game" || data.optInt("steam_appid", -1) != appId) continue
            val developers = data.optJSONArray("developers")?.let { array ->
                (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }
            }.orEmpty()
            val metadata = SteamGameMetadata(
                appId = appId,
                name = data.optString("name"),
                description = data.optString("short_description", "").let(::plainText).takeIf { it.isNotEmpty() },
                developers = developers,
                releaseDate = data.optJSONObject("release_date")?.optString("date", "")?.takeIf { it.isNotBlank() },
                headerUrl = data.optString("header_image", "").takeIf { it.startsWith("https://") },
                backgroundUrl = (data.optString("background_raw", "").ifEmpty { data.optString("background", "") })
                    .takeIf { it.startsWith("https://") },
            )
            detailsCache.put(appId, metadata)
            return@withContext metadata
        }
        null
    }

    /**
     * 下载竖版海报到 [target]，没有竖版时用横版头图。成功返回 true。
     * 网络不通时抛出 [IOException]。
     */
    suspend fun downloadPoster(appId: Int, target: File): Boolean = withContext(Dispatchers.IO) {
        // 依次换 CDN；都连不上时抛出最后一个网络错误，让界面提示检查网络。
        var lastError: IOException? = null
        for (file in listOf("library_600x900.jpg", "header.jpg")) {
            for (url in imageUrls(appId, file)) {
                try {
                    if (tryDownload(url, target)) return@withContext true
                } catch (e: IOException) {
                    lastError = e
                }
            }
        }
        lastError?.let { throw it }
        false
    }

    /** 读取一张网络小图（缩略图、横幅），内存缓存。失败返回 null。 */
    suspend fun loadImage(url: String, maxWidth: Int = 1280): Bitmap? = withContext(Dispatchers.IO) {
        imageCache.get(url)?.let { return@withContext it }
        try {
            val bytes = mirrorsOf(url).firstNotNullOfOrNull { candidate ->
                runCatching { openGet(candidate).let { c -> try { c.inputStream.readBytes() } finally { c.disconnect() } } }.getOrNull()
            } ?: return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.also { imageCache.put(url, it) }
        } catch (_: Exception) {
            null
        }
    }

    /** 搜索结果里的缩略图地址换成各个 CDN 的同一路径。 */
    private fun mirrorsOf(url: String): List<String> {
        val base = imageBases.firstOrNull { url.startsWith(it) } ?: return listOf(url)
        val rest = url.removePrefix(base)
        return listOf(url) + imageBases.filter { it != base }.map { it + rest }
    }

    private fun tryDownload(url: String, target: File): Boolean {
        val connection = openConnection(url)
        try {
            if (connection.responseCode !in 200..299) return false
            target.parentFile?.mkdirs()
            connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
            return target.length() > 0
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchText(url: String): String {
        val connection = openConnection(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("Steam 返回 $code")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun openGet(url: String): HttpURLConnection = openConnection(url).also {
        if (it.responseCode !in 200..299) { it.disconnect(); throw IOException("HTTP ${it.responseCode}") }
    }

    private fun HttpURLConnection.use(block: (HttpURLConnection) -> ByteArray): ByteArray =
        try { block(this) } finally { disconnect() }

    private fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
            setRequestProperty("User-Agent", SteamSession.USER_AGENT)
        }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    private val order = compareByDescending<SteamSearchResult> { it.score }.thenBy { it.name.lowercase() }

    /** 与 Gal4Mac 相同：完全相同 1，前缀 0.9，包含 0.75，否则按词的重合比例。 */
    internal fun similarity(lhs: String, rhs: String): Double {
        val a = lhs.lowercase().filter { it.isLetterOrDigit() }
        val b = rhs.lowercase().filter { it.isLetterOrDigit() }
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0
        if (b.startsWith(a) || a.startsWith(b)) return 0.9
        if (a.contains(b) || b.contains(a)) return 0.75
        val wordsA = lhs.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
        val wordsB = rhs.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }.toSet()
        val union = wordsA union wordsB
        return if (union.isEmpty()) 0.0 else (wordsA intersect wordsB).size.toDouble() / union.size
    }

    internal fun plainText(html: String): String =
        html.replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("\\s+"), " ")
            .trim()
}
