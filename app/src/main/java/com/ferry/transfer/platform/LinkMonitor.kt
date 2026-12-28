package com.ferry.transfer.platform

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest

/** 把当前默认网络的链路类型与协商速率告知 Rust 核心（仅用于速度估算）。 */
object LinkMonitor {
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var last: Pair<String, Int>? = null

    fun start(ctx: Context, onLink: (kind: String, mbps: Int) -> Unit) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        stop(cm)
        val push = {
            val (kind, mbps) = currentLink(ctx.applicationContext, cm)
            if (last != (kind to mbps)) {
                last = kind to mbps
                onLink(kind, mbps)
            }
        }
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                push()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                push()
            }

            override fun onLinkPropertiesChanged(network: Network, lp: android.net.LinkProperties) {
                push()
            }

            override fun onLost(network: Network) {
                last = "other" to 0
                onLink("other", 0)
            }
        }
        try {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(req, cb)
            callback = cb
            last = null
            push()
        } catch (_: Throwable) {
        }
    }

    fun stop(ctx: Context) {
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