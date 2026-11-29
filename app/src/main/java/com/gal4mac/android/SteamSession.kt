package com.gal4mac.android

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Steam 登录状态。 */
sealed interface SteamLogin {
    /** 还没检查过。 */
    data object Unknown : SteamLogin
    data object Checking : SteamLogin
    data class SignedIn(val persona: String?) : SteamLogin
    data object SignedOut : SteamLogin
    /** 连不上 Steam，不确定是否登录。 */
    data object Offline : SteamLogin
}

/** 云端的一个存档文件。 */
data class SteamCloudFile(
    /** 文件名（不含目录）。 */
    val name: String,
    /** 云端的完整路径，例如 savedata/1.sav。 */
    val path: String,
    /** Steam 页面上显示的大小，例如 “1.2 KB”；可能为空。 */
    val sizeText: String,
    val url: String,
)

/** 下载结果：成功的 (文件名, 本地临时文件)，以及失败的文件名。 */
data class SteamCloudDownload(val files: List<Pair<String, File>>, val failed: List<String>)

class SteamNotSignedInException : IOException("Steam 登录已失效，请到设置里重新登录。")
class SteamPageChangedException : IOException("Steam 页面有变化，暂时无法读取云存档。")

/**
 * Steam 网页登录会话。登录在 [SteamLoginActivity] 的 WebView 里完成，Cookie 保存在 WebView 的
 * [CookieManager] 里；之后用 HttpURLConnection 带上这些 Cookie 读取
 * store.steampowered.com/account/remotestorage 页面（与 Gal4Mac 的 SteamWebSession 读取同样的页面）。
 *
 * 只在主进程使用（:wine 进程不能共用 WebView 数据目录）。
 */
object SteamSession {
    /** 桌面浏览器 UA：让 Steam 返回与 Gal4Mac 相同的页面结构。 */
    const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    const val LOGIN_URL = "https://store.steampowered.com/login/?redir=account/remotestorage"
    const val ACCOUNT_URL = "https://store.steampowered.com/account/remotestorage/"
    private const val STORE = "store.steampowered.com"
    private const val TIMEOUT_MS = 15_000
    /** 国内网络连 Steam 常常不通，连接阶段不要等太久。 */
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val PREFS = "steam"
    private val steamCookieUrls = listOf(
        "https://store.steampowered.com", "https://login.steampowered.com", "https://help.steampowered.com",
        "https://checkout.steampowered.com", "https://steampowered.com", "https://steamcommunity.com",
        "https://api.steampowered.com",
    )

    private val _state = MutableStateFlow<SteamLogin>(SteamLogin.Unknown)
    val state: StateFlow<SteamLogin> = _state.asStateFlow()
    private val checkLock = Mutex()

    /** 上次登录时记下的 Steam 昵称。 */
    fun savedPersona(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("persona", null)

    /** 登录后回到这里时调用：标记为需要重新检查。 */
    fun invalidate() {
        _state.value = SteamLogin.Unknown
    }

    /**
     * 检查是否已登录（访问云存档页面）。没有任何登录 Cookie 时不访问网络。
     * 必要时用一个隐藏的 WebView 让 Steam 刷新登录令牌。
     */
    suspend fun refresh(context: Context): SteamLogin = checkLock.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            _state.value = SteamLogin.Checking
            val result = try {
                ensureCookieManager()
                if (!hasLoginCookie()) {
                    SteamLogin.SignedOut
                } else {
                    var page = fetchPage(ACCOUNT_URL)
                    if (page.loginRequired && refreshInWebView(app)) page = fetchPage(ACCOUNT_URL)
                    when {
                        page.loginRequired -> SteamLogin.SignedOut
                        page.isAccountPage -> SteamLogin.SignedIn(page.persona() ?: savedPersona(app))
                        else -> SteamLogin.Offline
                    }
                }
            } catch (_: IOException) {
                SteamLogin.Offline
            } catch (e: CancellationException) {
                _state.value = SteamLogin.Unknown
                throw e
            }
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            when (result) {
                is SteamLogin.SignedIn -> result.persona?.let { prefs.putString("persona", it) }
                SteamLogin.SignedOut -> prefs.remove("persona")
                else -> {}
            }
            prefs.apply()
            _state.value = result
            result
        }
    }

    /** 退出登录：删除 Steam 相关的 Cookie 和网页存储。 */
    suspend fun signOut(context: Context) {
        withContext(Dispatchers.Main) {
            val cookies = CookieManager.getInstance()
            for (url in steamCookieUrls) {
                val host = Uri.parse(url).host ?: continue
                val names = cookies.getCookie(url).orEmpty().split(';')
                    .map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.toSet()
                for (name in names) {
                    val expired = "$name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Secure"
                    cookies.setCookie(url, expired)
                    cookies.setCookie(url, "$expired; Domain=$host")
                    val parent = if (host.endsWith("steamcommunity.com")) "steamcommunity.com" else "steampowered.com"
                    cookies.setCookie(url, "$expired; Domain=.$parent")
                }
                WebStorage.getInstance().deleteOrigin(url)
            }
            // 万一还有残留（例如 Path 不同），清掉全部 Cookie；应用里只有 Steam 登录用到网页 Cookie。
            if (hasLoginCookie()) cookies.removeAllCookies(null)
            cookies.flush()
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("persona").apply()
        _state.value = SteamLogin.SignedOut
    }

    /** 列出某个游戏在 Steam 云端的全部存档文件。未登录时抛出 [SteamNotSignedInException]。 */
    suspend fun cloudFiles(appId: Int): List<SteamCloudFile> = withContext(Dispatchers.IO) {
        ensureCookieManager()
        val files = ArrayList<SteamCloudFile>()
        var index = 0
        while (index < 10_000) {
            ensureActive()
            val page = fetchPage("https://$STORE/account/remotestorageapp/?appid=$appId&index=$index")
            if (page.loginRequired) {
                _state.value = SteamLogin.SignedOut
                throw SteamNotSignedInException()
            }
            if (!page.isStorePage || !page.body.contains("id=\"main_content\"")) throw SteamPageChangedException()
            val content = page.body.substring(page.body.indexOf("id=\"main_content\""))
            val rows = rowRegex.findAll(content).map { it.groupValues[1] }.toList()
            var linkedRows = 0
            var rowsWithCells = 0
            for (row in rows) {
                val cells = cellRegex.findAll(row).map { it.groupValues[1] }.toList()
                if (cells.size < 5) continue
                rowsWithCells++
                val links = linkRegex.findAll(cells[4]).map { unescape(it.groupValues[1]) to text(it.groupValues[2]) }.toList()
                val candidates = links.sortedByDescending { (_, label) -> downloadLabel.containsMatchIn(label) }
                val url = candidates.firstNotNullOfOrNull { (href, _) ->
                    runCatching { URL(page.url, href) }.getOrNull()?.takeIf(::isCloudFileUrl)
                } ?: continue
                linkedRows++
                val path = text(cells[1]).ifEmpty { "steam-save" }
                val name = path.replace('\\', '/').split('/').lastOrNull { it.isNotBlank() } ?: "steam-save"
                files += SteamCloudFile(name = name, path = path, sizeText = text(cells[2]), url = url.toString())
            }
            if (rowsWithCells > 0 && linkedRows == 0) throw SteamPageChangedException()
            val next = index + 50
            val hasNext = linkRegex.findAll(content).any { match ->
                val href = runCatching { Uri.parse(URL(page.url, unescape(match.groupValues[1])).toString()) }.getOrNull()
                href?.getQueryParameter("appid") == appId.toString() && href.getQueryParameter("index") == next.toString()
            }
            if (!hasNext) break
            index = next
        }
        files
    }

    /**
     * 把文件下载到 cacheDir/steam-cloud/<appid>/（先清空）。逐个下载，[onProgress] 报告已完成数量。
     * 协程取消时停止。
     */
    suspend fun download(
        context: Context,
        appId: Int,
        files: List<SteamCloudFile>,
        onProgress: (done: Int, total: Int) -> Unit,
    ): SteamCloudDownload = withContext(Dispatchers.IO) {
        ensureCookieManager()
        val dir = cacheDir(context, appId)
        dir.deleteRecursively()
        dir.mkdirs()
        val done = ArrayList<Pair<String, File>>()
        val failed = ArrayList<String>()
        withContext(Dispatchers.Main) { onProgress(0, files.size) }
        files.forEachIndexed { i, file ->
            ensureActive()
            val target = File(dir, "%04d.download".format(i))
            val ok = try {
                downloadFile(file.url, target)
            } catch (e: SteamNotSignedInException) {
                throw e
            } catch (_: IOException) {
                false
            }
            if (ok) done += file.name to target else { target.delete(); failed += file.name }
            withContext(Dispatchers.Main) { onProgress(i + 1, files.size) }
        }
        SteamCloudDownload(done, failed)
    }

    /** 删除下载的临时文件。 */
    fun clearCache(context: Context, appId: Int) {
        cacheDir(context, appId).deleteRecursively()
    }

    private fun cacheDir(context: Context, appId: Int) = File(context.cacheDir, "steam-cloud/$appId")

    // -----------------------------------------------------------------------------------------
    // 网络
    // -----------------------------------------------------------------------------------------

    private class Page(val url: URL, val code: Int, val body: String) {
        val isStorePage get() = url.host == STORE && code in 200..299
        val loginRequired get() = url.host == STORE && url.path.startsWith("/login") ||
            url.host == "login.steampowered.com"
        val isAccountPage get() = isStorePage && url.path.startsWith("/account/remotestorage") &&
            body.contains("id=\"main_content\"")

        fun persona(): String? = personaRegex.find(body)?.groupValues?.get(1)?.let(::text)?.takeIf { it.isNotBlank() }
    }

    private fun fetchPage(url: String): Page {
        val connection = open(url, mustBeSteamPage = true)
        try {
            val stream = if (connection.responseCode >= 400) connection.errorStream else connection.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Page(connection.url, connection.responseCode, body)
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadFile(url: String, target: File): Boolean {
        val connection = open(url, mustBeSteamPage = false)
        try {
            val finalUrl = connection.url
            if (finalUrl.host == STORE && finalUrl.path.startsWith("/login")) throw SteamNotSignedInException()
            if (connection.responseCode !in 200..299) return false
            // Steam 自己的页面返回 HTML 说明不是文件（例如出错页面）。
            if (finalUrl.host == STORE && connection.contentType.orEmpty().startsWith("text/html")) return false
            connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
            return true
        } finally {
            connection.disconnect()
        }
    }

    /**
     * 打开连接并手动跟随跳转：每一步都带上 CookieManager 里对应网站的 Cookie，并把返回的
     * Set-Cookie 写回去（Steam 会顺带刷新登录令牌）。只允许 https。
     * 返回的连接已收到响应头；调用者负责 disconnect。
     */
    private fun open(start: String, mustBeSteamPage: Boolean): HttpURLConnection {
        val cookies = CookieManager.getInstance()
        var url = URL(start)
        repeat(10) {
            if (url.protocol != "https") throw IOException("不安全的地址")
            if (mustBeSteamPage && !url.host.endsWith(".steampowered.com")) throw SteamPageChangedException()
            val connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                cookies.getCookie(url.toString())?.takeIf { it.isNotBlank() }?.let { setRequestProperty("Cookie", it) }
            }
            val code = connection.responseCode
            if (isSteamHost(url.host)) {
                connection.headerFields.entries
                    .filter { it.key.equals("Set-Cookie", ignoreCase = true) }
                    .flatMap { it.value }
                    .forEach { cookies.setCookie(url.toString(), it) }
            }
            val location = connection.getHeaderField("Location")
            if (code in 300..399 && location != null) {
                connection.disconnect()
                url = URL(url, location)
                return@repeat
            }
            return connection
        }
        throw IOException("跳转次数过多")
    }

    private fun isSteamHost(host: String) =
        host == "steampowered.com" || host.endsWith(".steampowered.com") ||
            host == "steamcommunity.com" || host.endsWith(".steamcommunity.com")

    /** 与 Gal4Mac 相同：只接受 Steam 账户页面或 Steam 云存档 CDN 上的下载地址。 */
    private fun isCloudFileUrl(url: URL) = url.protocol == "https" && (
        (url.host == STORE && url.path.startsWith("/account/")) ||
            (url.host == "cdn.steamusercontent.com" && url.path.startsWith("/filedownload/"))
        )

    private fun hasLoginCookie(): Boolean {
        val cookies = CookieManager.getInstance()
        return cookies.getCookie("https://$STORE").orEmpty().contains("steamLoginSecure=") ||
            cookies.getCookie("https://login.steampowered.com").orEmpty().contains("steamRefresh_steam=")
    }

    private suspend fun ensureCookieManager() {
        // 首次获取 CookieManager 会加载 WebView，放在主线程更稳妥。
        withContext(Dispatchers.Main) { CookieManager.getInstance().setAcceptCookie(true) }
    }

    /**
     * 登录令牌过期时，Steam 页面会用脚本自动换新令牌；HttpURLConnection 做不到，
     * 所以用一个看不见的 WebView 打开一次云存档页面。返回是否已登录。
     */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun refreshInWebView(context: Context): Boolean = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { continuation ->
            val handler = Handler(Looper.getMainLooper())
            val webView = WebView(context)
            var finished = false
            fun finish(signedIn: Boolean) {
                if (finished) return
                finished = true
                handler.removeCallbacksAndMessages(null)
                CookieManager.getInstance().flush()
                webView.stopLoading()
                webView.destroy()
                if (continuation.isActive) continuation.resume(signedIn)
            }
            webView.settings.javaScriptEnabled = true
            webView.settings.domStorageEnabled = true
            webView.settings.userAgentString = USER_AGENT
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    val uri = Uri.parse(url)
                    if (uri.host != STORE) return
                    val path = uri.path.orEmpty()
                    when {
                        path.startsWith("/account/remotestorage") -> finish(true)
                        path == "/login" || path == "/login/" -> finish(false)
                    }
                }
            }
            handler.postDelayed({ finish(false) }, 25_000)
            continuation.invokeOnCancellation { handler.post { finish(false) } }
            webView.loadUrl(ACCOUNT_URL)
        }
    }

    // -----------------------------------------------------------------------------------------
    // HTML
    // -----------------------------------------------------------------------------------------

    private val options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val rowRegex = Regex("<tr[^>]*>(.*?)</tr>", options)
    private val cellRegex = Regex("<td[^>]*>(.*?)</td>", options)
    private val linkRegex = Regex("<a\\s[^>]*?href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", options)
    private val personaRegex = Regex("id=\"account_pulldown\"[^>]*>(.*?)</", options)
    private val downloadLabel = Regex("下载|download", RegexOption.IGNORE_CASE)

    private fun text(html: String) = unescape(SteamMetadata.plainText(html))

    private fun unescape(text: String) = text
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#039;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
}
