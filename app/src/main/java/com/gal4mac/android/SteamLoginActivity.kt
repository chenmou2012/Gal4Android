package com.gal4mac.android

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 在网页里登录 Steam。登录成功（页面跳到商店里登录页以外的地方）后以 RESULT_OK 关闭。
 * Cookie 由 WebView 的 CookieManager 保存，[SteamSession] 之后带着它们读取云存档。
 */
class SteamLoginActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var done = false

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cookies = CookieManager.getInstance().apply { setAcceptCookie(true) }
        setContent {
            Gal4AndroidTheme {
                var loading by remember { mutableStateOf(true) }
                var canGoBack by remember { mutableStateOf(false) }
                // 国内网络常常打不开 Steam 登录页：显示说明和重试，而不是浏览器的错误页。
                var failed by remember { mutableStateOf(false) }
                BackHandler {
                    val view = webView
                    if (canGoBack && view != null && view.canGoBack()) view.goBack() else finish()
                }
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text("登录 Steam") },
                            navigationIcon = {
                                IconButton(onClick = { finish() }) { Icon(Icons.Default.Close, contentDescription = "关闭") }
                            },
                        )
                    },
                ) { padding ->
                    Column(Modifier.padding(padding).fillMaxSize()) {
                        Text(
                            "登录信息只保存在这台设备上，用来下载你的 Steam 云存档。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                        Box(Modifier.fillMaxSize()) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { context ->
                                    WebView(context).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        settings.loadWithOverviewMode = true
                                        settings.useWideViewPort = true
                                        cookies.setAcceptThirdPartyCookies(this, true)
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                                val scheme = request.url.scheme
                                                // steammobile:// 之类的链接在这里打不开，忽略。
                                                return scheme != "https" && scheme != "http"
                                            }

                                            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                                                loading = true
                                                checkSignedIn(url)
                                            }

                                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                                                if (request.isForMainFrame) {
                                                    failed = true
                                                    loading = false
                                                }
                                            }

                                            override fun onPageFinished(view: WebView, url: String) {
                                                loading = false
                                                canGoBack = view.canGoBack()
                                                checkSignedIn(url)
                                            }
                                        }
                                        loadUrl(SteamSession.LOGIN_URL)
                                        webView = this
                                    }
                                },
                            )
                            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (failed) {
                                androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                                    Column(
                                        Modifier.fillMaxSize().padding(32.dp),
                                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                                    ) {
                                        Text("打不开 Steam 登录页", style = MaterialTheme.typography.titleLarge)
                                        Text(
                                            "国内网络访问 Steam 可能不稳定。请检查网络，或打开网络加速后重试。",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            modifier = Modifier.padding(top = 12.dp, bottom = 24.dp),
                                        )
                                        androidx.compose.material3.Button(onClick = {
                                            failed = false
                                            webView?.reload() ?: Unit
                                        }) { Text("重试") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** 离开登录页、回到商店其他页面（例如云存档页）即为登录成功。 */
    private fun checkSignedIn(url: String) {
        if (done) return
        val uri = Uri.parse(url)
        if (uri.host != "store.steampowered.com" || uri.path.orEmpty().startsWith("/login")) return
        val cookies = CookieManager.getInstance()
        if (!cookies.getCookie("https://store.steampowered.com").orEmpty().contains("steamLoginSecure=")) return
        done = true
        cookies.flush()
        SteamSession.invalidate()
        setResult(Activity.RESULT_OK)
        finish()
    }

    override fun onDestroy() {
        CookieManager.getInstance().flush()
        webView?.apply {
            stopLoading()
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context) = Intent(context, SteamLoginActivity::class.java)
    }
}
