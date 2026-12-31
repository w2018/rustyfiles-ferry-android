package com.ferry.transfer.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * 统一管理网络与 CPU 电源锁：
 * - MulticastLock：仅在 Ferry 运行、需要被发现，并且（亮屏 / 短时发现窗口 / 活跃传输）时持有；
 *   熄屏后释放，避免 Wi-Fi 芯片持续接收局域网组播包造成待机耗电（mDNS 仍保留已注册的广播）；
 * - PARTIAL_WAKE_LOCK + WifiLock：仅在有活跃传输时持有，传输结束/取消/失败后立即释放；
 *   长传输期间按节流间隔续期 WakeLock；
 * - 所有锁最多持有一个超时兜底，避免异常路径遗留耗电。
 */
object PowerGovernor {
    private const val WAKE_TAG = "ferry:transfer"
    private const val WAKE_TIMEOUT_MS = 5 * 60 * 1000L
    private const val WAKE_RENEW_INTERVAL_MS = 60 * 1000L
    private const val DISCOVERY_WINDOW_MS = 10 * 1000L

    private val handler = Handler(Looper.getMainLooper())
    private val expireRunnable = Runnable { syncLocked() }

    private var appCtx: Context? = null
    private var receiverRegistered = false
    private var screenOn = true
    private var discoveryUntil = 0L
    private var lastWakeRenewAt = 0L

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var serviceRunning = false
    private var multicastWanted = false
    private var transferActive = false
    private var appForeground = false

    private var interactiveListener: ((Boolean) -> Unit)? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val on = when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> true
                Intent.ACTION_SCREEN_OFF -> false
                else -> return
            }
            synchronized(this@PowerGovernor) {
                if (screenOn == on) return
                screenOn = on
                if (!on) {
                    // 熄屏后立即结束发现窗口，释放组播锁
                    discoveryUntil = 0L
                    handler.removeCallbacks(expireRunnable)
                }
                syncLocked()
            }
            interactiveListener?.invoke(on)
        }
    }

    @Synchronized
    fun init(ctx: Context) {
        val app = ctx.applicationContext
        if (appCtx == null) {
            appCtx = app
            screenOn = runCatching {
                (app.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive ?: true
            }.getOrDefault(true)
        }
        if (!receiverRegistered) {
            try {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                }
                ContextCompat.registerReceiver(app, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
                receiverRegistered = true
            } catch (_: Throwable) {
            }
        }
    }

    /** 亮屏时触发短时发现窗口（重新接收组播 / 刷新设备）。 */
    fun requestDiscoveryWindow(ctx: Context, durationMs: Long = DISCOVERY_WINDOW_MS) {
        init(ctx)
        synchronized(this) {
            val now = SystemClock.elapsedRealtime()
            val until = now + durationMs
            if (until > discoveryUntil) discoveryUntil = until
            handler.removeCallbacks(expireRunnable)
            handler.postDelayed(expireRunnable, durationMs)
            syncLocked()
        }
    }

    fun isInteractive(): Boolean = synchronized(this) { screenOn }

    fun isAppForeground(): Boolean = synchronized(this) { appForeground }

    /** 应用界面可见性：退到后台时立即释放组播锁并结束发现窗口（即使屏幕仍亮着）。 */
    fun setAppForeground(foreground: Boolean) {
        synchronized(this) {
            if (appForeground == foreground) return
            appForeground = foreground
            if (!foreground) {
                discoveryUntil = 0L
                handler.removeCallbacks(expireRunnable)
            }
            syncLocked()
        }
    }

    fun setInteractiveListener(listener: ((Boolean) -> Unit)?) {
        interactiveListener = listener
    }

    @Synchronized
    fun sync(ctx: Context, serviceRunning: Boolean, multicastWanted: Boolean, transferActive: Boolean) {
        init(ctx)
        this.serviceRunning = serviceRunning
        this.multicastWanted = multicastWanted
        this.transferActive = transferActive
        syncLocked()
    }

    @Synchronized
    private fun syncLocked() {
        val app = appCtx ?: return
        val now = SystemClock.elapsedRealtime()
        val inWindow = now < discoveryUntil
        // 组播锁：服务运行且需要被发现时，仅在「应用前台可见且亮屏」/ 发现窗口 / 活跃传输期间持有；
        // 应用退到后台或熄屏都立即释放，避免 Wi-Fi 芯片持续接收局域网组播造成待机耗电与系统「阻止系统休眠」告警
        val wantMulticast = serviceRunning && multicastWanted &&
            ((appForeground && screenOn) || inWindow || transferActive)
        if (wantMulticast) acquireMulticast(app) else releaseMulticast()
        // CPU / Wi-Fi 锁：只有活跃传输期间才持有，避免空闲时阻止系统休眠
        if (serviceRunning && transferActive) {
            acquireTransferLocks(app)
        } else {
            releaseTransferLocks()
        }
    }

    @Synchronized
    fun releaseAll(ctx: Context) {
        init(ctx)
        serviceRunning = false
        multicastWanted = false
        transferActive = false
        discoveryUntil = 0L
        handler.removeCallbacks(expireRunnable)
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
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val existing = wakeLock
            if (existing != null && existing.isHeld) {
                // 长传输续期：节流避免进度回调高频跨进程调用
                val now = SystemClock.elapsedRealtime()
                if (now - lastWakeRenewAt >= WAKE_RENEW_INTERVAL_MS) {
                    existing.acquire(WAKE_TIMEOUT_MS)
                    lastWakeRenewAt = now
                }
            } else {
                val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_TAG)?.apply {
                    setReferenceCounted(false)
                    acquire(WAKE_TIMEOUT_MS)
                }
                wakeLock = wl
                lastWakeRenewAt = SystemClock.elapsedRealtime()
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
        lastWakeRenewAt = 0L
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Throwable) {
        }
        wifiLock = null
    }
}