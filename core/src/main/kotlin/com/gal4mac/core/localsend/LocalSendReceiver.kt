package com.gal4mac.core.localsend

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 发送方想传过来的东西，交给用户确认。 */
data class Offer(val senderAlias: String, val folderName: String, val fileCount: Int, val totalBytes: Long)

interface ReceiveListener {
    fun onProgress(receivedBytes: Long, totalBytes: Long, fileName: String) {}
    /** 一次传输的所有文件都到齐了。[folder] 是 [LocalSendReceiver.rootDir] 下的目录名。 */
    fun onFinished(folder: String) {}
    fun onCancelled() {}
}

/**
 * LocalSend v2 接收端（明文 HTTP）。
 *
 * - 同一时间只处理一个会话，其余请求返回 409。
 * - 已存在且大小一致的文件不再让对方重发，所以中断后重新发送就是断点续传。
 * - 只接收，不提供下载。
 */
class LocalSendReceiver(
    val device: DeviceInfo,
    val rootDir: File,
    private val approve: (Offer) -> Boolean,
    private val listener: ReceiveListener = object : ReceiveListener {},
    port: Int = LOCALSEND_PORT,
) : AutoCloseable {

    private class Session(
        val id: String,
        val folder: File,
        val folderName: String,
        val totalBytes: Long,
        /** fileId -> (元数据, 令牌, 目标文件) */
        val pending: ConcurrentHashMap<String, Triple<FileMeta, String, File>>,
    ) {
        @Volatile var receivedBytes = 0L
    }

    private val server = MiniHttpServer(port, ::handle)
    @Volatile private var session: Session? = null
    private val lock = Any()

    /** @return 实际监听的端口。 */
    fun start(): Int = server.start()

    override fun close() = server.close()

    private fun handle(request: HttpRequest): HttpResponse {
        val route = request.path.removePrefix("/api/localsend/")
        return when {
            request.method == "GET" && route in setOf("v2/info", "v1/info") -> json(200, protocolJson.encodeToString(DeviceInfo.serializer(), device))
            request.method == "POST" && route == "v2/register" -> json(200, protocolJson.encodeToString(DeviceInfo.serializer(), device))
            request.method == "POST" && route == "v2/prepare-upload" -> prepareUpload(request)
            request.method == "POST" && route == "v2/upload" -> upload(request)
            request.method == "POST" && route == "v2/cancel" -> cancel(request)
            else -> json(404, "{\"message\":\"未找到\"}")
        }
    }

    private fun prepareUpload(request: HttpRequest): HttpResponse {
        val body = request.body.readBytes().decodeToString()
        val parsed = try {
            protocolJson.decodeFromString(PrepareUploadRequest.serializer(), body)
        } catch (e: Exception) {
            return json(400, "{\"message\":\"请求格式错误\"}")
        }
        if (parsed.files.isEmpty()) return json(400, "{\"message\":\"没有文件\"}")

        val sanitized = parsed.files.values.map { it to sanitize(it.fileName) }
        if (sanitized.any { it.second == null }) return json(400, "{\"message\":\"文件名不合法\"}")

        val common = commonFolder(sanitized.map { it.second!! })
        val folderName = common ?: "LocalSend-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val folder = File(rootDir, folderName)
        // 顶层文件夹本身就是 folder，文件相对于它存放，避免出现 Game/Game/。
        val entries = sanitized.map { (meta, rel) ->
            meta to if (common != null) rel!!.substringAfter('/') else rel!!
        }

        synchronized(lock) {
            if (session != null) return json(409, "{\"message\":\"正在接收另一个传输\"}")

            val todo = entries.filter { (meta, rel) ->
                val target = File(folder, rel)
                !(target.isFile && target.length() == meta.size)
            }
            val needed = todo.sumOf { it.first.size }
            if (rootDir.apply { mkdirs() }.usableSpace < needed) {
                return json(507, "{\"message\":\"存储空间不足\"}")
            }

            val offer = Offer(parsed.info.alias, folderName, entries.size, entries.sumOf { it.first.size })
            // 确认期间发送方的请求会一直挂着，这是协议规定的行为。
            if (!approve(offer)) return json(403, "{\"message\":\"已拒绝\"}")

            if (todo.isEmpty()) {
                listener.onFinished(folderName)
                return HttpResponse(204)
            }
            val tokens = ConcurrentHashMap<String, Triple<FileMeta, String, File>>()
            todo.forEach { (meta, rel) ->
                tokens[meta.id] = Triple(meta, UUID.randomUUID().toString(), File(folder, rel))
            }
            val created = Session(UUID.randomUUID().toString(), folder, folderName, needed, tokens)
            session = created
            return json(
                200,
                protocolJson.encodeToString(
                    PrepareUploadResponse.serializer(),
                    PrepareUploadResponse(created.id, tokens.mapValues { it.value.second }),
                ),
            )
        }
    }

    private fun upload(request: HttpRequest): HttpResponse {
        val current = session ?: return json(403, "{\"message\":\"没有进行中的传输\"}")
        val fileId = request.query["fileId"]
        val entry = fileId?.let { current.pending[it] }
        if (request.query["sessionId"] != current.id || entry == null || request.query["token"] != entry.second) {
            return json(403, "{\"message\":\"令牌无效\"}")
        }
        val (meta, _, target) = entry
        target.parentFile?.mkdirs()
        val part = File(target.parentFile, target.name + ".part")
        try {
            part.outputStream().buffered(256 * 1024).use { out ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val n = request.body.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    current.receivedBytes += n
                    listener.onProgress(current.receivedBytes, current.totalBytes, meta.fileName)
                }
            }
            if (part.length() != meta.size) {
                part.delete()
                return json(400, "{\"message\":\"文件大小不一致\"}")
            }
            target.delete()
            if (!part.renameTo(target)) throw IOException("无法保存 ${target.name}")
        } catch (e: IOException) {
            part.delete()
            throw e
        }
        current.pending.remove(meta.id)
        if (current.pending.isEmpty()) {
            synchronized(lock) { session = null }
            listener.onFinished(current.folderName)
        }
        return HttpResponse(200)
    }

    private fun cancel(request: HttpRequest): HttpResponse {
        val current = session
        if (current != null && request.query["sessionId"] == current.id) {
            synchronized(lock) { session = null }
            listener.onCancelled()
        }
        return HttpResponse(200)
    }

    /** 拒绝绝对路径、`..` 和空段，防止对方把文件写到游戏库之外。 */
    private fun sanitize(name: String): String? {
        val parts = name.replace('\\', '/').split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        if (parts.any { it.contains('\u0000') }) return null
        return parts.joinToString("/")
    }

    /** 所有文件都在同一个顶层文件夹里时，返回这个文件夹名。 */
    private fun commonFolder(paths: List<String>): String? {
        val tops = paths.map { if ('/' in it) it.substringBefore('/') else null }.distinct()
        return tops.singleOrNull()
    }

    private fun json(status: Int, body: String) = HttpResponse(status, body)
}
