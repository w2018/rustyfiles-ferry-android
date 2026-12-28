package com.ferry.transfer.ui

import com.ferry.transfer.data.PeerUi
import com.ferry.transfer.data.SpeedUi
import java.util.Calendar
import java.util.Locale
import kotlin.math.ceil

fun fmtBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = 1024.0
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        bytes < mb -> trimNum(bytes / kb, 1) + " KB"
        bytes < gb -> trimNum(bytes / mb, 1) + " MB"
        else -> trimNum(bytes / gb, 2) + " GB"
    }
}

private fun trimNum(v: Double, decimals: Int): String {
    val s = String.format(Locale.US, "%.${decimals}f", v)
    return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

fun fmtSpeed(bps: Long): String = fmtBytes(bps) + "/s"

fun fmtEta(sec: Double): String {
    val s = ceil(sec).toLong()
    if (s < 60) return "$s 秒"
    val m = s / 60
    val r = s % 60
    if (m < 60) return "$m 分" + if (r > 0) " $r 秒" else ""
    return "${m / 60} 小时 ${m % 60} 分"
}

fun fmtCountdown(ms: Long): String {
    val total = ceil(maxOf(0L, ms) / 1000.0).toLong()
    return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
}

fun visShortLabel(v: String): String = when (v) {
    "off" -> "无人"
    "everyone" -> "所有人（10 分钟）"
    else -> "仅受信任设备"
}

fun visSettingsLabel(v: String): String = visShortLabel(v).replace("（10 分钟）", "")

fun peerIconName(p: PeerUi): String = when (p.os) {
    "macos" -> "laptop"
    "android" -> "smartphone"
    else -> "monitor"
}

fun osLabelOf(os: String): String = when (os) {
    "windows" -> "Windows"
    "macos" -> "macOS"
    "linux" -> "Linux"
    "android" -> "Android"
    "ios" -> "iOS"
    else -> os.replaceFirstChar { it.uppercase() }
}

fun peerIconForOs(os: String): String = when (os) {
    "macos" -> "laptop"
    "android" -> "smartphone"
    else -> "monitor"
}

/** 设备列表副标题：系统 · IP · 是否已配对。按需求不在这里显示测速结果（测速过程和结果只在弹窗里显示）。 */
@Suppress("UNUSED_PARAMETER")
fun peerSubtitle(p: PeerUi, measuring: String? = null, speed: SpeedUi? = null): String {
    val parts = mutableListOf(p.osLabel)
    if (p.ip.isNotBlank()) parts.add(p.ip)
    parts.add(if (p.trusted) "已配对" else "未配对")
    return parts.joinToString(" · ")
}

fun offerSummary(offer: com.ferry.transfer.data.OfferUi): String {
    val what = if (offer.names.size <= 1) offer.names.firstOrNull() ?: "文件" else "${offer.names[0]} 和 ${offer.names.size - 1} 项"
    return "$what · ${fmtBytes(offer.totalBytes)} · 共 ${offer.fileCount} 个文件"
}

/** 时分秒：13:32:05 */
fun fmtClock(ts: Long): String {
    if (ts <= 0) return ""
    val t = Calendar.getInstance().apply { timeInMillis = ts }
    return String.format(
        Locale.US,
        "%02d:%02d:%02d",
        t.get(Calendar.HOUR_OF_DAY),
        t.get(Calendar.MINUTE),
        t.get(Calendar.SECOND),
    )
}

/** 历史记录日期分组键：yyyy-MM-dd */
fun fmtDayKey(ts: Long): String {
    val t = Calendar.getInstance().apply { timeInMillis = ts }
    return String.format(Locale.US, "%04d-%02d-%02d", t.get(Calendar.YEAR), t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH))
}

/** 历史记录日期分组标题：今天 / 昨天 / 12月26日 / 2025年12月26日。 */
fun fmtDayLabel(ts: Long): String {
    if (ts <= 0) return "未知日期"
    val t = Calendar.getInstance().apply { timeInMillis = ts }
    val now = Calendar.getInstance()
    val sameYear = t.get(Calendar.YEAR) == now.get(Calendar.YEAR)
    if (sameYear && t.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) return "今天"
    val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (y.get(Calendar.YEAR) == t.get(Calendar.YEAR) && y.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)) return "昨天"
    return if (sameYear) {
        String.format(Locale.US, "%d月%d日", t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH))
    } else {
        String.format(Locale.US, "%d年%d月%d日", t.get(Calendar.YEAR), t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH))
    }
}

/** 历史记录时间：今天 14:05 / 昨天 09:12 / 12月26日 08:30 / 2025年12月26日 08:30。 */
fun fmtHistoryTime(ts: Long): String {
    if (ts <= 0) return ""
    val t = Calendar.getInstance().apply { timeInMillis = ts }
    val now = Calendar.getInstance()
    val hm = String.format(Locale.US, "%02d:%02d", t.get(Calendar.HOUR_OF_DAY), t.get(Calendar.MINUTE))
    val sameYear = t.get(Calendar.YEAR) == now.get(Calendar.YEAR)
    if (sameYear && t.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) return "今天 $hm"
    val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (y.get(Calendar.YEAR) == t.get(Calendar.YEAR) && y.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)) return "昨天 $hm"
    return if (sameYear) {
        String.format(Locale.US, "%d月%d日 %s", t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH), hm)
    } else {
        String.format(Locale.US, "%d年%d月%d日 %s", t.get(Calendar.YEAR), t.get(Calendar.MONTH) + 1, t.get(Calendar.DAY_OF_MONTH), hm)
    }
}