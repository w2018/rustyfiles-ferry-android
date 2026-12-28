package com.ferry.transfer.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.ferry.transfer.core.FerrySettings

/** 开机广播：在用户开启「Ferry」且开启「开机自启」时恢复前台服务与核心运行。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        val settings = FerrySettings(app)
        if (!settings.enabled || !settings.bootStart) return
        try {
            val svc = Intent(app, FerryService::class.java).setAction(FerryService.ACTION_RESTORE)
            ContextCompat.startForegroundService(app, svc)
        } catch (_: Throwable) {
        }
    }
}