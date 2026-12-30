package com.ferry.transfer.core

import kotlinx.coroutines.channels.Channel

/**
 * JNI 桥：与 Rust `ferry-core` 一一对应。
 * 事件由 Rust 线程通过 [onNativeEvent] 回调，写入无界 Channel 交给 Controller 顺序消费。
 */
object NativeBridge {
    init {
        System.loadLibrary("ferry_core")
    }

    val events = Channel<Pair<String, String>>(Channel.UNLIMITED)

    @Suppress("unused")
    fun onNativeEvent(kind: String, payload: String) {
        events.trySend(kind to payload)
    }

    external fun nativeStart(
        callback: Any,
        name: String,
        stateDir: String,
        inbox: String,
        autoAccept: Boolean,
        everyoneMinutes: Int,
        port: Int,
    ): String

    external fun nativeStop()
    external fun nativeIsRunning(): Boolean
    external fun nativeId(): String
    external fun nativeFingerprint(): String
    external fun nativePort(): Int
    external fun nativeVisibility(): String
    external fun nativeSetVisibility(v: String)
    external fun nativeSetBrowsing(on: Boolean)
    external fun nativeRefresh()
    external fun nativeTrustedJson(): String
    external fun nativeSend(peerId: String, pathsJson: String): String
    external fun nativeAccept(offerId: Long, dest: String)
    external fun nativeReject(offerId: Long)
    external fun nativePair(peerId: String): String
    external fun nativeConfirmPairing(peer: String, ok: Boolean)
    external fun nativeForget(peerId: String): String
    external fun nativeSetLink(kind: String, mbps: Int)
    external fun nativeMeasureSpeed(peerId: String): String
    external fun nativeCancel(transfer: Long)
}