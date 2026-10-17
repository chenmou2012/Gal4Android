package com.gal4mac.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import com.gal4mac.core.FileTree
import com.gal4mac.core.Game
import com.gal4mac.core.resolve

/**
 * 内置 TyranoScript 运行器。
 *
 * TyranoScript 本质是 HTML5，Windows 版只是用 NW.js 包了一层。这里用
 * WebViewAssetLoader 把游戏目录映射到 https://appassets.androidplatform.net/game/，
 * 页面里的相对路径和 XHR 读取 .ks 脚本都能正常工作，存档走 localStorage。
 */
class TyranoActivity : ComponentActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        hideSystemBars()

        val location = intent.getStringExtra(EXTRA_LOCATION)
        val root = location?.let { GameFiles.open(this, it) }
        val entry = root?.let(::findEntry)
        if (root == null || entry == null) {
            Toast.makeText(this, "没有找到 index.html，暂不支持打包成 package.nw 的版本", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/game/", GamePathHandler(root))
            .build()

        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            WebView.setWebContentsDebuggingEnabled(true)
        }
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.allowFileAccess = false
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    Log.d(TAG, "${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                    return true
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(request.url)
            }
        }
        setContentView(webView)
        webView.loadUrl("https://${WebViewAssetLoader.DEFAULT_DOMAIN}/game/$entry")
    }

    override fun onPause() {
        super.onPause()
        if (::webView.isInitialized) webView.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) webView.onResume()
    }

    override fun onDestroy() {
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    private fun hideSystemBars() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    /** 常见的 TyranoScript 导出布局：根目录、Electron 的 resources/app、Cordova 的 www。 */
    private fun findEntry(root: FileTree): String? =
        listOf("index.html", "resources/app/index.html", "www/index.html")
            .firstOrNull { root.resolve(it)?.isDirectory == false }

    private class GamePathHandler(private val root: FileTree) : WebViewAssetLoader.PathHandler {
        override fun handle(path: String): WebResourceResponse? {
            val file = root.resolve(Uri.decode(path)) ?: return null
            if (file.isDirectory) return null
            val stream = file.openStream() ?: return null
            return WebResourceResponse(mimeType(file.name), null, stream)
        }

        private fun mimeType(name: String): String {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "ks", "tjs", "txt" -> "text/plain"
                "js" -> "application/javascript"
                "json" -> "application/json"
                else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            }
        }
    }

    companion object {
        private const val TAG = "TyranoActivity"
        private const val EXTRA_LOCATION = "location"

        fun intent(context: Context, game: Game): Intent =
            Intent(context, TyranoActivity::class.java).putExtra(EXTRA_LOCATION, game.location)
    }
}
