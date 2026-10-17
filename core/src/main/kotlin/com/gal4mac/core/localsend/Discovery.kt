package com.gal4mac.core.localsend

import java.io.Closeable
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.MulticastSocket

/**
 * LocalSend 的组播发现：启动时广播自己，有别的设备广播时回应，让对方的设备列表里出现本机。
 * 回应使用 `announce=false` 的组播，不需要反向连接对方（对方可能是 HTTPS）。
 */
class Discovery(
    private val device: DeviceInfo,
    private val group: String = LOCALSEND_GROUP,
    private val port: Int = LOCALSEND_PORT,
) : Closeable {

    private var socket: MulticastSocket? = null
    private var thread: Thread? = null

    fun start() {
        val s = MulticastSocket(port).apply {
            reuseAddress = true
            joinGroup(InetAddress.getByName(group))
        }
        socket = s
        thread = Thread({
            val buffer = ByteArray(4096)
            while (!s.isClosed) {
                val packet = DatagramPacket(buffer, buffer.size)
                try { s.receive(packet) } catch (_: Exception) { break }
                val peer = runCatching {
                    protocolJson.decodeFromString(DeviceInfo.serializer(), String(packet.data, 0, packet.length))
                }.getOrNull() ?: continue
                if (peer.fingerprint != device.fingerprint && peer.announce == true) send(announce = false)
            }
        }, "localsend-discovery").apply { isDaemon = true; start() }
        send(announce = true)
    }

    /** 重新广播，网络切换后调用。 */
    fun announce() = send(announce = true)

    private fun send(announce: Boolean) {
        val s = socket ?: return
        val bytes = protocolJson.encodeToString(DeviceInfo.serializer(), device.copy(announce = announce)).toByteArray()
        runCatching { s.send(DatagramPacket(bytes, bytes.size, InetAddress.getByName(group), port)) }
    }

    override fun close() {
        socket?.close()
        thread?.interrupt()
    }
}
