package com.ferry.transfer.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.data.UiState
import com.ferry.transfer.platform.Notifications
import com.ferry.transfer.platform.PowerGovernor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * 前台服务：通过 connectedDevice 前台服务保持进程存活，让 Ferry 在退到后台后仍可被发现并完成传输。
 * 省电约束：
 * - 不维持固定心跳轮询，仅在状态文本变化时刷新常驻通知（进度更新最多 1 秒一次）；
 * - MulticastLock 只在需要被发现时持有（可见性「无人」时释放）；
 * - CPU WakeLock 与 WifiLock 只在活跃传输期间持有，传输结束立即释放。
 */
class FerryService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var lastNotifyKey: String = ""
    private var lastNotifyAt: Long = 0L

    override fun onCreate() {
        super.onCreate()
        PowerGovernor.init(this)
        Notifications.ensureChannels(this)
        collectJob = scope.launch {
            FerryController.state.collect { s -> onState(s) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notifications.buildForeground(this, FerryController.state.value)
        try {
            ServiceCompat.startForeground(this, Notifications.FG_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (_: Throwable) {
            try {
                startForeground(Notifications.FG_ID, n)
            } catch (_: Throwable) {
            }
        }
        // 被系统回收后由 START_STICKY 拉起、或开机广播恢复时刷新状态，避免服务空跑
        if (intent == null || intent.action == ACTION_RESTORE) {
            runCatching { FerryController.onServiceStickyRestart(applicationContext) }
        }
        return START_STICKY
    }

    companion object {
        const val ACTION_RESTORE = "com.ferry.transfer.action.RESTORE"
    }

    private fun onState(s: UiState) {
        // 组播锁与传输锁按实际状态即时同步，空闲时不持有 CPU/Wi-Fi 锁
        val multicastNeeded = s.serviceOn && s.visibility != "off"
        val transferActive = s.serviceOn && s.activeTransfer != null
        PowerGovernor.sync(
            this,
            serviceRunning = s.serviceOn,
            multicastWanted = multicastNeeded,
            transferActive = transferActive,
        )

        val key = foregroundKey(s)
        val now = SystemClock.elapsedRealtime()
        val urgent = s.activeTransfer == null
        if (key != lastNotifyKey && (lastNotifyAt == 0L || urgent || now - lastNotifyAt >= 1000L)) {
            lastNotifyKey = key
            lastNotifyAt = now
            Notifications.updateForeground(this, s)
        }
    }

    /** 仅当常驻通知里可见的文字/百分比发生变化时才更新通知，避免无意义的系统通知刷新与 CPU 唤醒。 */
    private fun foregroundKey(s: UiState): String {
        val t = s.activeTransfer
        return when {
            t != null -> {
                val pct = if (t.total > 0) ((t.done * 100) / t.total).toInt().coerceIn(0, 100) else 0
                "t:${t.outgoing}:${t.peerName}:$pct"
            }
            s.visibility == "off" -> "off"
            s.visibility == "everyone" -> "everyone"
            else -> "trusted"
        }
    }

    override fun onDestroy() {
        collectJob?.cancel()
        PowerGovernor.releaseAll(this)
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}