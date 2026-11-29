package com.gal4mac.android

import com.gal4mac.core.localsend.Offer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

sealed interface ReceiveState {
    data object Off : ReceiveState
    data class Listening(val alias: String, val addresses: List<String>) : ReceiveState
    data class Asking(val offer: Offer) : ReceiveState
    data class Receiving(val received: Long, val total: Long, val fileName: String) : ReceiveState
    data class Error(val message: String) : ReceiveState
}

/** 服务和界面共享的接收状态；服务在后台线程里等待用户确认。 */
object ReceiveHub {
    private val _state = MutableStateFlow<ReceiveState>(ReceiveState.Off)
    val state: StateFlow<ReceiveState> = _state.asStateFlow()

    /** 一次传输完成，值是游戏库目录下的文件夹名。 */
    private val _finished = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val finished: SharedFlow<String> = _finished.asSharedFlow()

    @Volatile private var pending: CompletableFuture<Boolean>? = null
    @Volatile private var listening: ReceiveState.Listening? = null

    fun set(state: ReceiveState) {
        if (state is ReceiveState.Listening) listening = state
        _state.value = state
    }

    fun backToListening() {
        _state.value = listening ?: ReceiveState.Off
    }

    fun emitFinished(folder: String) {
        _finished.tryEmit(folder)
    }

    /** 在服务线程里调用，阻塞到用户决定或超时（超时按拒绝处理）。 */
    fun ask(offer: Offer): Boolean {
        val future = CompletableFuture<Boolean>()
        pending = future
        _state.value = ReceiveState.Asking(offer)
        val accepted = try { future.get(90, TimeUnit.SECONDS) } catch (_: Exception) { false }
        pending = null
        if (!accepted) backToListening()
        return accepted
    }

    fun answer(accept: Boolean) {
        pending?.complete(accept)
    }

    fun cancelPending() {
        pending?.complete(false)
    }
}
