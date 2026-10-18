package com.gal4mac.android

import android.content.Context
import com.gal4mac.core.Game
import com.gal4mac.core.RuntimeProfile
import com.gal4mac.core.SaveRules
import com.gal4mac.core.StoragePaths
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 一个存档目录。 */
data class SaveLocation(val label: String, val directory: File)

/** 导入结果：导入的文件数，以及被覆盖文件的备份位置（没有覆盖时为 null）。 */
data class SaveImportResult(val imported: Int, val backupDirectory: File?)

/** 自动备份（导入前被覆盖的旧存档）。 */
data class SaveBackup(val directory: File, val time: Long, val fileCount: Int, val target: File?)

/** 存档目录的概况。 */
data class SaveSummary(val fileCount: Int, val lastModified: Long?)

/**
 * 存档的查找、导出、导入。所有函数都会读写文件，请在 IO 线程调用。
 *
 * 导出的 zip 与 Gal4Mac 相同：format.txt + files/…，两边可以互相导入。
 */
object Saves {
    private const val FORMAT_FILE = "format.txt"
    private const val FORMAT_TAG = "Gal4MacSaveArchive/1"
    private const val FILES_DIR = "files"
    private const val TARGET_MARKER = ".gal4android-target"
    private val CONTAINER_DIR = Regex("""xuser-\d+""")

    // ---------- 查找 ----------

    /** 按可能性列出存在的存档目录，有文件的排在前面；可能为空。 */
    fun locate(context: Context, game: Game): List<SaveLocation> =
        SaveRules.rank(SaveRules.candidates(game.engine, gameDirectory(game), game.name, wineUserDirectory(context, game)))
            .map { SaveLocation(it.label, it.directory) }

    /** 还没有存档时，恢复备份默认放到哪里（可能还不存在）。 */
    fun defaultTarget(context: Context, game: Game): SaveLocation? =
        SaveRules.rank(
            SaveRules.candidates(game.engine, gameDirectory(game), game.name, wineUserDirectory(context, game)),
            existingOnly = false,
        ).firstOrNull()?.let { SaveLocation(it.label, it.directory) }

    fun summary(directory: File): SaveSummary {
        var count = 0
        var latest = 0L
        directory.walkTopDown().filter { it.isFile && !isJunk(it.name) }.forEach {
            count++
            latest = maxOf(latest, it.lastModified())
        }
        return SaveSummary(count, latest.takeIf { it > 0 })
    }

    /** 游戏目录（只支持内部存储，SD 卡上的游戏返回 null）。 */
    fun gameDirectory(game: Game): File? =
        StoragePaths.toFilePath(game.location)?.let(::File)?.takeIf { it.isDirectory }

    /** 这个游戏的 Wine 容器里的用户目录 drive_c/users/xuser；还没运行过时为 null。 */
    fun wineUserDirectory(context: Context, game: Game): File? =
        containerDirectory(context, game)?.let { File(it, ".wine/drive_c/users/xuser") }?.takeIf { it.isDirectory }

    /** 每个游戏一个容器；容器名记录在 .container 里。游戏改名后按名字末尾的 [id 前 8 位] 匹配。 */
    fun containerDirectory(context: Context, game: Game): File? {
        val exactName = RuntimeProfile.containerName(game)
        val suffix = "[${game.id.take(8)}]"
        val homes = listOf(File(context.filesDir, "rootfs/home"), File(context.filesDir, "imagefs/home"), File(context.filesDir, "home"))
        val seen = HashSet<String>()
        val containers = homes.flatMap { home ->
            home.listFiles()?.filter { it.isDirectory && CONTAINER_DIR.matches(it.name) }.orEmpty()
        }.filter { seen.add(runCatching { it.canonicalPath }.getOrDefault(it.path)) }
        val named = containers.mapNotNull { dir ->
            val name = runCatching { JSONObject(File(dir, ".container").readText()).optString("name") }.getOrNull()
            name?.let { dir to it }
        }
        return named.firstOrNull { it.second == exactName }?.first
            ?: named.firstOrNull { it.second.endsWith(suffix) }?.first
    }

    // ---------- 导出 ----------

    /** 把存档目录打包成 zip（与 Gal4Mac 相同的格式），返回文件数。 */
    fun exportZip(context: Context, game: Game, location: SaveLocation, output: OutputStream): Int {
        val root = location.directory
        val files = regularFiles(root)
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(FORMAT_FILE))
            zip.write(FORMAT_TAG.toByteArray())
            zip.closeEntry()
            for ((relative, file) in files) {
                zip.putNextEntry(ZipEntry("$FILES_DIR/$relative").apply { time = file.lastModified() })
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return files.size
    }

    // ---------- 导入 ----------

    /** 把几个单独的文件放进 [target]；同名文件先备份。 */
    fun importFiles(context: Context, game: Game, files: List<Pair<String, File>>, target: File): SaveImportResult {
        for ((name, _) in files) requireSafeName(name)
        val entries = files.map { (name, file) -> name to file }
        return install(context, game, entries, target)
    }

    /** 从 zip 恢复存档：安全解压（防止路径穿越、只接受普通文件），同名文件先备份。 */
    fun importZip(context: Context, game: Game, input: InputStream, target: File): SaveImportResult {
        val staging = File(context.cacheDir, "save-import-${UUID.randomUUID()}")
        try {
            staging.mkdirs()
            ZipArchiveInputStream(input.buffered(), "UTF-8", true, true).use { zip ->
                while (true) {
                    val entry = zip.nextZipEntry ?: break
                    if (entry.isDirectory) continue
                    if (entry.isUnixSymlink) throw IOException("备份里有不支持的文件")
                    val relative = safeRelativePath(entry.name) ?: throw IOException("备份里有不安全的文件路径")
                    if (isJunk(relative)) continue
                    val out = File(staging, relative)
                    if (!out.canonicalPath.startsWith(staging.canonicalPath + File.separator)) throw IOException("备份里有不安全的文件路径")
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                    if (entry.time > 0) out.setLastModified(entry.time)
                }
            }
            val source = sourceDirectory(staging)
            val files = regularFiles(source)
            if (files.isEmpty()) throw IOException("这个备份里没有存档文件")
            return install(context, game, files, target)
        } finally {
            staging.deleteRecursively()
        }
    }

    // ---------- 自动备份 ----------

    fun backupRoot(context: Context, game: Game) = File(context.filesDir, "save-backups/${game.id}")

    /** 列出导入前自动保存的旧存档，最新的在前。 */
    fun listBackups(context: Context, game: Game): List<SaveBackup> =
        backupRoot(context, game).listFiles()?.filter { it.isDirectory }?.map { dir ->
            val target = runCatching { File(File(dir, TARGET_MARKER).readText().trim()) }.getOrNull()
            SaveBackup(dir, dir.lastModified(), regularFiles(dir).size, target)
        }?.sortedByDescending { it.time }.orEmpty()

    /** 把自动备份放回原来的位置（当前同名文件同样会先备份）。 */
    fun restoreBackup(context: Context, game: Game, backup: SaveBackup, fallbackTarget: File): SaveImportResult {
        val files = regularFiles(backup.directory)
        if (files.isEmpty()) throw IOException("这个备份是空的")
        return install(context, game, files, backup.target ?: fallbackTarget)
    }

    // ---------- 内部 ----------

    /** 把 (相对路径, 文件) 写进 [target]，覆盖前先把旧文件复制到 save-backups。 */
    private fun install(context: Context, game: Game, files: List<Pair<String, File>>, target: File): SaveImportResult {
        if (files.isEmpty()) return SaveImportResult(0, null)
        target.mkdirs()
        if (!target.isDirectory) throw IOException("无法写入存档位置")
        val targetRoot = target.canonicalPath + File.separator
        val destinations = files.map { (relative, source) ->
            val destination = File(target, relative)
            if (!destination.canonicalPath.startsWith(targetRoot)) throw IOException("不安全的文件路径：$relative")
            if (destination.exists() && !destination.isFile) throw IOException("存档位置里有同名文件夹：$relative")
            Triple(relative, source, destination)
        }

        val overwritten = destinations.filter { it.third.isFile }
        val backup = if (overwritten.isEmpty()) null else newBackupDirectory(context, game)
        if (backup != null) {
            File(backup, TARGET_MARKER).writeText(target.absolutePath)
            for ((relative, _, destination) in overwritten) {
                destination.copyTo(File(backup, relative), overwrite = true)
            }
        }

        val written = mutableListOf<Triple<String, File, File>>()
        try {
            for (item in destinations) {
                val (_, source, destination) = item
                destination.parentFile?.mkdirs()
                written += item
                source.copyTo(destination, overwrite = true)
                if (source.lastModified() > 0) destination.setLastModified(source.lastModified())
            }
        } catch (e: Exception) {
            // 尽量回滚：恢复被覆盖的旧文件，删除新写入的文件。
            for ((relative, _, destination) in written.reversed()) {
                val saved = backup?.let { File(it, relative) }
                if (saved != null && saved.isFile) runCatching { saved.copyTo(destination, overwrite = true) }
                else destination.delete()
            }
            throw e
        }
        return SaveImportResult(destinations.size, backup)
    }

    private fun newBackupDirectory(context: Context, game: Game): File {
        val root = backupRoot(context, game)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var dir = File(root, stamp)
        var n = 2
        while (dir.exists()) dir = File(root, "$stamp-${n++}")
        dir.mkdirs()
        return dir
    }

    /** 递归列出普通文件（跳过符号链接和备份标记），返回 (相对路径, 文件)，按路径排序。 */
    private fun regularFiles(root: File): List<Pair<String, File>> {
        if (!root.isDirectory) return emptyList()
        val prefix = root.absolutePath.trimEnd('/') + "/"
        return root.walkTopDown()
            .onEnter { it == root || !Files.isSymbolicLink(it.toPath()) }
            .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }
            .map { it.absolutePath.removePrefix(prefix) to it }
            .filterNot { (relative, _) -> relative == TARGET_MARKER || isJunk(relative) }
            .sortedBy { it.first }
            .toList()
    }

    /** 与 Gal4Mac 相同：format.txt + files/；旧格式 save_0_*；只有一个顶层文件夹时取它；否则整个压缩包。 */
    private fun sourceDirectory(extracted: File): File {
        val top = extracted.listFiles()?.filterNot { isJunk(it.name) }.orEmpty()
        val roots = listOf(extracted) + top.filter { it.isDirectory }
        for (root in roots) {
            val files = File(root, FILES_DIR)
            if (File(root, FORMAT_FILE).isFile && files.isDirectory) return files
        }
        for (root in roots) {
            val legacy = root.listFiles()?.filter { it.name.startsWith("save_0_") }.orEmpty()
            if (legacy.size == 1 && legacy[0].isDirectory) return legacy[0]
        }
        if (top.size == 1 && top[0].isDirectory) return top[0]
        return extracted
    }

    private fun isJunk(relative: String): Boolean {
        val name = relative.substringAfterLast('/')
        return relative.startsWith("__MACOSX/") || name == ".DS_Store" || name == "Thumbs.db" || name == "desktop.ini" ||
            // 华为等系统覆盖共享存储里的图片时会自动留一份隐藏的 .xxx.jpg.hwbk，不是游戏存档。
            name.endsWith(".hwbk")
    }

    /** zip 内的路径转成安全的相对路径；含 ..、绝对路径等返回 null。 */
    private fun safeRelativePath(name: String): String? {
        val parts = name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.isEmpty() || name.startsWith("/") || parts.any { it == ".." || it.contains('\u0000') }) return null
        if (parts.first().length == 2 && parts.first()[1] == ':') return null // C:
        return parts.joinToString("/")
    }

    private fun requireSafeName(name: String) {
        if (name.isEmpty() || name == "." || name == ".." || name.contains('/') || name.contains('\\') ||
            name.contains("..") || name.contains('\u0000')
        ) throw IOException("文件名不安全：$name")
    }
}
