package com.ferry.transfer.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import com.ferry.transfer.MainActivity
import com.ferry.transfer.R
import com.ferry.transfer.data.OfferUi
import com.ferry.transfer.data.UiState
import com.ferry.transfer.service.NotificationActionReceiver

object Notifications {
    const val CH_SERVICE = "ferry_service"
    const val CH_ALERTS = "ferry_alerts"
    const val FG_ID = 1001
    private var nextAlertId = 2000

    fun ensureChannels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val service = NotificationChannel(CH_SERVICE, "Ferry 运行状态", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Ferry 在后台保持可被发现时显示的常驻通知"
            setShowBadge(false)
        }
        val alerts = NotificationChannel(CH_ALERTS, "传输与配对提醒", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "收到文件、配对结果"
        }
        nm.createNotificationChannel(service)
        nm.createNotificationChannel(alerts)
    }

    private fun openApp(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun buildForeground(ctx: Context, s: UiState): Notification {
        val t = s.activeTransfer
        val text = when {
            t != null -> {
                val pct = if (t.total > 0) ((t.done * 100) / t.total).toInt().coerceIn(0, 100) else 0
                if (t.outgoing) "正在发送给 ${t.peerName} · $pct%" else "正在接收来自 ${t.peerName} · $pct%"
            }
            s.visibility == "off" -> "已停止广播，不接收新连接"
            s.visibility == "everyone" -> "对所有人可见 · 10 分钟内自动收回"
            else -> "对受信任的设备可见 · 可直接互传文件"
        }
        val stop = PendingIntent.getBroadcast(
            ctx,
            10,
            Intent(ctx, NotificationActionReceiver::class.java).setAction(NotificationActionReceiver.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_ferry)
            .setContentTitle("Ferry · 运行中")
            .setContentText(text)
            .setContentIntent(openApp(ctx))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(Icon.createWithResource(ctx, R.drawable.ic_stat_ferry), "关闭 Ferry", stop).build())
            .build()
    }

    fun updateForeground(ctx: Context, s: UiState) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.notify(FG_ID, buildForeground(ctx, s))
        } catch (_: Throwable) {
        }
    }

    fun alert(ctx: Context, title: String, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = Notification.Builder(ctx, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_ferry)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(nextAlertId++, n)
        } catch (_: Throwable) {
        }
    }

    fun offer(ctx: Context, o: OfferUi) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val id = offerNotificationId(o.id)
        val reqCode = (o.id % 100000).toInt()
        val accept = PendingIntent.getBroadcast(
            ctx, reqCode * 2,
            Intent(ctx, NotificationActionReceiver::class.java)
                .setAction(NotificationActionReceiver.ACTION_ACCEPT).putExtra("offer", o.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val reject = PendingIntent.getBroadcast(
            ctx, reqCode * 2 + 1,
            Intent(ctx, NotificationActionReceiver::class.java)
                .setAction(NotificationActionReceiver.ACTION_REJECT).putExtra("offer", o.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val what = if (o.names.size == 1) o.names[0] else "${o.names[0]} 和 ${o.names.size - 1} 项"
        val text = "$what · ${FileOps.formatBytes(o.totalBytes)} · 共 ${o.fileCount} 个文件"
        val n = Notification.Builder(ctx, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_ferry)
            .setContentTitle("「${o.fromName}」想发送文件")
            .setContentText(text)
            .setContentIntent(openApp(ctx))
            .setAutoCancel(true)
            .addAction(Notification.Action.Builder(null as Icon?, "拒绝", reject).build())
            .addAction(Notification.Action.Builder(null as Icon?, "接受", accept).build())
            .build()
        try {
            nm.notify(id, n)
        } catch (_: Throwable) {
        }
    }

    fun cancelOffer(ctx: Context, offerId: Long) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            nm.cancel(offerNotificationId(offerId))
        } catch (_: Throwable) {
        }
    }

    private fun offerNotificationId(offerId: Long): Int = 600000 + (offerId % 100000).toInt()
}