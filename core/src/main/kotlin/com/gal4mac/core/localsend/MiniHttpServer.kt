package com.gal4mac.core.localsend

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    /** 只能读到 Content-Length 指定的长度。 */
    val body: InputStream,
)

class HttpResponse(val status: Int, val body: String = "", val contentType: String = "application/json")

/**
 * 只够 LocalSend 用的 HTTP/1.1 服务：支持 keep-alive 和 Content-Length 请求体，
 * 不支持 chunked 请求体和 TLS。Android 没有 com.sun.net.httpserver，也不值得为此引入依赖。
 */
class MiniHttpServer(
    private val port: Int,
    private val handler: (HttpRequest) -> HttpResponse,
) : Closeable {

    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "mini-http").apply { isDaemon = true } }

    /** @return 实际监听的端口（port 为 0 时由系统分配）。 */
    fun start(): Int {
        val socket = ServerSocket(port).also { server = it }
        pool.execute {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: IOException) { break }
                pool.execute { serve(client) }
            }
        }
        return socket.localPort
    }

    override fun close() {
        server?.close()
        pool.shutdownNow()
    }

    private fun serve(socket: Socket) = socket.use {
        socket.soTimeout = 60_000
        val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
        val output = socket.getOutputStream()
        try {
            while (true) {
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: return
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                }
                val rawPath = parts[1]
                val path = rawPath.substringBefore('?')
                val query = rawPath.substringAfter('?', "").split('&').filter { it.isNotEmpty() }.associate {
                    URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
                }
                if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
                    write(output, HttpResponse(411, "{\"message\":\"chunked 请求体不受支持\"}"), close = true)
                    return
                }
                val length = headers["content-length"]?.toLongOrNull() ?: 0L
                val body = LimitedInputStream(input, length)
                val response = try {
                    handler(HttpRequest(parts[0], path, query, headers, body))
                } catch (e: Exception) {
                    HttpResponse(500, "{\"message\":\"${e.message?.replace("\"", "'")}\"}")
                }
                body.drain()
                val close = headers["connection"].equals("close", ignoreCase = true)
                write(output, response, close)
                if (close) return
            }
        } catch (_: IOException) {
            // 连接断开或超时，结束这个连接即可。
        }
    }

    private fun write(out: java.io.OutputStream, response: HttpResponse, close: Boolean) {
        val bytes = response.body.toByteArray()
        val head = buildString {
            append("HTTP/1.1 ${response.status} ${reason(response.status)}\r\n")
            if (bytes.isNotEmpty()) append("Content-Type: ${response.contentType}; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: ${if (close) "close" else "keep-alive"}\r\n\r\n")
        }
        out.write(head.toByteArray())
        out.write(bytes)
        out.flush()
    }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"; 204 -> "No Content"; 400 -> "Bad Request"; 403 -> "Forbidden"
        404 -> "Not Found"; 409 -> "Conflict"; 411 -> "Length Required"
        507 -> "Insufficient Storage"; else -> "Error"
    }

    private fun readLine(input: InputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (buffer.size() == 0) null else buffer.toString("UTF-8")
            if (b == '\n'.code) return buffer.toString("UTF-8").trimEnd('\r')
            buffer.write(b)
            if (buffer.size() > 16 * 1024) throw IOException("请求头过长")
        }
    }

    private class LimitedInputStream(private val source: InputStream, private var remaining: Long) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = source.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val n = source.read(b, off, minOf(len.toLong(), remaining).toInt())
            if (n > 0) remaining -= n
            return n
        }

        fun drain() {
            val sink = ByteArray(8192)
            while (remaining > 0 && read(sink, 0, sink.size) >= 0) { /* 丢弃 */ }
        }
    }
}
