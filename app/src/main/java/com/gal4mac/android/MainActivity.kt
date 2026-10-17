package com.gal4mac.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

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
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            Gal4AndroidTheme {
                LibraryScreen()
            }
        }
        handleRuntimeResult(intent)
        // 只在前台时打开系统安装确认界面；在后台收到的确认请求，等回到前台再打开。
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                RunnerInstaller.pendingConfirmation.collect { pending ->
                    if (pending != null) RunnerInstaller.takeConfirmation()?.let(::startActivity)
                }
            }
        }
    }
}
