package com.ferry.transfer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.data.ConfirmUi
import com.ferry.transfer.data.HistoryDeleteUi
import com.ferry.transfer.data.TransferRecord
import com.ferry.transfer.data.UiState
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme

@Composable
fun HistoryScreen(state: UiState) {
    val c = FerryTheme.colors
    // 当前 Tab：0 上传 / 1 下载；滚动位置分别保存在各自的 ScrollState 中，切换 Tab 不丢失
    var tab by rememberSaveable { mutableStateOf(0) }
    val upScroll = rememberScrollState()
    val downScroll = rememberScrollState()
    val uploads = remember(state.history) { state.history.filter { it.outgoing }.sortedByDescending { it.ts } }
    val downloads = remember(state.history) { state.history.filter { !it.outgoing }.sortedByDescending { it.ts } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        // 固定顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconCircleButton(
                "chevLeft",
                onClick = { FerryController.setView("home") },
                iconSize = 22.dp,
                modifier = Modifier.offset(x = (-8).dp),
            )
            FerryText("历史记录", 17.sp, c.text, weight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (state.history.isNotEmpty()) {
                LinkButton("清空", c.danger, onClick = { FerryController.requestClearHistory() })
            }
        }

        if (state.history.isEmpty()) {
            FerryCard {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FerryIconBox("history")
                    Column(Modifier.weight(1f)) {
                        FerryText("暂无传输记录", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                        Spacer(Modifier.height(3.dp))
                        FerryText(
                            "点击记录查看文件；删除时可同时删除本地文件。",
                            12.5.sp, c.text2, lineHeight = 19.sp,
                        )
                    }
                }
            }
        } else {
            FerryText(
                "共 ${state.history.size} 条 · 点击查看文件",
                12.sp, c.text3, lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 10.dp),
            )
            // 固定 Tab：上传 / 下载
            HistoryTabBar(
                tab = tab,
                uploadCount = uploads.size,
                downloadCount = downloads.size,
                onSelect = { tab = it },
            )
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(if (tab == 0) upScroll else downScroll)
                    .padding(bottom = 30.dp),
            ) {
                val list = if (tab == 0) uploads else downloads
                if (list.isEmpty()) {
                    FerryText(
                        if (tab == 0) "暂无上传记录" else "暂无下载记录",
                        13.sp, c.text3, lineHeight = 20.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                        textAlign = TextAlign.Center,
                    )
                } else {
                    // 当前 Tab 内按日期倒序分组，日期内按时间倒序
                    list.groupBy { fmtDayKey(it.ts) }.forEach { (_, dayItems) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 6.dp)
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FerryText(fmtDayLabel(dayItems.first().ts), 12.sp, c.text2, weight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            FerryText("${dayItems.size} 项", 11.5.sp, c.text3)
                        }
                        dayItems.forEach { r -> HistoryCard(r) }
                    }
                }
            }
        }
    }
}

/** 顶部固定 Tab：上传 / 下载。 */
@Composable
private fun HistoryTabBar(tab: Int, uploadCount: Int, downloadCount: Int, onSelect: (Int) -> Unit) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.segment)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        HistoryTabItem(
            "上传", "upload", uploadCount, selected = tab == 0,
            modifier = Modifier.weight(1f), onClick = { onSelect(0) },
        )
        HistoryTabItem(
            "下载", "download", downloadCount, selected = tab == 1,
            modifier = Modifier.weight(1f), onClick = { onSelect(1) },
        )
    }
}

@Composable
private fun HistoryTabItem(
    title: String,
    icon: String,
    count: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(9.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (selected) c.segOn else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        FerryIcon(icon, size = 15.dp, tint = if (selected) c.accent else c.text3)
        Spacer(Modifier.width(6.dp))
        FerryText(
            title,
            13.5.sp,
            if (selected) c.text else c.text2,
            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
        Spacer(Modifier.width(5.dp))
        FerryText("$count", 11.5.sp, if (selected) c.accent else c.text3, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun HistoryCard(r: TransferRecord) {
    val c = FerryTheme.colors
    val ok = r.status == "ok"
    val failed = r.status == "failed"
    val iconTint = when {
        ok -> c.accent
        failed -> c.danger
        else -> c.text2
    }
    val statusText = when {
        ok -> if (r.outgoing) "已发送" else if (r.savedTo.isNotBlank()) "已接收 · 已保存到 ${r.savedTo}" else "已接收"
        failed -> (if (r.outgoing) "发送失败：" else "接收失败：") + (r.error ?: "未知错误")
        else -> "已取消"
    }
    val statusColor = when {
        ok -> c.accent
        failed -> c.danger
        else -> c.text2
    }
    FerryCard(onClick = { FerryController.openHistoryFiles(r.id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // 方向图标：SVG 矢量（上传 / 下载）
            FerryIconBox(if (r.outgoing) "upload" else "download", tint = iconTint)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FerryText(
                        r.peerName,
                        14.5.sp, c.text, weight = FontWeight.Medium, maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(8.dp))
                    FerryText(fmtClock(r.ts), 12.sp, c.text3, maxLines = 1)
                }
                Spacer(Modifier.height(3.dp))
                FerryText("${r.itemsText} · ${fmtBytes(r.totalBytes)}", 12.5.sp, c.text2, lineHeight = 19.sp)
                Spacer(Modifier.height(3.dp))
                FerryText(statusText, 12.5.sp, statusColor, lineHeight = 18.sp, maxLines = 2)
                if (r.paths.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            FerryIcon("folderDown", size = 13.dp, tint = c.accent)
                            FerryText("查看文件（${r.paths.size} 项）", 12.sp, c.accent, weight = FontWeight.SemiBold)
                        }
                        Spacer(Modifier.weight(1f))
                        // 重复发送：点击后重新选择已配对设备
                        FerryButton(
                            "重发",
                            onClick = { FerryController.requestResend(r.id) },
                            small = true,
                            leadingIcon = "send",
                            iconSize = 13.dp,
                        )
                    }
                }
            }
            IconCircleButton(
                "trash",
                onClick = { FerryController.requestDeleteHistory(r.id) },
                tint = c.text2,
                iconSize = 18.dp,
                modifier = Modifier.offset(y = (-3).dp).size(32.dp),
            )
        }
    }
}

/** 删除记录确认弹窗：勾选「同时删除本地文件」后才会删除落盘文件。 */
@Composable
fun DeleteHistoryDialog(d: HistoryDeleteUi) {
    val c = FerryTheme.colors
    var alsoDelete by remember(d) { mutableStateOf(false) }
    val hasFiles = d.filePaths.isNotEmpty()
    Dialog(onDismissRequest = { FerryController.dismissHistoryDelete() }) {
        val shape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(18.dp, shape)
                .clip(shape)
                .background(c.sheet)
                .border(1.dp, c.border, shape)
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.dangerSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    FerryIcon("trash", size = 18.dp, tint = c.danger)
                }
                FerryText(d.title, 16.sp, c.text, weight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            FerryText(d.desc, 13.sp, c.text2, lineHeight = 20.sp)

            if (hasFiles) {
                Spacer(Modifier.height(14.dp))
                val boxShape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(boxShape)
                        .background(c.card)
                        .border(1.dp, if (alsoDelete) c.danger else c.border, boxShape)
                        .toggleable(value = alsoDelete, role = Role.Checkbox, onValueChange = { alsoDelete = it })
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CheckMark(on = alsoDelete, size = 22.dp)
                    Column(Modifier.weight(1f)) {
                        FerryText("同时删除本地文件", 14.sp, c.text, weight = FontWeight.Medium)
                        Spacer(Modifier.height(2.dp))
                        FerryText("共 ${d.filePaths.size} 项，删除后无法恢复", 12.sp, c.text2)
                    }
                }
            } else if (d.filesGoneNote != null) {
                Spacer(Modifier.height(8.dp))
                FerryText(d.filesGoneNote, 12.5.sp, c.text3, lineHeight = 18.sp)
            }

            Spacer(Modifier.height(18.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FerryButton(
                    "取消",
                    onClick = { FerryController.dismissHistoryDelete() },
                    modifier = Modifier.weight(1f),
                    block = true,
                )
                FerryButton(
                    text = if (alsoDelete && hasFiles) "删除记录和文件" else "删除",
                    onClick = { FerryController.confirmHistoryDelete(alsoDelete && hasFiles) },
                    modifier = Modifier.weight(1f),
                    style = BtnStyle.Danger,
                    block = true,
                )
            }
        }
    }
}
/** 忘记设备、取消传输等危险操作前的二次确认弹窗。 */
@Composable
fun ConfirmDialog(c: ConfirmUi) {
    val col = FerryTheme.colors
    Dialog(onDismissRequest = { FerryController.dismissConfirm() }) {
        val shape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(18.dp, shape)
                .clip(shape)
                .background(col.sheet)
                .border(1.dp, col.border, shape)
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(col.dangerSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    FerryIcon(if (c.icon == "shield") "shield" else "trash", size = 18.dp, tint = col.danger)
                }
                FerryText(c.title, 16.sp, col.text, weight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            FerryText(c.desc, 13.sp, col.text2, lineHeight = 20.sp)
            Spacer(Modifier.height(18.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FerryButton(
                    "取消",
                    onClick = { FerryController.dismissConfirm() },
                    modifier = Modifier.weight(1f),
                    block = true,
                )
                FerryButton(
                    text = c.confirmText,
                    onClick = { FerryController.confirmAction() },
                    modifier = Modifier.weight(1f),
                    style = BtnStyle.Danger,
                    block = true,
                )
            }
        }
    }
}
