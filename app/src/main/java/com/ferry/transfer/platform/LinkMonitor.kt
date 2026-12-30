package com.ferry.transfer.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper

/** 把当前默认网络的链路类型与协商速率告知 Rust 核心（仅用于速度估算）。 */
object LinkMonitor {
    private const val DEBOUNCE_MS = 1500L

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var last: Pair<String, Int>? = null
    private var lastOnLink: ((kind: String, mbps: Int) -> Unit)? = null
    private var appCtx: Context? = null

    private val handler = Handler(Looper.getMainLooper())
    private val pushRunnable = Runnable {
        val ctx = appCtx ?: return@Runnable
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return@Runnable
        // 熄屏时不处理链路速率漂移，避免无意义的 JNI/Tokio 唤醒与 mDNS 重播
        if (!PowerGovernor.isInteractive()) return@Runnable
        val pair = currentLink(ctx, cm)
        val prev = last
        if (prev == null || prev.first != pair.first || differsMoreThanFifth(prev.second, pair.second)) {
            last = pair
            lastOnLink?.invoke(pair.first, pair.second)
        }
    }

    fun start(ctx: Context, onLink: (kind: String, mbps: Int) -> Unit) {
        val app = ctx.applicationContext
        appCtx = app
        lastOnLink = onLink
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        stop(cm)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = schedulePush()

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = schedulePush()

            override fun onLost(network: Network) {
                handler.removeCallbacks(pushRunnable)
                handler.post {
                    last = "other" to 0
                    lastOnLink?.invoke("other", 0)
                }
            }
        }
        try {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
            callback = cb
            last = null
            schedulePush()
        } catch (_: Throwable) {
        }
    }

    /** 亮屏后主动刷新一次链路信息。 */
    fun refresh(ctx: Context, onLink: (kind: String, mbps: Int) -> Unit) {
        appCtx = ctx.applicationContext
        lastOnLink = onLink
        last = null
        schedulePush()
    }

    private fun schedulePush() {
        handler.removeCallbacks(pushRunnable)
        handler.postDelayed(pushRunnable, DEBOUNCE_MS)
    }

    private fun differsMoreThanFifth(a: Int, b: Int): Boolean {
        if (a == b) return false
        if (a <= 0 || b <= 0) return true
        return kotlin.math.abs(a - b) > a / 5
    }

    fun stop(ctx: Context) {
        handler.removeCallbacks(pushRunnable)
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        stop(cm)
    }

    private fun stop(cm: ConnectivityManager) {
        callback?.let {
            try {
                cm.unregisterNetworkCallback(it)
            } catch (_: Throwable) {
            }
        }
        callback = null
        last = null
    }

    @Suppress("DEPRECATION")
    private fun currentLink(ctx: Context, cm: ConnectivityManager): Pair<String, Int> {
        val net = cm.activeNetwork ?: return "other" to 0
        val caps = cm.getNetworkCapabilities(net)
        val kind = when {
            caps == null -> "other"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_USB) -> "usb"
            else -> "other"
        }
        val mbps = try {
            if (kind == "wifi") {
                val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
                wm?.connectionInfo?.linkSpeed?.coerceAtLeast(0) ?: 0
            } else {
                0
            }
        } catch (_: Throwable) {
            0
        }
        return kind to mbps
    }
}