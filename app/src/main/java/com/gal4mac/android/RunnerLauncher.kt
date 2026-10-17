package com.gal4mac.android

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.gal4mac.core.Game
import com.gal4mac.core.Runner
import com.gal4mac.core.RunnerKind
import com.gal4mac.core.RunnerResolver
import com.gal4mac.core.RuntimeProfile
import com.gal4mac.core.StoragePaths
import com.winlator.ExternalLaunchActivity

sealed interface LaunchResult {
    data object Started : LaunchResult
    /** 已打开外部运行器，需要用户在其中选择游戏目录。 */
    data class OpenedExternal(val runner: Runner) : LaunchResult
    data class NotInstalled(val runner: Runner) : LaunchResult
    data object NoRunner : LaunchResult
    data class Unsupported(val message: String) : LaunchResult
}

object RunnerLauncher {

    /**
     * Winlator 只公开了 MainActivity。传入 container_id 和 start_path 时，它会打开该容器的
     * 文件管理器并定位到游戏目录（见 winlator-app 的 MainActivity.onCreate）。
     * 直接运行 exe 的 XServerDisplayActivity 没有对外公开，所以还需要用户点一下主程序。
     * 参数只在 onCreate 里读取，因此用 CLEAR_TASK 保证重新创建；正在运行的 Winlator 会被关闭。
     */
    private fun winlatorIntent(containerId: Int, startPath: String): Intent =
        Intent(Intent.ACTION_MAIN)
            .setComponent(ComponentName("com.winlator", "com.winlator.MainActivity"))
            .putExtra("container_id", containerId)
            .putExtra("start_path", startPath)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    const val ACTION_RUNTIME_RESULT = "com.gal4mac.android.RUNTIME_RESULT"
    const val EXTRA_GAME_ID = "game_id"
    const val EXTRA_PLAY_SECONDS = ExternalLaunchActivity.EXTRA_PLAY_SECONDS
    const val EXTRA_ERROR = ExternalLaunchActivity.EXTRA_ERROR

    /**
     * 内置 Wine 按容器名找到（或按配置创建）游戏专属容器，直接运行 exe。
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
            .putExtra(ExternalLaunchActivity.EXTRA_CONTAINER_CONFIG, RuntimeProfile.containerConfigJson(game.engine))
            .putExtra(ExternalLaunchActivity.EXTRA_EXEC_PATH, execPath)
            .putExtra(ExternalLaunchActivity.EXTRA_CALLBACK, callback)
    }

    /** 打开内置 Winlator 的界面：首次初始化运行环境、管理容器、调整画面和操控设置。 */
    fun openWineSettings(context: Context) {
        context.startActivity(
            Intent(context, com.winlator.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun isInstalled(context: Context, runner: Runner): Boolean {
        val packageName = runner.packageName ?: return true
        return context.packageManager.getLaunchIntentForPackage(packageName) != null
    }

    fun launch(context: Context, game: Game): LaunchResult {
        val runner = game.runner ?: return LaunchResult.NoRunner
        return when (runner.kind) {
            RunnerKind.BUILT_IN_WEBVIEW -> {
                context.startActivity(TyranoActivity.intent(context, game))
                LaunchResult.Started
            }
            RunnerKind.NATIVE_INTERPRETER, RunnerKind.WINE -> {
                if (runner == RunnerResolver.RUNTIME) {
                    val execPath = RuntimeProfile.execPath(game)
                        ?: return LaunchResult.Unsupported("找不到这个游戏的启动程序。如果游戏放在 SD 卡上，请先把它移到手机存储里")
                    context.startActivity(runtimeIntent(context, game, execPath))
                    return LaunchResult.Started
                }
                val intent = runner.packageName?.let { context.packageManager.getLaunchIntentForPackage(it) }
                    ?: return LaunchResult.NotInstalled(runner)
                if (runner == RunnerResolver.WINLATOR) {
                    val path = StoragePaths.toFilePath(game.location)
                        ?: return LaunchResult.Unsupported("游戏需要放在手机存储里才能运行，暂不支持 SD 卡")
                    context.startActivity(winlatorIntent(game.winlatorContainerId, path))
                } else {
                    // 其他运行器没有公开的“打开指定目录”接口，只负责拉起它们。
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                LaunchResult.OpenedExternal(runner)
            }
        }
    }
}
