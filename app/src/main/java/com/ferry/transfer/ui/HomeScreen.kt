package com.ferry.transfer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.data.PeerUi
import com.ferry.transfer.data.PickerMode
import com.ferry.transfer.data.TransferUi
import com.ferry.transfer.data.UiState
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.delay
import kotlin.math.max

/** 选择器入口：图片 / 视频走应用内媒体选择器；文件与文件夹合并走同一个应用内浏览器（无存储权限时回退系统目录选择器）；拍照走系统相机。 */
class PickLauncher(
    val pickMedia: (peerId: String) -> Unit,
    val pickCamera: (peerId: String) -> Unit,
    val pickFileFolder: (peerId: String) -> Unit,
    val pickFolder: (peerId: String) -> Unit,
)

/** 发送图片 / 视频等媒体文件：应用内可预览播放的媒体选择器。 */
fun launchMediaPicker(peerId: String, pick: PickLauncher) {
    pick.pickMedia(peerId)
}

/** 拍照发送：调用系统相机拍一张照片后发送。 */
fun launchCameraPicker(peerId: String, pick: PickLauncher) {
    pick.pickCamera(peerId)
}

/** 发送文件 / 文件夹：沿用原来的文件夹浏览器，文件可多选、文件夹可选择整个发送。 */
fun launchFileFolderPicker(state: UiState, peerId: String, pick: PickLauncher) {
    if (state.storageOk) pick.pickFileFolder(peerId)
    else pick.pickFolder(peerId)
}

@Composable
fun HomeScreen(state: UiState, pick: PickLauncher) {
    val c = FerryTheme.colors
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .padding(top = 2.dp, bottom = 30.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FerryText("Ferry", 23.sp, c.text, weight = FontWeight.Bold, letterSpacing = (-0.46).sp)
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusPill(state.serviceOn)
                IconCircleButton("history", onClick = { FerryController.setView("history") })
                IconCircleButton("gear", onClick = { FerryController.setView("settings") })
            }
        }
        LanIpPill(state.ip, Modifier.padding(bottom = 12.dp))

        if (!state.serviceOn) {
            OffContent()
        } else {
            VisibilityCard(state)
            TransfersSection(state)
            NearbySection(state, pick)
        }
    }
}

/** 首页展示本机在局域网中的 IP 地址；点击可复制。 */
@Composable
private fun LanIpPill(ip: String, modifier: Modifier = Modifier) {
    val c = FerryTheme.colors
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val shape = RoundedCornerShape(999.dp)
    val hasIp = ip.isNotBlank()
    Row(
        modifier = modifier
            .clip(shape)
            .background(c.card)
            .border(1.dp, c.border, shape)
            .clickable(enabled = hasIp) {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(ip))
                FerryController.showToast("已复制本机 IP")
            }
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FerryIcon("wifi", size = 13.dp, tint = if (hasIp) c.accent else c.text3)
        FerryText("局域网 IP", 11.5.sp, c.text2, maxLines = 1)
        FerryText(
            if (hasIp) ip else "未连接",
            12.5.sp,
            if (hasIp) c.text else c.text3,
            weight = FontWeight.SemiBold,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

@Composable
private fun OffContent() {
    val c = FerryTheme.colors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    FerryCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FerryIconBox("send")
            Column(Modifier.weight(1f)) {
                FerryText("使用 Ferry", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                Spacer(Modifier.height(3.dp))
                FerryText(
                    "mDNS 发现 · TLS 点对点加密传输 · 无服务器",
                    12.5.sp, c.text2, lineHeight = 19.sp,
                )
            }
            FerrySwitch(checked = false, onCheckedChange = { FerryController.setEnabled(ctx, true) })
        }
    }
    FerryText(
        "默认仅向受信任设备广播，可在主页或设置中切换可见性。",
        12.sp, c.text3, lineHeight = 19.sp,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

@Composable
private fun VisibilityCard(state: UiState) {
    val c = FerryTheme.colors
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.visibility) {
        while (state.visibility == "everyone") {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    FerryCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FerryIconBox("eye")
            Column(Modifier.weight(1f)) {
                FerryText("可见性", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                Spacer(Modifier.height(3.dp))
                when (state.visibility) {
                    "off" -> FerryText("不广播，拒绝入站连接。", 12.5.sp, c.text2, lineHeight = 19.sp)
                    "everyone" -> {
                        val left = max(0L, state.everyoneUntil - now)
                        val text = buildAnnotatedString {
                            append("所有人可见 · ")
                            withStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.Bold)) {
                                append(fmtCountdown(left))
                            }
                            append(" 后自动降级为仅受信任设备")
                        }
                        Text(text, color = c.text2, fontSize = 12.5.sp, lineHeight = 19.sp)
                    }
                    else -> FerryText("仅向已配对设备广播。", 12.5.sp, c.text2, lineHeight = 19.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        VisibilitySeg(selected = state.visibility, onSelect = { FerryController.setVisibility(it) })
        if (state.visibility == "everyone") {
            Spacer(Modifier.height(8.dp))
            FerryText("临时向所有设备开放广播，到期自动降级。", 12.5.sp, c.text2, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun TransfersSection(state: UiState) {
    val list = state.transfers
    if (list.isEmpty()) return
    SectionTitle("传输中", modifier = Modifier.padding(top = 8.dp, bottom = 10.dp).padding(horizontal = 2.dp))
    list.forEach { t -> TransferCard(t) }
}

@Composable
private fun TransferCard(t: TransferUi) {
    val c = FerryTheme.colors
    val pct = if (t.total > 0) ((t.done * 100) / t.total).toInt().coerceIn(0, 100) else 0
    FerryCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FerryIconBox(if (t.outgoing) "up" else "down", tint = c.accent)
            Column(Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FerryText(
                        (if (t.outgoing) "→ " else "← ") + t.peerName,
                        14.5.sp, c.text, weight = FontWeight.Medium, maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    FerryText("$pct%", 12.5.sp, c.accent, weight = FontWeight.Bold)
                }
                Spacer(Modifier.height(3.dp))
                val line = if (t.outgoing) {
                    "${t.label} · ${fmtBytes(t.done)} / ${fmtBytes(t.total)}"
                } else {
                    "正在接收 ${t.count} 项 · ${fmtBytes(t.done)} / ${fmtBytes(t.total)}"
                }
                FerryText(line, 12.5.sp, c.text2, lineHeight = 19.sp)
                Spacer(Modifier.height(9.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(c.segment),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(pct / 100f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(c.accent),
                    )
                }
                Spacer(Modifier.height(7.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val meta = if (t.status == "done") {
                        "已完成 · 校验通过"
                    } else {
                        val remain = if (t.speedBps > 0) (t.total - t.done).toDouble() / t.speedBps else 0.0
                        fmtSpeed(t.speedBps) + if (remain > 0.5) " · 剩余 ${fmtEta(remain)}" else " · 正在校验…"
                    }
                    FerryText(meta, 12.5.sp, c.text2, maxLines = 1, modifier = Modifier.weight(1f))
                    if (t.status == "active") {
                        LinkButton("取消", c.danger, onClick = { FerryController.requestCancelTransfer(t.id) })
                    } else {
                        FerryIcon("check", size = 15.dp, tint = c.accent, modifier = Modifier.padding(horizontal = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun NearbySection(state: UiState, pick: PickLauncher) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp, bottom = 10.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle("附近的设备")
        Spacer(Modifier.weight(1f))
        FerryButton("刷新", onClick = { FerryController.refresh() }, small = true, leadingIcon = "refresh", iconSize = 14.dp)
    }
    if (state.peers.isEmpty()) {
        EmptyPeersCard()
    } else {
        // 每个设备最近一次传输（发送或接收）的时间：已配对分组按它倒序排列
        val lastTouch = remember(state.history, state.transfers) {
            val m = HashMap<String, Long>()
            for (r in state.history) {
                if (r.peerId.isNotBlank()) m[r.peerId] = maxOf(m[r.peerId] ?: 0L, r.ts)
            }
            for (t in state.transfers) {
                if (t.peerId.isNotBlank()) m[t.peerId] = maxOf(m[t.peerId] ?: 0L, t.startedAt)
            }
            m
        }
        val paired = state.peers
            .filter { it.trusted }
            .sortedWith(compareByDescending<PeerUi> { lastTouch[it.id] ?: 0L }.thenBy { it.name.lowercase() })
        val unpaired = state.peers.filter { !it.trusted }
        if (paired.isNotEmpty()) {
            // 已配对分组标题右侧：最近一次传输的时分秒（按最近传输时间倒序排列）
            val latest = paired.maxOfOrNull { lastTouch[it.id] ?: 0L } ?: 0L
            PeerGroupHeader(
                "已配对", paired.size,
                if (latest > 0L) "最近 ${fmtClock(latest)}" else null,
                ifPaired = true,
            )
            paired.forEach { p -> PeerCard(p, state, pick, lastTransferAt = lastTouch[p.id] ?: 0L) }
        }
        if (unpaired.isNotEmpty()) {
            PeerGroupHeader("未配对", unpaired.size, null, ifPaired = false)
            unpaired.forEach { p -> PeerCard(p, state, pick) }
        }
    }
}

@Composable
private fun PeerGroupHeader(title: String, count: Int, hint: String?, ifPaired: Boolean) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 8.dp)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FerryIcon(if (ifPaired) "shield" else "wifi", size = 14.dp, tint = if (ifPaired) c.accent else c.text2)
        FerryText(title, 13.sp, c.text, weight = FontWeight.SemiBold)
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(c.card)
                .border(1.dp, c.border, RoundedCornerShape(999.dp))
                .padding(horizontal = 7.dp, vertical = 1.dp),
        ) {
            FerryText("$count", 11.sp, c.text2, weight = FontWeight.SemiBold)
        }
        if (hint != null) {
            Spacer(Modifier.weight(1f))
            FerryText(hint, 11.5.sp, c.text3)
        }
    }
}

@Composable
fun EmptyPeersCard() {
    val c = FerryTheme.colors
    FerryCard {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FerryIconBox("wifi")
            Column(Modifier.weight(1f)) {
                FerryText("未发现设备", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                Spacer(Modifier.height(3.dp))
                FerryText(
                    "同一子网内未发现运行 Ferry 的设备。",
                    12.5.sp, c.text2, lineHeight = 19.sp,
                )
            }
        }
    }
}

@Composable
fun PeerCard(p: PeerUi, state: UiState, pick: PickLauncher, lastTransferAt: Long = 0L) {
    val c = FerryTheme.colors
    FerryCard(onClick = { FerryController.openPeerSheet(p.id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FerryIconBox(
                name = if (p.trusted) "shield" else peerIconName(p),
                tint = if (p.trusted) c.accent else c.text2,
            )
            Column(Modifier.weight(1f)) {
                FerryText(p.name, 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                Spacer(Modifier.height(3.dp))
                FerryText(peerSubtitle(p), 12.5.sp, c.text2, lineHeight = 19.sp)
                if (p.trusted && lastTransferAt > 0L) {
                    Spacer(Modifier.height(2.dp))
                    FerryText("最近 ${fmtClock(lastTransferAt)}", 11.5.sp, c.text3, lineHeight = 17.sp)
                }
            }
            FerryButton(
                "发送",
                onClick = { FerryController.openPeerSheet(p.id) },
                style = BtnStyle.PrimarySoft,
                small = true,
            )
        }
    }
}