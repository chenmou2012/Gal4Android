package com.gal4mac.android

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gal4mac.core.EngineDetector
import com.gal4mac.core.Game
import com.gal4mac.core.LibraryStore
import com.gal4mac.core.LocalFileTree
import com.gal4mac.core.Runner
import com.gal4mac.core.RunnerDownloader
import com.gal4mac.core.RunnerResolver
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 按需安装运行器的流程状态。 */
sealed interface RunnerSetup {
    val runner: Runner

    data class Confirm(override val runner: Runner) : RunnerSetup
    data class Downloading(override val runner: Runner, val progress: Float) : RunnerSetup
    data class Installing(override val runner: Runner) : RunnerSetup
}

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val store = LibraryStore(application.filesDir)
    private val detector = EngineDetector()

    private val _games = MutableStateFlow(sorted(store.games))
    val games: StateFlow<List<Game>> = _games.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _messages = MutableStateFlow<String?>(null)
    val messages: StateFlow<String?> = _messages.asStateFlow()

    private val _runnerSetup = MutableStateFlow<RunnerSetup?>(null)
    val runnerSetup: StateFlow<RunnerSetup?> = _runnerSetup.asStateFlow()
    private var setupJob: Job? = null

    init {
        syncReceivedGames()
        viewModelScope.launch {
            ReceiveHub.finished.collect { folder ->
                syncReceivedGames()
                _messages.value = "已收到《$folder》"
            }
        }
        viewModelScope.launch {
            RunnerInstaller.events.collect { event ->
                _runnerSetup.value = null
                _messages.value = when (event) {
                    is InstallEvent.Succeeded -> {
                        val name = RunnerResolver.byId(event.runnerId)?.displayName
                        "已安装 $name，可以启动游戏了"
                    }
                    is InstallEvent.Failed -> event.message
                }
            }
        }
    }

    /** 把接收目录里还不在游戏库的文件夹加入游戏库。 */
    private fun syncReceivedGames() {
        val root = ReceiveService.gamesDirectory(getApplication())
        viewModelScope.launch(Dispatchers.IO) {
            val known = store.games.map { it.location }.toSet()
            val added = root.listFiles { f -> f.isDirectory && f.listFiles()?.none { it.name.endsWith(".part") } != false }
                .orEmpty()
                .filter { it.absolutePath !in known }
                .map { dir ->
                    val tree = LocalFileTree(dir)
                    val engine = detector.detect(tree)
                    store.upsert(Game(name = dir.name, location = dir.absolutePath, engine = engine, executable = detector.findExecutable(tree, engine)))
                }
            if (added.isNotEmpty()) refresh()
        }
    }

    fun importTree(treeUri: Uri) {
        val app = getApplication<Application>()
        // 持久化读权限，否则重启 App 后就无法再访问这个目录。
        app.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)

        viewModelScope.launch {
            _importing.value = true
            try {
                val game = withContext(Dispatchers.IO) {
                    val tree = DocumentTree.fromTreeUri(app.contentResolver, treeUri)
                    val engine = detector.detect(tree)
                    store.upsert(
                        Game(
                            name = tree.name,
                            location = treeUri.toString(),
                            engine = engine,
                            executable = detector.findExecutable(tree, engine),
                        ),
                    )
                }
                refresh()
                _messages.value = "已添加《${game.name}》：${game.engine.displayName}"
            } catch (e: Exception) {
                _messages.value = "导入失败：${e.message}"
            } finally {
                _importing.value = false
            }
        }
    }

    /** [context] 必须是 Activity，用于在当前任务栈中打开运行器。 */
    fun launch(context: Context, game: Game) {
        val result = RunnerLauncher.launch(context, game)
        when (result) {
            LaunchResult.Started -> Unit
            is LaunchResult.OpenedExternal -> _messages.value = result.runner.hint
            is LaunchResult.NotInstalled -> {
                val download = result.runner.download
                _messages.value = when {
                    download == null -> "未安装 ${result.runner.displayName}，请先自行安装"
                    !download.isInstallable(Build.VERSION.SDK_INT) ->
                        "${result.runner.displayName} ${download.version} 太旧，Android 14 及以上无法安装，请换用其他运行器"
                    else -> {
                        _runnerSetup.value = RunnerSetup.Confirm(result.runner)
                        null
                    }
                }
            }
            LaunchResult.NoRunner -> _messages.value = "未识别的引擎，暂无可用的运行器"
            is LaunchResult.Unsupported -> _messages.value = result.message
        }
        if (result == LaunchResult.Started || result is LaunchResult.OpenedExternal) {
            store.update(game.id) { it.copy(lastPlayed = System.currentTimeMillis()) }
            refresh()
        }
    }

    /** 用户确认后下载并安装运行器。 */
    fun installRunner() {
        val runner = _runnerSetup.value?.runner ?: return
        val download = runner.download ?: return
        val app = getApplication<Application>()
        setupJob = viewModelScope.launch {
            _runnerSetup.value = RunnerSetup.Downloading(runner, 0f)
            try {
                var lastPercent = -1
                val apk = runInterruptible(Dispatchers.IO) {
                    RunnerDownloader.download(download, File(app.cacheDir, "runners")) { done, total ->
                        val percent = (done * 100 / total).toInt()
                        if (percent != lastPercent) {
                            lastPercent = percent
                            _runnerSetup.value = RunnerSetup.Downloading(runner, percent / 100f)
                        }
                    }
                }
                _runnerSetup.value = RunnerSetup.Installing(runner)
                withContext(Dispatchers.IO) { RunnerInstaller.install(app, runner, apk) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _runnerSetup.value = null
                _messages.value = "${runner.displayName} 安装失败：${e.message}"
            }
        }
    }

    fun cancelRunnerSetup() {
        setupJob?.cancel()
        setupJob = null
        _runnerSetup.value = null
    }

    /** 运行时回调：游戏退出（累加游玩时长）或启动失败。 */
    fun onRuntimeResult(gameId: String, playSeconds: Long, error: String?) {
        if (error != null) {
            _messages.value = error
            return
        }
        store.update(gameId) { it.copy(playSeconds = it.playSeconds + playSeconds) }
        refresh()
        _messages.value = "本次游玩 ${formatDuration(playSeconds)}"
    }

    fun setWinlatorContainer(game: Game, containerId: Int) {
        store.update(game.id) { it.copy(winlatorContainerId = containerId) }
        refresh()
    }

    fun chooseRunner(game: Game, runnerId: String) {
        store.update(game.id) { it.copy(runnerId = runnerId) }
        refresh()
    }

    fun remove(game: Game) {
        store.remove(game.id)
        if (game.location.startsWith("content://")) {
            runCatching {
                getApplication<Application>().contentResolver.releasePersistableUriPermission(
                    Uri.parse(game.location), Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        refresh()
    }

    fun consumeMessage() {
        _messages.value = null
    }

    private fun refresh() {
        _games.value = sorted(store.games)
    }

    fun startReceiving() = ReceiveService.start(getApplication())
    fun stopReceiving() = ReceiveService.stop(getApplication())

    private fun sorted(games: List<Game>) =
        games.sortedWith(compareByDescending<Game> { it.lastPlayed ?: 0L }.thenBy { it.name })
}

/** 与 Gal4Mac 的 Game.formatDuration 相同的格式。 */
fun formatDuration(seconds: Long): String = when {
    seconds < 60 -> "${seconds}秒"
    seconds < 3600 -> "${seconds / 60}分钟"
    seconds < 86400 -> (seconds / 3600).let { h -> val m = seconds % 3600 / 60; if (m == 0L) "${h}小时" else "${h}小时${m}分" }
    else -> (seconds / 86400).let { d -> val h = seconds % 86400 / 3600; if (h == 0L) "${d}天" else "${d}天${h}小时" }
}
