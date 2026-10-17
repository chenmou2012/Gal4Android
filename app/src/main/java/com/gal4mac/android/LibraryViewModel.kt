package com.gal4mac.android

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gal4mac.core.EngineDetector
import com.gal4mac.core.EngineType
import com.gal4mac.core.FileTree
import com.gal4mac.core.Game
import com.gal4mac.core.LibraryStore
import com.gal4mac.core.LocalFileTree
import com.gal4mac.core.Runner
import com.gal4mac.core.RunnerDownloader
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
        detectMissingCovers()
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
                    is InstallEvent.Succeeded -> "安装完成，可以开始玩了"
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
                        .also { detectCover(it, tree) }
                }
            if (added.isNotEmpty()) refresh()
        }
    }

    /** 封面检测失败不影响其他流程。在 IO 线程调用。 */
    private fun detectCover(game: Game, tree: FileTree) {
        runCatching { Covers.detect(getApplication(), game, tree) }
    }

    /** 给还没有封面的老游戏在后台找一次封面。 */
    private fun detectMissingCovers() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            store.games
                .filter { !Covers.file(app, it).exists() }
                .forEach { game -> runCatching { detectCover(game, GameFiles.open(app, game.location)) } }
        }
    }

    fun importTree(treeUri: Uri) {
        val app = getApplication<Application>()

        viewModelScope.launch {
            _importing.value = true
            try {
                // 持久化读权限，否则重启 App 后就无法再访问这个目录。
                app.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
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
                    ).also { detectCover(it, tree) }
                }
                refresh()
                _messages.value = if (game.engine == EngineType.UNKNOWN) {
                    "已添加《${game.name}》，但暂时还不支持这个游戏"
                } else {
                    "已添加《${game.name}》"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.value = "添加失败，请换一个文件夹试试"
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
                    download == null -> "需要先安装 ${result.runner.displayName} 才能玩"
                    !download.isInstallable(Build.VERSION.SDK_INT) ->
                        "${result.runner.displayName} 版本太老，装不到这台设备上，请换回「内置运行环境」试试"
                    else -> {
                        _runnerSetup.value = RunnerSetup.Confirm(result.runner)
                        null
                    }
                }
            }
            LaunchResult.NoRunner -> _messages.value = "暂时还不支持这个游戏"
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
                _messages.value = "${runner.displayName} 下载没有完成，请检查网络后再试"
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
        if (playSeconds > 0) _messages.value = "这次玩了 ${formatDuration(playSeconds)}"
    }

    fun setWinlatorContainer(game: Game, containerId: Int) {
        store.update(game.id) { it.copy(winlatorContainerId = containerId) }
        refresh()
    }

    fun chooseRunner(game: Game, runnerId: String) {
        store.update(game.id) { it.copy(runnerId = runnerId) }
        refresh()
    }

    fun rename(game: Game, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == game.name) return
        store.update(game.id) { it.copy(name = trimmed) }
        refresh()
    }

    /** 用户从相册选的封面。 */
    fun setCover(game: Game, uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Covers.import(app, game, uri) }.getOrDefault(false) }
            _messages.value = if (ok) "封面已更换" else "这张图片无法使用"
        }
    }

    fun remove(game: Game) {
        store.remove(game.id)
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) { runCatching { Covers.remove(app, game) } }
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
