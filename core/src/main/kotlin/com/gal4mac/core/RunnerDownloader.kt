package com.gal4mac.core

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class ChecksumMismatchException(expected: String, actual: String) :
    IOException("安装包校验失败：期望 $expected，实际 $actual")

/**
 * 下载运行器安装包。网络不稳定时自动重试并从断点继续（服务器支持 Range 时），
 * 全部下载完再整体校验 SHA-256，通过后才放到目标位置。
 */
object RunnerDownloader {
    private const val MAX_ATTEMPTS = 5

    /**
     * @param onProgress 已下载字节数和总字节数（未知时为 [RunnerDownload.sizeBytes]）。
     * @return 校验通过的安装包；已有同名且校验正确的文件时直接复用。
     */
    fun download(
        download: RunnerDownload,
        directory: File,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): File {
        directory.mkdirs()
        val target = File(directory, download.url.substringAfterLast('/'))
        if (target.exists() && sha256(target) == download.sha256) return target

        val partial = File(directory, "${target.name}.part")
        var lastError: IOException? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                fetch(download, partial, onProgress)
                val actual = sha256(partial)
                if (actual != download.sha256) {
                    partial.delete()
                    throw ChecksumMismatchException(download.sha256, actual)
                }
                if (!partial.renameTo(target)) throw IOException("无法保存安装包：${target.path}")
                return target
            } catch (e: ChecksumMismatchException) {
                throw e // 内容不对，重试也没用
            } catch (e: IOException) {
                lastError = e
                if (attempt < MAX_ATTEMPTS) Thread.sleep(2_000L * attempt)
            }
        }
        throw IOException("下载失败（已重试 $MAX_ATTEMPTS 次）：${lastError?.message}", lastError)
    }

    private fun fetch(download: RunnerDownload, partial: File, onProgress: (Long, Long) -> Unit) {
        var offset = if (partial.exists()) partial.length() else 0L
        val connection = URL(download.url).openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
        }
        try {
            if (connection is HttpURLConnection) {
                val code = connection.responseCode
                when {
                    code == 206 -> Unit
                    code in 200..299 -> offset = 0 // 服务器不支持 Range，从头下载
                    code == 416 -> { partial.delete(); throw IOException("断点无效，重新下载") }
                    else -> throw IOException("HTTP $code")
                }
            }
            val contentLength = connection.contentLengthLong
            val total = if (offset > 0) {
                if (contentLength >= 0) offset + contentLength else maxOf(download.sizeBytes, offset, 1L)
            } else {
                contentLength.takeIf { it > 0 } ?: maxOf(download.sizeBytes, 1L)
            }
            connection.getInputStream().use { input ->
                java.io.FileOutputStream(partial, offset > 0).buffered(256 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = offset
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, maxOf(total, downloaded))
                    }
                }
            }
        } finally {
            (connection as? HttpURLConnection)?.disconnect()
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
