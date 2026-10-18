package com.gal4mac.android

import android.app.Application
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gal4mac.core.ArchiveFormat
import com.gal4mac.core.Archives
import com.gal4mac.core.EngineDetector
import com.gal4mac.core.EngineType
import com.gal4mac.core.Game
import com.gal4mac.core.GameRoots
import com.gal4mac.core.LocalFileTree
import com.gal4mac.core.VolumeCheck
import com.gal4mac.core.VolumeStyle
import com.gal4mac.core.WineLocale
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.channels.SeekableByteChannel
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel

/** 导入向导的四步，与 Gal4Mac 的 ImportWizardView 相同。 */
enum class ImportStep(val title: String) {
    SOURCE("选择来源"),
    EXTRACT("解压文件"),
    CONFIGURE("名称与配置"),
    DONE("完成导入"),
}

sealed interface ImportState {
    data object Idle : ImportState

    /** 下载或解压中。[progress] 为 null 时不确定进度。 */
    data class Working(
        val step: ImportStep,
        val title: String,
        val progress: Float?,
        val detail: String? = null,
    ) : ImportState

    /** 7z 压缩包需要密码；[wrong] 表示上次输入的密码不对。 */
    data class NeedPassword(val archiveName: String, val wrong: Boolean) : ImportState

    /** 解压完成，确认名字和语言环境。 */
    data class Configure(
        val suggestedName: String,
        val engine: EngineType,
        val executable: String?,
    ) : ImportState

    data class Done(val game: Game) : ImportState

    data class Failed(val title: String, val message: String) : ImportState
}

/** 不需要重试的失败，直接把文字显示给用户。 */
private class ImportProblem(val title: String, override val message: String) : Exception(message)

/** 压缩包的来源：用户选的文件（可能是一组分卷），或下载好的文件。 */
private sealed interface ArchiveSource {
    val displayName: String

    data class Documents(val uris: List<Uri>, val names: List<String>, override val displayName: String) : ArchiveSource
    data class Downloaded(val file: File, override val displayName: String) : ArchiveSource
}

/**
 * 从压缩包或下载链接导入游戏。解压到 App 专属目录下的 ImportTemp，确认后移到
 * [ReceiveService.gamesDirectory]（同一个存储卷，移动很快；Wine 也能从这里运行游戏）。
 */
class ImportViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state.asStateFlow()

    private val detector = EngineDetector()
    private var job: Job? = null
    private var source: ArchiveSource? = null
    /** 解压出来的游戏目录（在临时目录里），确认后再移走。 */
    private var extractedRoot: File? = null
    @Volatile private var connection: HttpURLConnection? = null

    private val app get() = getApplication<Application>()
    private val tempBase get() = File(ReceiveService.gamesDirectory(app).parentFile, "ImportTemp")
    /** 每次导入用单独的临时目录，后台清理上一次的文件时不会误删这一次的。 */
    private var tempRoot: File = File(tempBase, "0")

    init {
        // 上次被系统杀掉时留下的临时文件。
        viewModelScope.launch(Dispatchers.IO) { tempBase.deleteRecursively() }
    }

    private fun newSession() {
        cleanup()
        tempRoot = File(tempBase, System.nanoTime().toString())
    }

    // ---------- 入口 ----------

    /** 用户选好了压缩包（一个文件，或一组分卷）。 */
    fun importArchives(uris: List<Uri>) {
        if (uris.isEmpty() || job?.isActive == true) return
        newSession()
        job = viewModelScope.launch {
            _state.value = ImportState.Working(ImportStep.SOURCE, "正在读取压缩包", null)
            try {
                val names = withContext(Dispatchers.IO) { uris.map(::displayName) }
                val check = Archives.checkVolumes(names)
                val ordered = when (check) {
                    is VolumeCheck.Ok -> check.order
                    else -> throw volumeProblem(check)
                }
                val sortedUris = ordered.map { uris[it] }
                val sortedNames = ordered.map { names[it] }
                source = ArchiveSource.Documents(sortedUris, sortedNames, sortedNames.first())
                extract(password = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /** 从 HTTP/HTTPS 直链下载压缩包再解压。 */
    fun importLink(text: String) {
        val url = Archives.normalizeDownloadUrl(text) ?: run {
            _state.value = ImportState.Failed("链接不对", "请填写以 http:// 或 https:// 开头的下载链接。")
            return
        }
        if (job?.isActive == true) return
        newSession()
        job = viewModelScope.launch {
            _state.value = ImportState.Working(ImportStep.SOURCE, "正在连接", null)
            try {
                val file = withContext(Dispatchers.IO) { download(url) }
                source = ArchiveSource.Downloaded(file, file.name)
                extract(password = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun submitPassword(password: String) {
        if (job?.isActive == true || source == null) return
        job = viewModelScope.launch {
            try {
                extract(password.takeIf { it.isNotEmpty() })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /** 确认名字和语言环境，加入游戏库。 */
    fun confirm(name: String, locale: WineLocale, library: LibraryViewModel) {
        val root = extractedRoot ?: return
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            _state.value = ImportState.Working(ImportStep.CONFIGURE, "正在加入游戏库", null)
            try {
                val game = withContext(Dispatchers.IO) {
                    val target = uniqueDirectory(ReceiveService.gamesDirectory(app), Archives.safeFolderName(name))
                    if (!root.renameTo(target)) {
                        // 不在同一个存储卷上时退回到复制。
                        if (!root.copyRecursively(target, overwrite = false)) throw IOException("copy failed")
                    }
                    val tree = LocalFileTree(target)
                    val engine = detector.detect(tree)
                    val added = library.addGame(
                        Game(
                            name = name.trim().ifEmpty { target.name },
                            location = target.absolutePath,
                            engine = engine,
                            executable = detector.findExecutable(tree, engine),
                            locale = locale,
                        ),
                    )
                    runCatching { Covers.detect(app, added, tree) }
                    added
                }
                cleanup()
                _state.value = ImportState.Done(game)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(ImportProblem("没能加入游戏库", "整理游戏文件时出错了，请确认手机还有足够的空间后再试一次。"))
            }
        }
    }

    /** 取消正在进行的下载或解压，或放弃这次导入；清理临时文件。 */
    fun cancel() {
        job?.cancel()
        job = null
        connection?.disconnect()
        cleanup()
        _state.value = ImportState.Idle
    }

    /** 关闭结果对话框。 */
    fun dismiss() = cancel()

    override fun onCleared() {
        connection?.disconnect()
        tempBase.deleteRecursively()
    }

    // ---------- 解压 ----------

    private suspend fun extract(password: String?) {
        val src = source ?: return
        _state.value = ImportState.Working(ImportStep.EXTRACT, "正在解压", null, src.displayName)
        val root = withContext(Dispatchers.IO) {
            val output = File(tempRoot, "content").apply { deleteRecursively(); mkdirs() }
            openChannel(src).use { opened ->
                val header = ByteArray(8)
                opened.channel.position(0)
                val read = opened.channel.read(java.nio.ByteBuffer.wrap(header))
                opened.channel.position(0)
                val format = Archives.formatOf(src.displayName, header.copyOf(maxOf(read, 0)))
                when (format) {
                    ArchiveFormat.ZIP -> extractZip(opened.channel, src.displayName, output)
                    ArchiveFormat.SEVEN_ZIP -> extractSevenZip(opened.channel, src.displayName, password, output)
                    ArchiveFormat.RAR -> throw ImportProblem("暂不支持 RAR", RAR_HINT)
                    ArchiveFormat.UNKNOWN -> throw ImportProblem(
                        "打不开这个文件",
                        "它看起来不是压缩包。目前支持 zip 和 7z 格式。",
                    )
                }
            }
            val relative = GameRoots.find(LocalFileTree(output), maxDepth = 4)
            val gameDir = relative?.fold(output) { dir, part -> File(dir, part) } ?: output
            // 解压出来只有一个文件夹时，即使认不出游戏，也用这个文件夹。
            val single = output.listFiles()?.singleOrNull()?.takeIf { relative == null && it.isDirectory }
            single ?: gameDir
        }
        extractedRoot = root
        val tree = LocalFileTree(root)
        val engine = withContext(Dispatchers.IO) { detector.detect(tree) }
        val executable = withContext(Dispatchers.IO) { detector.findExecutable(tree, engine) }
        val output = File(tempRoot, "content")
        val name = if (root == output) Archives.gameName(src.displayName) else root.relativeTo(output).invariantSeparatorsPath.substringBefore('/')
        _state.value = ImportState.Configure(name, engine, executable)
    }

    private suspend fun extractZip(channel: SeekableByteChannel, name: String, output: File) {
        // 文件名编码自己判断：先按 UTF-8 打开，没有 UTF-8 标志的条目再按猜出的编码解码原始字节。
        val zip = ZipFile(channel, name, "UTF8", true)
        zip.use {
            val entries = zip.entries.toList()
            if (entries.any { it.generalPurposeBit.usesEncryption() }) {
                throw ImportProblem(
                    "这个压缩包设置了密码",
                    "带密码的 zip 暂时打不开。请先用手机上的解压软件解压，再用「选择游戏文件夹」添加；带密码的 7z 可以直接导入。",
                )
            }
            val legacy = entries.filter { !it.generalPurposeBit.usesUTF8ForNames() }
            val charset = Archives.guessZipCharset(legacy.map { it.rawName ?: ByteArray(0) })
            val total = entries.sumOf { it.size.coerceAtLeast(0) }
            checkSpace(total)
            val progress = Progress(total, name)
            for (entry in entries) {
                coroutineContext.ensureActive()
                if (entry.isUnixSymlink) continue
                val entryName = if (entry.generalPurposeBit.usesUTF8ForNames() || entry.rawName == null) {
                    entry.name
                } else {
                    String(entry.rawName, charset)
                }
                val path = Archives.safeEntryPath(entryName) ?: continue
                val target = File(output, path)
                if (entry.isDirectory) {
                    target.mkdirs()
                    continue
                }
                if (!zip.canReadEntryData(entry)) {
                    throw ImportProblem("打不开这个压缩包", "压缩包用了暂不支持的压缩方式。请先用解压软件解压，再添加文件夹。")
                }
                target.parentFile?.mkdirs()
                zip.getInputStream(entry).use { copy(it, target, progress) }
            }
        }
    }

    private suspend fun extractSevenZip(channel: SeekableByteChannel, name: String, password: String?, output: File) {
        val archive = try {
            if (password == null) SevenZFile(channel, name) else SevenZFile(channel, name, password.toCharArray())
        } catch (e: PasswordRequiredException) {
            throw NeedPassword()
        } catch (e: IOException) {
            if (password != null) throw NeedPassword(wrong = true)
            throw ImportProblem("打不开这个压缩包", "压缩包可能没下载完整或已经损坏。")
        } catch (e: OutOfMemoryError) {
            // 密码不对时头部会解出乱码，可能申请超大内存。
            if (password != null) throw NeedPassword(wrong = true)
            throw ImportProblem("打不开这个压缩包", "压缩包可能已经损坏。")
        }
        archive.use {
            val total = archive.entries.sumOf { if (it.hasStream()) it.size else 0L }
            checkSpace(total)
            val progress = Progress(total, name)
            try {
                while (true) {
                    val entry = archive.nextEntry ?: break
                    coroutineContext.ensureActive()
                    if (entry.isAntiItem) continue
                    val path = Archives.safeEntryPath(entry.name ?: continue) ?: continue
                    val target = File(output, path)
                    if (entry.isDirectory) {
                        target.mkdirs()
                        continue
                    }
                    target.parentFile?.mkdirs()
                    if (!entry.hasStream()) {
                        target.createNewFile()
                        continue
                    }
                    copy(SevenZEntryStream(archive), target, progress)
                }
            } catch (e: PasswordRequiredException) {
                throw NeedPassword()
            } catch (e: IOException) {
                if (password != null && e !is ImportProblemIO) throw NeedPassword(wrong = true)
                throw e
            }
        }
    }

    private suspend fun copy(input: InputStream, target: File, progress: Progress) {
        val buffer = ByteArray(256 * 1024)
        try {
            target.outputStream().use { out ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    progress.add(n.toLong())
                }
            }
        } catch (e: IOException) {
            if (target.parentFile?.usableSpace?.let { it < 16L * 1024 * 1024 } == true) {
                throw ImportProblemIO("手机空间不够了，请清理一些空间后再试。")
            }
            throw e
        }
        coroutineContext.ensureActive()
    }

    /** 每解压一点更新一次进度，限制刷新频率。 */
    private inner class Progress(private val total: Long, private val name: String) {
        private var done = 0L
        private var lastUpdate = 0L

        fun add(bytes: Long) {
            done += bytes
            val now = System.currentTimeMillis()
            if (now - lastUpdate < 100) return
            lastUpdate = now
            val fraction = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
            _state.value = ImportState.Working(
                ImportStep.EXTRACT, "正在解压", fraction,
                if (total > 0) "${formatSize(done)} / ${formatSize(total)}" else name,
            )
        }
    }

    private fun checkSpace(needed: Long) {
        val free = tempRoot.apply { mkdirs() }.usableSpace
        if (needed > 0 && free in 1 until needed + 64L * 1024 * 1024) {
            throw ImportProblem(
                "手机空间不够",
                "解压需要约 ${formatSize(needed)}，现在只剩 ${formatSize(free)}。请清理一些空间后再试。",
            )
        }
    }

    // ---------- 打开文件 ----------

    private class OpenedChannel(val channel: SeekableByteChannel, private val resources: List<Closeable>) : Closeable {
        override fun close() {
            runCatching { channel.close() }
            resources.forEach { runCatching { it.close() } }
        }
    }

    private suspend fun openChannel(src: ArchiveSource): OpenedChannel = when (src) {
        is ArchiveSource.Downloaded -> {
            val file = RandomAccessFile(src.file, "r")
            OpenedChannel(file.channel, listOf(file))
        }
        is ArchiveSource.Documents -> {
            val resources = mutableListOf<Closeable>()
            try {
                val channels = src.uris.mapIndexed { index, uri -> openDocument(uri, src.names[index], resources) }
                val channel = if (channels.size == 1) channels[0] else MultiReadOnlySeekableByteChannel.forSeekableByteChannels(*channels.toTypedArray())
                OpenedChannel(channel, resources)
            } catch (e: Throwable) {
                resources.forEach { runCatching { it.close() } }
                throw e
            }
        }
    }

    /**
     * 直接按文件描述符随机读取，不用先复制一份；
     * 网盘等不支持随机读取的来源，先复制到临时目录。
     */
    private suspend fun openDocument(uri: Uri, name: String, resources: MutableList<Closeable>): SeekableByteChannel {
        val resolver = app.contentResolver
        val pfd: ParcelFileDescriptor? = runCatching { resolver.openFileDescriptor(uri, "r") }.getOrNull()
        if (pfd != null) {
            val stream = FileInputStream(pfd.fileDescriptor)
            val seekable = runCatching {
                stream.channel.position(0)
                stream.channel.size() > 0
            }.getOrDefault(false)
            if (seekable) {
                resources += stream
                resources += pfd
                return stream.channel
            }
            runCatching { stream.close() }
            runCatching { pfd.close() }
        }
        _state.value = ImportState.Working(ImportStep.SOURCE, "正在读取压缩包", null, name)
        val copy = File(tempRoot.apply { mkdirs() }, "source-${resources.size}-${System.nanoTime()}")
        (resolver.openInputStream(uri) ?: throw ImportProblem("打不开这个文件", "请换一个文件试试。")).use { input ->
            copy.outputStream().use { out ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
            }
        }
        val file = RandomAccessFile(copy, "r")
        resources += file
        return file.channel
    }

    private fun displayName(uri: Uri): String =
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "压缩包"

    // ---------- 下载 ----------

    private suspend fun download(url: String): File {
        var current = URL(url)
        var conn: HttpURLConnection
        var redirects = 0
        while (true) {
            conn = (current.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "Gal4Android")
            }
            connection = conn
            val code = try {
                conn.responseCode
            } catch (e: IOException) {
                coroutineContext.ensureActive()
                throw ImportProblem("连不上这个链接", "请检查网络，或确认链接能直接下载文件。")
            }
            if (code in 300..399 && redirects < 8) {
                val location = conn.getHeaderField("Location") ?: break
                conn.disconnect()
                current = URL(current, location)
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw ImportProblem("下载失败", "服务器返回了错误（$code）。请确认链接还有效。")
            }
            break
        }
        val type = conn.contentType.orEmpty()
        if (type.startsWith("text/html")) {
            conn.disconnect()
            throw ImportProblem(
                "这不是下载链接",
                "这个链接打开的是网页，不是文件。请在网页里找到真正的下载地址（通常以 .zip 或 .7z 结尾）。",
            )
        }
        val name = Archives.downloadFileName(current.toString(), conn.getHeaderField("Content-Disposition"))
        val total = conn.contentLengthLong
        if (total > 0) checkSpace(total * 2)
        val dir = File(tempRoot, "download").apply { mkdirs() }
        val target = File(dir, name)
        var done = 0L
        var lastUpdate = 0L
        try {
            conn.inputStream.use { input ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastUpdate >= 150) {
                            lastUpdate = now
                            _state.value = ImportState.Working(
                                ImportStep.SOURCE, "正在下载",
                                if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null,
                                if (total > 0) "${formatSize(done)} / ${formatSize(total)}" else "已下载 ${formatSize(done)}",
                            )
                        }
                    }
                }
            }
        } catch (e: IOException) {
            coroutineContext.ensureActive()
            throw ImportProblem("下载中断了", "网络不稳定或链接失效。请检查网络后再试一次。")
        } finally {
            conn.disconnect()
            connection = null
        }
        if (total > 0 && done < total) throw ImportProblem("下载中断了", "文件没有下载完整，请再试一次。")
        return target
    }

    // ---------- 工具 ----------

    private fun fail(e: Exception) {
        _state.value = when (e) {
            is NeedPassword -> ImportState.NeedPassword(source?.displayName.orEmpty(), e.wrong)
            is ImportProblem -> ImportState.Failed(e.title, e.message)
            is ImportProblemIO -> ImportState.Failed("没能完成导入", e.message ?: "")
            else -> {
                android.util.Log.w("Gal4Android", "导入失败", e)
                ImportState.Failed("没能完成导入", "压缩包可能没下载完整或已经损坏。请换一个文件试试。")
            }
        }
        if (e !is NeedPassword) cleanup()
    }

    private fun cleanup() {
        extractedRoot = null
        source = null
        val dir = tempRoot
        // 在后台删除，大目录也不会卡住界面。
        viewModelScope.launch(Dispatchers.IO) { dir.deleteRecursively() }
    }

    private fun volumeProblem(check: VolumeCheck): ImportProblem = when (check) {
        is VolumeCheck.Unsupported -> when (check.style) {
            VolumeStyle.RAR_PART, VolumeStyle.RAR_OLD -> ImportProblem("暂不支持 RAR", RAR_HINT)
            else -> ImportProblem(
                "暂不支持这种分卷",
                "这是 zip 自带的分卷（.z01、.z02……），暂时打不开。请先用解压软件解压，再添加文件夹。",
            )
        }
        is VolumeCheck.Missing -> ImportProblem(
            "分卷不完整",
            "这是分卷压缩包，还缺少第 ${check.missing.joinToString("、")} 卷。" +
                "请重新选择，并在文件选择器里长按，一次选中全部分卷（.001、.002……）。",
        )
        VolumeCheck.Mixed -> ImportProblem("选的文件不对", "一次只能导入一个游戏。如果是分卷压缩包，请只选同一个压缩包的全部分卷。")
        is VolumeCheck.Ok -> error("unreachable")
    }

    private fun uniqueDirectory(parent: File, name: String): File {
        var candidate = File(parent, name)
        var index = 2
        while (candidate.exists()) candidate = File(parent, "$name ($index)").also { index++ }
        return candidate
    }

    private class NeedPassword(val wrong: Boolean = false) : Exception()
    private class ImportProblemIO(message: String) : IOException(message)

    private companion object {
        const val RAR_HINT = "暂不支持 RAR，请先用解压软件解压，再添加文件夹。"
    }
}

/** 把 7z 的当前条目包装成输入流，按顺序解压（固实压缩包随机读取会非常慢）。 */
private class SevenZEntryStream(private val archive: SevenZFile) : InputStream() {
    override fun read(): Int = archive.read()
    override fun read(b: ByteArray, off: Int, len: Int): Int = archive.read(b, off, len)
    override fun close() = Unit
}
