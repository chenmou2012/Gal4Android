package com.gal4mac.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import com.gal4mac.core.FileTree
import com.gal4mac.core.Game
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 游戏封面。每个游戏一张，缩小后存为 files/covers/<游戏 ID>.jpg。
 *
 * 来源：游戏目录里常见的封面文件（与 Gal4Mac 的 GameArtwork 相同的文件名，另加几个常见名字），
 * 或用户从相册选的图片。
 */
object Covers {
    private val candidateNames = listOf("cover", "poster", "folder", "jacket", "package", "banner", "title", "icon")
    private val imageExtensions = listOf("jpg", "jpeg", "png", "webp")
    private const val MAX_HEIGHT = 720

    private val cache = bitmapLruCache(24 * 1024 * 1024)
    private val _version = MutableStateFlow(0)
    /** 封面增删时递增，界面据此重新加载。 */
    val version: StateFlow<Int> = _version.asStateFlow()

    private fun dir(context: Context) = File(context.filesDir, "covers").apply { mkdirs() }
    fun file(context: Context, game: Game) = File(dir(context), "${game.id}.jpg")

    /** 读取封面；没有时返回 null。在 IO 线程调用。 */
    fun load(context: Context, game: Game): Bitmap? {
        val file = file(context, game)
        if (!file.exists()) return null
        val key = "${file.path}@${file.lastModified()}"
        cache.get(key)?.let { return it }
        return BitmapFactory.decodeFile(file.path)?.also { cache.put(key, it) }
    }

    /** 在游戏目录里找封面图片，找到就保存。已有封面时不覆盖。在 IO 线程调用。 */
    fun detect(context: Context, game: Game, tree: FileTree): Boolean {
        if (file(context, game).exists()) return true
        val image = tree.children()
            .filter { !it.isDirectory && it.size in 1..20_000_000 }
            .mapNotNull { child ->
                val base = child.name.substringBeforeLast('.').lowercase()
                val ext = child.name.substringAfterLast('.', "").lowercase()
                val rank = candidateNames.indexOf(base)
                if (rank >= 0 && ext in imageExtensions) rank to child else null
            }
            .minByOrNull { it.first }?.second
        if (image == null) return false
        return save(context, game) { image.openStream() }
    }

    /** 用户选的图片。在 IO 线程调用。 */
    fun import(context: Context, game: Game, uri: Uri): Boolean =
        save(context, game) { context.contentResolver.openInputStream(uri) }

    /** 下载好的图片文件（例如 Steam 封面），覆盖原有封面。在 IO 线程调用。 */
    fun importFile(context: Context, game: Game, file: File): Boolean =
        save(context, game) { file.inputStream() }

    fun remove(context: Context, game: Game) {
        val target = file(context, game)
        evict(target)
        if (target.delete()) _version.value++
    }

    private fun evict(target: File) {
        val prefix = "${target.path}@"
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    private fun save(context: Context, game: Game, open: () -> InputStream?): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // 只读尺寸时 decodeStream 总是返回 null，结果看 bounds。
        (open() ?: return false).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= MAX_HEIGHT) sample *= 2
        val decoded = open()?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return false
        val scaled = if (decoded.height > MAX_HEIGHT) {
            Bitmap.createScaledBitmap(decoded, decoded.width * MAX_HEIGHT / decoded.height, MAX_HEIGHT, true)
        } else {
            decoded
        }
        val target = file(context, game)
        val temp = File(target.path + ".tmp")
        try {
            temp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (!temp.renameTo(target)) {
                target.delete()
                if (!temp.renameTo(target)) return false
            }
        } finally {
            temp.delete()
            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()
        }
        evict(target)
        _version.value++
        return true
    }
}

internal fun bitmapLruCache(maxBytes: Int): LruCache<String, Bitmap> =
    object : LruCache<String, Bitmap>(maxBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }
