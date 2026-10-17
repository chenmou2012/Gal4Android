package com.gal4mac.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import com.gal4mac.core.Runner
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import java.io.File

sealed interface InstallEvent {
    data class Succeeded(val runnerId: String) : InstallEvent
    data class Failed(val runnerId: String, val message: String) : InstallEvent
}

/** 用 PackageInstaller 安装已下载的运行器 APK；安装前系统会请用户确认。 */
object RunnerInstaller {

    private val _events = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<InstallEvent> = _events.asSharedFlow()

    /**
     * 等待用户确认的系统安装界面。不能在广播接收器里直接打开：App 在后台时，
     * 华为等系统会拦截后台启动的界面。由前台的 Activity 取走并打开。
     */
    private val _pendingConfirmation = MutableStateFlow<Intent?>(null)
    val pendingConfirmation: StateFlow<Intent?> = _pendingConfirmation.asStateFlow()

    fun takeConfirmation(): Intent? = _pendingConfirmation.getAndUpdate { null }

    fun install(context: Context, runner: Runner, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(runner.packageName)
            setSize(apk.length())
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val callback = Intent(context, ResultReceiver::class.java).putExtra(EXTRA_RUNNER_ID, runner.id)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(context, sessionId, callback, flags)
            session.commit(pending.intentSender)
        }
    }

    class ResultReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val runnerId = intent.getStringExtra(EXTRA_RUNNER_ID) ?: return
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    // 系统安装确认界面（首次还会要求允许本 App 安装未知应用）。
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    _pendingConfirmation.value = confirm
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    _pendingConfirmation.value = null
                    _events.tryEmit(InstallEvent.Succeeded(runnerId))
                }
                else -> {
                    _pendingConfirmation.value = null
                    val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    _events.tryEmit(InstallEvent.Failed(runnerId, failureReason(status, message)))
                }
            }
        }
    }

    private fun failureReason(status: Int, message: String?): String = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> "已取消安装"
        // 同一包名在所有用户空间共用一份安装，签名必须一致。
        PackageInstaller.STATUS_FAILURE_CONFLICT ->
            "手机上已有签名不同的同名应用（可能在隐私空间或应用分身里），请先卸载它再安装"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "存储空间不足，无法安装"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "这个运行器不兼容本机（CPU 架构或系统版本不支持）"
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "安装被系统拦截，请检查是否开启了纯净模式等安全设置"
        else -> "安装失败：$message"
    }

    private const val EXTRA_RUNNER_ID = "runner_id"
}
