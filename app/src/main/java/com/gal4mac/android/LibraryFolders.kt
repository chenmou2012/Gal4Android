package com.gal4mac.android

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.gal4mac.core.EngineDetector
import com.gal4mac.core.Game
import com.gal4mac.core.GameRoots
import com.gal4mac.core.LocalFileTree
import com.gal4mac.core.StoragePaths
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** 一个游戏库文件夹：里面的每个子文件夹是一个游戏。 */
data class LibraryRoot(val uri: String) {
    /** 内部存储上的真实路径；SD 卡等返回 null。 */
    val path: String? get() = StoragePaths.toFilePath(uri)

    val name: String get() = path?.let { if (it == StoragePaths.PRIMARY_STORAGE) "手机存储" else File(it).name } ?: "SD 卡上的文件夹"

    /** 给用户看的位置，例如“手机存储 / Download / Games”。 */
    val displayPath: String
        get() = path?.removePrefix(StoragePaths.PRIMARY_STORAGE)?.split('/')?.filter { it.isNotEmpty() }
            ?.let { (listOf("手机存储") + it).joinToString(" / ") } ?: "暂不支持 SD 卡，请把游戏放到手机存储里"
}

/** 扫描结果，用于提示用户。 */
data class ScanResult(val added: List<String>, val needsPermission: Boolean, val unsupported: Int)

/**
 * 游戏库位置（对应 Gal4Mac 的 LibraryManager 的多个游戏库根目录）。
 *
 * 用户通过系统文件夹选择器添加文件夹，保存在 SharedPreferences("library")。
 * 扫描时直接读文件（比 SAF 快得多；内置 Wine 本来也要用真实路径运行游戏），
 * 所以需要存储权限；游戏记录的位置是真实路径。
 */
object LibraryFolders {
    private const val PREFS = "library"
    private const val KEY_ROOTS = "roots"
    private const val KEY_DISMISSED = "dismissed_games"

    private val dismissedLock = Any()
    private val _roots = MutableStateFlow<List<LibraryRoot>?>(null)
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    private var autoScanned = false

    fun roots(context: Context): StateFlow<List<LibraryRoot>> {
        if (_roots.value == null) _roots.value = load(context)
        @Suppress("UNCHECKED_CAST")
        return _roots as StateFlow<List<LibraryRoot>>
    }

    private fun load(context: Context): List<LibraryRoot> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ROOTS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { LibraryRoot(array.getString(it)) }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, roots: List<LibraryRoot>) {
        _roots.value = roots
        val array = JSONArray().apply { roots.forEach { put(it.uri) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_ROOTS, array.toString()).apply()
    }

    /** 添加一个文件夹并保留访问权限。已存在时返回 false。 */
    fun add(context: Context, uri: Uri): Boolean {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val current = roots(context).value
        if (current.any { it.uri == uri.toString() }) return false
        clearDismissedUnder(context, uri.toString())
        save(context, current + LibraryRoot(uri.toString()))
        return true
    }

    /** 将游戏位置规范化为可持久化对比的路径或 URI。 */
    fun normalizeLocation(location: String): String {
        val path = StoragePaths.toFilePath(location) ?: location
        return if (path.startsWith("/")) File(path).absolutePath else path
    }

    fun isDismissed(context: Context, location: String): Boolean = synchronized(dismissedLock) {
        normalizeLocation(location) in loadDismissedLocked(context)
    }

    fun markDismissed(context: Context, location: String) {
        val normalized = normalizeLocation(location)
        synchronized(dismissedLock) {
            val current = loadDismissedLocked(context)
            if (current.add(normalized)) saveDismissedLocked(context, current)
        }
    }

    fun clearDismissed(context: Context, location: String) {
        val normalized = normalizeLocation(location)
        synchronized(dismissedLock) {
            val current = loadDismissedLocked(context)
            if (current.remove(normalized)) saveDismissedLocked(context, current)
        }
    }

    fun clearDismissedUnder(context: Context, rootLocation: String) {
        val normalized = normalizeLocation(rootLocation)
        val prefix = if (normalized.startsWith("content://")) null else "${normalized.trimEnd('/')}/"
        synchronized(dismissedLock) {
            val current = loadDismissedLocked(context)
            if (current.removeAll { it == normalized || (prefix != null && it.startsWith(prefix)) }) {
                saveDismissedLocked(context, current)
            }
        }
    }

    private fun loadDismissedLocked(context: Context): MutableSet<String> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_DISMISSED, null) ?: return mutableSetOf()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapTo(mutableSetOf()) { array.getString(it) }
        }.getOrDefault(mutableSetOf())
    }

    private fun saveDismissedLocked(context: Context, dismissed: Set<String>) {
        val array = JSONArray().apply { dismissed.forEach(::put) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_DISMISSED, array.toString()).apply()
    }

    /** 不再扫描这个文件夹；已经加入游戏库的游戏保留。 */
    fun remove(context: Context, root: LibraryRoot, games: List<Game>) {
        save(context, roots(context).value.filterNot { it.uri == root.uri })
        // 同一个文件夹也被当作游戏导入过时，不能收回权限。
        if (games.none { it.location == root.uri }) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(root.uri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
    }

    val storagePermissions = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)

    fun hasStoragePermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** 用户点“重新扫描”或添加文件夹后调用。结果通过 [LibraryViewModel.showMessage] 提示。 */
    fun scan(context: Context, viewModel: LibraryViewModel, quiet: Boolean = false) {
        if (_scanning.value) return
        val app = context.applicationContext
        viewModel.viewModelScope.launch {
            _scanning.value = true
            try {
                val result = withContext(Dispatchers.IO) { scanBlocking(app, viewModel) }
                val message = when {
                    result.needsPermission -> "需要允许访问手机存储，才能读取游戏库文件夹"
                    result.added.size == 1 -> "发现新游戏《${result.added[0]}》"
                    result.added.isNotEmpty() -> "发现 ${result.added.size} 个新游戏"
                    result.unsupported > 0 -> "暂不支持 SD 卡上的文件夹，请把游戏放到手机存储里"
                    else -> "没有发现新游戏"
                }
                if (!quiet || result.added.isNotEmpty()) viewModel.showMessage(message)
            } catch (e: Exception) {
                if (!quiet) viewModel.showMessage("扫描没有完成，请稍后再试")
            } finally {
                _scanning.value = false
            }
        }
    }

    /** App 启动时在后台扫描一次，只在有新游戏时提示。没有权限时不打扰用户。 */
    fun autoScan(context: Context, viewModel: LibraryViewModel) {
        if (autoScanned) return
        autoScanned = true
        if (roots(context).value.isEmpty() || !hasStoragePermission(context)) return
        scan(context, viewModel, quiet = true)
    }

    private fun scanBlocking(context: Context, viewModel: LibraryViewModel): ScanResult {
        val detector = EngineDetector()
        val known = viewModel.games.value.map { normalizeLocation(it.location) }.toMutableSet()
        val added = mutableListOf<String>()
        var unsupported = 0
        var needsPermission = false

        fun addIfGame(folder: File, name: String) {
            val relative = GameRoots.find(LocalFileTree(folder), maxDepth = 2, detector = detector) ?: return
            val dir = relative.fold(folder) { parent, part -> File(parent, part) }
            val normalized = normalizeLocation(dir.absolutePath)
            if (normalized in known || isDismissed(context, normalized)) return
            known += normalized
            val tree = LocalFileTree(dir)
            val engine = detector.detect(tree)
            val game = viewModel.addGame(
                Game(name = name, location = dir.absolutePath, engine = engine, executable = detector.findExecutable(tree, engine)),
            )
            runCatching { Covers.detect(context, game, tree) }
            added += game.name
        }

        for (root in roots(context).value) {
            val path = root.path
            if (path == null) {
                unsupported++
                continue
            }
            val dir = File(path)
            val children = dir.listFiles()
            if (children == null) {
                needsPermission = needsPermission || !hasStoragePermission(context)
                continue
            }
            // 用户选的就是一个游戏文件夹。
            if (GameRoots.isGame(LocalFileTree(dir), detector)) {
                addIfGame(dir, dir.name)
                continue
            }
            children
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .sortedBy { it.name.lowercase() }
                .forEach { child -> runCatching { addIfGame(child, child.name) } }
        }
        return ScanResult(added, needsPermission, unsupported)
    }
}
