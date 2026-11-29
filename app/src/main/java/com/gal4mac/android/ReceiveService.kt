package com.gal4mac.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import com.gal4mac.core.localsend.DeviceInfo
import com.gal4mac.core.localsend.Discovery
import com.gal4mac.core.localsend.LocalSendReceiver
import com.gal4mac.core.localsend.ReceiveListener
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.UUID

/** 前台服务：保持接收端和设备发现在后台运行，传大文件时不会被系统杀掉。 */
class ReceiveService : Service() {

    private var receiver: LocalSendReceiver? = null
    private var discovery: Discovery? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (receiver == null) startReceiving()
        return START_NOT_STICKY
    }

    private fun startReceiving() {
        startInForeground("等待发送…")
        val alias = "Gal4Android-${Build.MODEL}"
        val device = DeviceInfo(
            alias = alias,
            deviceModel = Build.MODEL,
            fingerprint = UUID.randomUUID().toString(),
        )
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifi.createMulticastLock("gal4android-localsend").apply {
                setReferenceCounted(false)
                acquire()
            }
            val rootDir = gamesDirectory(this)
            val newReceiver = LocalSendReceiver(
                device = device,
                rootDir = rootDir,
                approve = { offer -> ReceiveHub.ask(offer) },
                listener = object : ReceiveListener {
                    override fun onProgress(receivedBytes: Long, totalBytes: Long, fileName: String) {
                        ReceiveHub.set(ReceiveState.Receiving(receivedBytes, totalBytes, fileName))
                    }

                    override fun onFinished(folder: String) {
                        ReceiveHub.backToListening()
                        ReceiveHub.emitFinished(folder)
                    }

                    override fun onCancelled() = ReceiveHub.backToListening()
                },
            )
            newReceiver.start()
            receiver = newReceiver
            discovery = Discovery(device).also { it.start() }
            ReceiveHub.set(ReceiveState.Listening(alias, localAddresses()))
        } catch (e: Exception) {
            ReceiveHub.set(ReceiveState.Error("无法开始接收：${e.message}"))
            stopSelf()
        }
    }

    override fun onDestroy() {
        ReceiveHub.cancelPending()
        discovery?.close()
        receiver?.close()
        multicastLock?.takeIf { it.isHeld }?.release()
        receiver = null
        if (ReceiveHub.state.value !is ReceiveState.Error) ReceiveHub.set(ReceiveState.Off)
        super.onDestroy()
    }

    private fun startInForeground(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "接收游戏", NotificationManager.IMPORTANCE_LOW),
        )
        val stop = android.app.PendingIntent.getService(
            this, 0, Intent(this, ReceiveService::class.java).setAction(ACTION_STOP),
            android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Gal4Android 正在接收游戏")
            .setContentText(text)
            .addAction(Notification.Action.Builder(null, "停止", stop).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, notification)
        }
    }

    private fun localAddresses(): List<String> =
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress.orEmpty() }

    companion object {
        private const val CHANNEL = "receive"
        private const val ACTION_STOP = "com.gal4mac.android.STOP_RECEIVE"

        /** 接收到的游戏放在 App 专属外部目录，不需要任何存储权限，卸载 App 时一并删除。 */
        fun gamesDirectory(context: Context): File =
            File(context.getExternalFilesDir(null) ?: context.filesDir, "Games").apply { mkdirs() }

        fun start(context: Context) =
            context.startForegroundService(Intent(context, ReceiveService::class.java))

        fun stop(context: Context) {
            context.stopService(Intent(context, ReceiveService::class.java))
        }
    }
}
