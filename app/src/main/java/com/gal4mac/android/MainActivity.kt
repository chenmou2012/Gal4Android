package com.gal4mac.android

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue

class MainActivity : ComponentActivity() {
    private val viewModel: LibraryViewModel by viewModels()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRuntimeResult(intent)
    }

    private fun handleRuntimeResult(intent: Intent?) {
        if (intent?.action != RunnerLauncher.ACTION_RUNTIME_RESULT) return
        val gameId = intent.getStringExtra(RunnerLauncher.EXTRA_GAME_ID) ?: return
        viewModel.onRuntimeResult(
            gameId,
            intent.getLongExtra(RunnerLauncher.EXTRA_PLAY_SECONDS, 0),
            intent.getStringExtra(RunnerLauncher.EXTRA_ERROR),
        )
        // 同一个 Intent 在旋转屏幕重建时不要再处理一次。
        setIntent(Intent(this, MainActivity::class.java))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeSettings.init(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val themeMode by ThemeSettings.mode.collectAsState()
            val darkTheme = themeMode.resolveDark()
            LaunchedEffect(darkTheme) {
                val scrim = AndroidColor.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) SystemBarStyle.dark(scrim) else SystemBarStyle.light(scrim, scrim),
                    navigationBarStyle = if (darkTheme) SystemBarStyle.dark(scrim) else SystemBarStyle.light(scrim, scrim),
                )
            }
            Gal4AndroidTheme(darkTheme = darkTheme) {
                AppRoot()
            }
        }
        handleRuntimeResult(intent)
    }
}
