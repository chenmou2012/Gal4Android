package com.gal4mac.android

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.gal4mac.core.Game
import com.gal4mac.core.RunnerKind
import com.gal4mac.core.RuntimeProfile
import com.winlator.ExternalLaunchActivity

sealed interface LaunchResult {
    data object Started : LaunchResult
    data object NoRunner : LaunchResult
    data class Unsupported(val message: String) : LaunchResult
}

object RunnerLauncher {

    const val ACTION_RUNTIME_RESULT = "com.gal4mac.android.RUNTIME_RESULT"
    const val EXTRA_GAME_ID = "game_id"
    const val EXTRA_PLAY_SECONDS = ExternalLaunchActivity.EXTRA_PLAY_SECONDS
    const val EXTRA_ERROR = ExternalLaunchActivity.EXTRA_ERROR

    /**
     * 内置 Winlator 按容器名找到（或按配置创建）游戏专属容器，直接运行 exe。
     * 回调是指向 MainActivity 的 PendingIntent：游戏退出时由 :wine 进程发出，
     * 直接回到 Gal4Android 并带回游玩时长；必须是 MUTABLE，运行时才能填入结果。
     */
    private fun runtimeIntent(context: Context, game: Game, execPath: String): Intent {
        val result = Intent(context, MainActivity::class.java)
            .setAction(ACTION_RUNTIME_RESULT)
            .putExtra(EXTRA_GAME_ID, game.id)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val callback = PendingIntent.getActivity(
            context, game.id.hashCode(), result,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return Intent(context, ExternalLaunchActivity::class.java)
            .putExtra(ExternalLaunchActivity.EXTRA_CONTAINER_NAME, RuntimeProfile.containerName(game))
            .putExtra(ExternalLaunchActivity.EXTRA_CONTAINER_CONFIG, RuntimeProfile.containerConfigJson(game))
            .putExtra(ExternalLaunchActivity.EXTRA_EXEC_PATH, execPath)
            .putExtra(ExternalLaunchActivity.EXTRA_SHOW_FPS, FpsHudSettings.isEnabled(context))
            .putExtra(ExternalLaunchActivity.EXTRA_CALLBACK, callback)
    }

    /** 打开内置 Winlator 的界面：首次初始化运行环境、管理容器、调整画面和操控设置。 */
    fun openWineSettings(context: Context) {
        context.startActivity(
            Intent(context, com.winlator.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun launch(context: Context, game: Game): LaunchResult {
        val runner = game.runner ?: return LaunchResult.NoRunner
        return when (runner.kind) {
            RunnerKind.BUILT_IN_WEBVIEW -> {
                context.startActivity(TyranoActivity.intent(context, game))
                LaunchResult.Started
            }
            RunnerKind.WINE -> {
                val execPath = RuntimeProfile.execPath(game)
                    ?: return LaunchResult.Unsupported("找不到这个游戏的启动程序。如果游戏放在 SD 卡上，请先把它移到手机存储里")
                context.startActivity(runtimeIntent(context, game, execPath))
                LaunchResult.Started
            }
        }
    }
}
