package com.gal4mac.android

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gal4mac.core.EngineDetector
import com.gal4mac.core.EngineType
import com.gal4mac.core.FileTree
import com.gal4mac.core.Game
import com.gal4mac.core.LibraryStore
import com.gal4mac.core.LocalFileTree
import com.gal4mac.core.localsend.LocalSendReceiver
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LibraryViewModel(application: Application) : AndroidViewModel(application) {

    private val store = LibraryStore(application.filesDir)
    private val detector = EngineDetector()
    private val refreshLock = Any()

    private val _games = MutableStateFlow(sorted(store.games))
    val games: StateFlow<List<Game>> = _games.asStateFlow()

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing.asStateFlow()

    private val _messages = MutableStateFlow<String?>(null)
    val messages: StateFlow<String?> = _messages.asStateFlow()

    init {
        syncReceivedGames()
        detectMissingCovers()
        autoMatchSteam()
        viewModelScope.launch {
            ReceiveHub.finished.collect { folder ->
                val app = getApplication<Application>()
                LibraryFolders.clearDismissed(app, File(ReceiveService.gamesDirectory(app), folder).absolutePath)
                syncReceivedGames()
                _messages.value = "已收到《$folder》"
            }
        }
    }

    /** 把接收目录里还不在游戏库的文件夹加入游戏库。 */
    private fun syncReceivedGames() {
        val app = getApplication<Application>()
        val root = ReceiveService.gamesDirectory(app)
        viewModelScope.launch(Dispatchers.IO) {
            val known = store.games.map { LibraryFolders.normalizeLocation(it.location) }.toSet()
            val added = root.listFiles(::isCompleteReceivedDir)
                .orEmpty()
                .filter { dir ->
                    val location = LibraryFolders.normalizeLocation(dir.absolutePath)
                    location !in known && !LibraryFolders.isDismissed(app, location)
                }
                .map { dir ->
                    val tree = LocalFileTree(dir)
                    val engine = detector.detect(tree)
                    store.upsert(Game(name = dir.name, location = dir.absolutePath, engine = engine, executable = detector.findExecutable(tree, engine)))
                        .also { detectCover(it, tree) }
                }
            if (added.isNotEmpty()) {
                refresh()
                autoMatchSteam()
            }
        }
    }

    private fun isCompleteReceivedDir(dir: File): Boolean {
        if (!dir.isDirectory || dir.name.startsWith(".")) return false
        return dir.listFiles() != null && dir.walkTopDown().none { it.name.endsWith(".part") || it.name == LocalSendReceiver.RECEIVING_MARKER }
    }

    /** 封面检测失败不影响其他流程。在 IO 线程调用。 */
    private fun detectCover(game: Game, tree: FileTree) {
        runCatching { Covers.detect(getApplication(), game, tree) }
            .onFailure { android.util.Log.w("Gal4Android", "封面检测失败：${game.name}", it) }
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
                // 同时保留写权限：导入存档、同步云存档时可能要写回游戏目录（吉里吉里等引擎的存档在游戏目录里）。
                app.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                val game = withContext(Dispatchers.IO) {
                    val tree = DocumentTree.fromTreeUri(app.contentResolver, treeUri)
                    val engine = detector.detect(tree)
                    LibraryFolders.clearDismissed(app, treeUri.toString())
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
                autoMatchSteam()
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
            LaunchResult.NoRunner -> _messages.value = "暂时还不支持这个游戏"
            is LaunchResult.Unsupported -> _messages.value = result.message
        }
        if (result == LaunchResult.Started) {
            store.update(game.id) { it.copy(lastPlayed = System.currentTimeMillis()) }
            refresh()
        }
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

    fun chooseRunner(game: Game, runnerId: String) {
        store.update(game.id) { it.copy(runnerId = runnerId) }
        refresh()
    }

    fun rename(game: Game, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == game.name) return
        store.update(game.id) { it.copy(name = trimmed) }
        refresh()
        // 改名后用新名字再自动匹配一次 Steam。
        if (game.steamAppId == null) {
            SteamAutoMatch.markTried(getApplication(), game, tried = false)
            autoMatchSteam()
        }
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
        val app = getApplication<Application>()
        store.remove(game.id)
        LibraryFolders.markDismissed(app, game.location)
        viewModelScope.launch(Dispatchers.IO) { runCatching { Covers.remove(app, game) } }
        if (game.location.startsWith("content://")) {
            val remaining = store.games
            val sharedWithRoot = LibraryFolders.roots(app).value.any { it.uri == game.location }
            if (remaining.none { it.location == game.location } && !sharedWithRoot) {
                runCatching {
                    app.contentResolver.releasePersistableUriPermission(
                        Uri.parse(game.location),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
        }
        refresh()
    }

    // ---- 供其他页面（Steam、存档、游戏库文件夹、设置）使用的通用接口 ----

    /** 修改一个游戏的记录（Steam AppID、语言环境等）。 */
    fun updateGame(game: Game, transform: (Game) -> Game) {
        store.update(game.id, transform)
        refresh()
    }

    /** 加入游戏库；同一位置已存在时只更新检测结果，保留用户数据。返回库里的记录。在任意线程调用。 */
    fun addGame(game: Game): Game {
        LibraryFolders.clearDismissed(getApplication(), game.location)
        return store.upsert(game).also {
            refresh()
            autoMatchSteam()
        }
    }

    /** 在后台给还没关联的游戏自动匹配 Steam（见 [SteamAutoMatch]）。可以重复调用。 */
    fun autoMatchSteam() {
        viewModelScope.launch {
            val matched = SteamAutoMatch.run(
                getApplication(),
                games = { store.games },
                update = { game, transform -> updateGame(game, transform) },
            )
            if (matched > 0) _messages.value = "已为 $matched 个游戏自动匹配 Steam 信息"
        }
    }

    /** 在主界面底部显示一条提示。 */
    fun showMessage(message: String) {
        _messages.value = message
    }

    fun consumeMessage() {
        _messages.value = null
    }

    private fun refresh() {
        synchronized(refreshLock) {
            _games.value = sorted(store.games)
        }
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
