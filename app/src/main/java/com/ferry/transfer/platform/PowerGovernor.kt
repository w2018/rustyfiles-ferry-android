package com.ferry.transfer.platform

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/**
 * 统一管理网络与 CPU 电源锁：
 * - MulticastLock：仅在 Ferry 运行且需要被发现时持有（可见性「无人」时释放）；
 * - PARTIAL_WAKE_LOCK + WifiLock：仅在有活跃传输时持有，传输结束/取消/失败后立即释放；
 * - 所有锁最多持有一个超时兜底，避免异常路径遗留耗电。
 */
object PowerGovernor {
    private const val WAKE_TAG = "ferry:transfer"
    private const val WAKE_TIMEOUT_MS = 30 * 60 * 1000L

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var serviceRunning = false
    private var multicastWanted = false
    private var transferActive = false

    @Synchronized
    fun sync(ctx: Context, serviceRunning: Boolean, multicastWanted: Boolean, transferActive: Boolean) {
        val app = ctx.applicationContext
        this.serviceRunning = serviceRunning
        this.multicastWanted = multicastWanted
        this.transferActive = transferActive
        // 组播锁：服务运行且需要被发现时持有
        if (serviceRunning && multicastWanted) acquireMulticast(app) else releaseMulticast()
        // CPU / Wi-Fi 锁：只有活跃传输期间才持有，避免空闲时阻止系统休眠
        if (serviceRunning && transferActive) {
            acquireTransferLocks(app)
        } else {
            releaseTransferLocks()
        }
    }

    @Synchronized
    fun releaseAll(ctx: Context) {
        serviceRunning = false
        multicastWanted = false
        transferActive = false
        releaseTransferLocks()
        releaseMulticast()
    }

    private fun acquireMulticast(ctx: Context) {
        val existing = multicastLock
        if (existing != null && existing.isHeld) return
        try {
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return
            val lock = wm.createMulticastLock("ferry-mdns").apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        } catch (_: Throwable) {
        }
    }

    private fun releaseMulticast() {
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
        multicastLock = null
    }

    private fun acquireTransferLocks(ctx: Context) {
        try {
            if (wakeLock?.isHeld != true) {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val wl = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_TAG)?.apply {
                    setReferenceCounted(false)
                    acquire(WAKE_TIMEOUT_MS)
                }
                wakeLock = wl
            }
        } catch (_: Throwable) {
        }
        try {
            if (wifiLock?.isHeld != true) {
                val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                @Suppress("DEPRECATION")
                val lock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, WAKE_TAG)?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
                wifiLock = lock
            }
        } catch (_: Throwable) {
        }
    }

    private fun releaseTransferLocks() {
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
        wakeLock = null
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
        wifiLock = null
    }
}