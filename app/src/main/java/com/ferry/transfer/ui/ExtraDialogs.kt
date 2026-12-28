package com.ferry.transfer.ui

import android.graphics.Color as AndroidColor
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.data.HistoryFilesUi
import com.ferry.transfer.data.PendingSendUi
import com.ferry.transfer.data.TextPromptUi
import com.ferry.transfer.platform.FileOpener
import com.ferry.transfer.platform.FileOps
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ------------------------------------------------------------------------------------------- 发送前文件清单警示弹窗

/** 发送前的待发送文件列表警示弹窗：确认后才能发送。 */
@Composable
fun SendConfirmDialog(p: PendingSendUi) {
    val c = FerryTheme.colors
    Dialog(onDismissRequest = { FerryController.dismissPendingSend() }) {
        val shape = RoundedCornerShape(22.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(18.dp, shape)
                .clip(shape)
                .background(c.sheet)
                .border(1.dp, c.border, shape)
                .padding(horizontal = 18.dp, vertical = 18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.warnSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    FerryIcon("alert", size = 18.dp, tint = c.warn)
                }
                FerryText("确认发送这些文件？", 16.sp, c.text, weight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
            FerryText(
                "目标：${p.peerName}。核对清单后开始传输。",
                13.sp, c.text2, lineHeight = 19.sp,
            )
            Spacer(Modifier.height(10.dp))
            val boxShape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 250.dp)
                    .clip(boxShape)
                    .background(c.card)
                    .border(1.dp, c.border, boxShape),
            ) {
                LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(4.dp)) {
                    itemsIndexed(p.entries) { _, e ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FerryIcon(if (e.dir) "folder" else entryIcon(e.name), size = 17.dp, tint = if (e.dir) c.accent else c.text2)
                            FerryText(
                                e.name, 13.5.sp, c.text, weight = FontWeight.Medium, maxLines = 2,
                                modifier = Modifier.weight(1f),
                            )
                            FerryText(
                                if (e.dir) "文件夹" else fmtBytes(e.size),
                                11.5.sp, c.text2, maxLines = 1,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FerryText("共 ${p.fileCount} 个文件", 12.5.sp, c.text2, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                FerryText(fmtBytes(p.totalBytes), 12.5.sp, c.accent, weight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FerryButton(
                    "取消",
                    onClick = { FerryController.dismissPendingSend() },
                    modifier = Modifier.weight(1f),
                    block = true,
                )
                FerryButton(
                    "确认发送",
                    onClick = { FerryController.confirmPendingSend() },
                    modifier = Modifier.weight(1f),
                    style = BtnStyle.Primary,
                    block = true,
                )
            }
        }
    }
}

private fun entryIcon(name: String): String {
    val mime = FileOpener.mimeOf(name) ?: return "file"
    return when {
        mime.startsWith("image/") -> "image"
        mime.startsWith("video/") -> "video"
        mime.startsWith("audio/") -> "play"
        else -> "file"
    }
}

// ------------------------------------------------------------------------------------------- 发送文本弹窗

/**
 * 发送文本弹窗：不限字数。输入框使用系统原生 EditText（多行纵向滚动、关闭输入建议），
 * 大段文本粘贴/输入时不会触发 Compose 全量重组，字数统计单独放在子组件里刷新。
 */
@Composable
fun TextComposeDialog(p: TextPromptUi) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val holder = remember { arrayOfNulls<EditText>(1) }
    val countState = remember { mutableIntStateOf(0) }
    Dialog(
        onDismissRequest = { FerryController.dismissTextPrompt() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(22.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(18.dp, shape)
                    .clip(shape)
                    .background(c.sheet)
                    .border(1.dp, c.border, shape)
                    .padding(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft),
                        contentAlignment = Alignment.Center,
                    ) {
                        FerryIcon("text", size = 18.dp, tint = c.accent)
                    }
                    Column(Modifier.weight(1f)) {
                        FerryText("发送文本到 ${p.peerName}", 16.sp, c.text, weight = FontWeight.Bold, maxLines = 1)
                    }
                    IconCircleButton("x", onClick = { FerryController.dismissTextPrompt() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.height(12.dp))
                val boxShape = RoundedCornerShape(12.dp)
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                        .clip(boxShape)
                        .background(c.card)
                        .border(1.5.dp, c.border, boxShape)
                        .padding(12.dp),
                    factory = { cx ->
                        EditText(cx).apply {
                            setBackgroundColor(AndroidColor.TRANSPARENT)
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                            setTextColor(c.text.toArgb())
                            setHintTextColor(c.text3.toArgb())
                            hint = "输入文本…"
                            textSize = 15f
                            gravity = Gravity.TOP or Gravity.START
                            isSingleLine = false
                            minLines = 8
                            setPadding(0, 0, 0, 0)
                            isVerticalScrollBarEnabled = true
                            addTextChangedListener(object : TextWatcher {
                                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                                override fun afterTextChanged(s: Editable?) {
                                    countState.intValue = s?.length ?: 0
                                }
                            })
                            holder[0] = this
                        }
                    },
                )
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    CharCounter(countState)
                }
                Spacer(Modifier.height(14.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FerryButton(
                        "取消",
                        onClick = { FerryController.dismissTextPrompt() },
                        modifier = Modifier.weight(1f),
                        block = true,
                    )
                    FerryButton(
                        "下一步",
                        onClick = {
                            val text = holder[0]?.text?.toString() ?: ""
                            if (text.isEmpty()) FerryController.showToast("文本不能为空")
                            else FerryController.sendText(ctx.applicationContext, text)
                        },
                        modifier = Modifier.weight(1f),
                        style = BtnStyle.Primary,
                        block = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun CharCounter(state: IntState) {
    FerryText("已输入 ${state.intValue} 字", 11.5.sp, FerryTheme.colors.text3)
}

// ------------------------------------------------------------------------------------------- 历史记录查看文件

private data class Crumb(val label: String, val path: String)

private data class BrowserEntry(
    val name: String,
    val path: String,
    val dir: Boolean,
    val size: Long,
    val exists: Boolean = true,
)

/** 点击历史记录后弹出的文件查看器：递归浏览记录里的文件（文件夹可逐级进入），支持的类型点击即可打开。 */
@Composable
fun HistoryFilesDialog(d: HistoryFilesUi) {
    val c = FerryTheme.colors
    Dialog(
        onDismissRequest = { FerryController.closeHistoryFiles() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 36.dp),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(22.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 620.dp)
                    .shadow(18.dp, shape)
                    .clip(shape)
                    .background(c.sheet)
                    .border(1.dp, c.border, shape)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FerryIconBox("folderDown", tint = c.accent)
                    Column(Modifier.weight(1f)) {
                        FerryText("查看文件", 16.sp, c.text, weight = FontWeight.Bold, maxLines = 1)
                        FerryText(d.title, 12.5.sp, c.text2, maxLines = 1)
                    }
                    IconCircleButton("x", onClick = { FerryController.closeHistoryFiles() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.height(4.dp))
                FerryText(d.subtitle, 12.sp, c.text3, lineHeight = 17.sp)
                Spacer(Modifier.height(10.dp))
                HistoryFileBrowser(d)
            }
        }
    }
}

@Composable
private fun HistoryFileBrowser(d: HistoryFilesUi) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val roots = remember(d.recordId) { d.paths.filter { it.isNotBlank() }.distinct() }
    val initialStack = remember(d.recordId) {
        val first = roots.firstOrNull()
        if (roots.size == 1 && first != null && runCatching { File(first).isDirectory }.getOrDefault(false)) {
            listOf(Crumb(File(first).name.ifBlank { "文件夹" }, first))
        } else {
            emptyList()
        }
    }
    var stack by remember(d.recordId) { mutableStateOf(initialStack) }
    val entries by produceState(initialValue = emptyList<BrowserEntry>(), stack, d.recordId) {
        value = withContext(Dispatchers.IO) {
            if (stack.isEmpty()) {
                roots.map { p ->
                    val f = File(p)
                    val exists = runCatching { f.exists() }.getOrDefault(false)
                    val isDir = runCatching { f.isDirectory }.getOrDefault(false)
                    BrowserEntry(
                        name = f.name.ifBlank { p },
                        path = p,
                        dir = isDir,
                        size = if (exists && !isDir) f.length() else 0L,
                        exists = exists,
                    )
                }
            } else {
                FileOps.listDir(stack.last().path).map { BrowserEntry(it.name, it.path, it.dir, it.size) }
            }
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(stack) { scroll.scrollTo(0) }

    // 路径导航
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (stack.isNotEmpty()) {
            FerryButton(
                "上一级",
                onClick = { stack = stack.dropLast(1) },
                small = true,
                leadingIcon = "chevLeft",
                iconSize = 14.dp,
            )
        }
        val crumb = if (stack.isEmpty()) "全部文件" else "全部文件 / " + stack.joinToString(" / ") { it.label }
        FerryText(crumb, 12.sp, c.text2, maxLines = 1, modifier = Modifier.weight(1f))
    }

    if (entries.isEmpty()) {
        FerryText(
            when {
                roots.isEmpty() -> "记录未保存本地路径。"
                stack.isEmpty() -> "文件已不存在。"
                else -> "目录为空"
            },
            13.sp, c.text3, lineHeight = 20.sp,
            modifier = Modifier.fillMaxWidth().padding(vertical = 22.dp),
            textAlign = TextAlign.Center,
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scroll),
    ) {
        entries.forEach { e ->
            val supported = !e.dir && FileOpener.isSupported(e.name)
            val detail = when {
                !e.exists -> "已不存在"
                e.dir -> "目录 · 点击进入"
                supported -> "${fmtBytes(e.size)} · 默认应用打开"
                else -> "${fmtBytes(e.size)} · 不支持"
            }
            val fg = when {
                !e.exists -> c.text3
                supported -> c.text
                else -> c.text2
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = e.exists) {
                        when {
                            e.dir -> stack = stack + Crumb(e.name, e.path)
                            FileOpener.isSupported(e.name) -> providedOpen(ctx, e.path)
                            else -> FerryController.showToast("不支持打开该文件类型")
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(11.dp),
            ) {
                FerryIcon(
                    when {
                        e.dir -> "folder"
                        else -> entryIcon(e.name)
                    },
                    size = 19.dp,
                    tint = if (e.dir) c.accent else if (supported) c.text2 else c.text3,
                )
                Column(Modifier.weight(1f)) {
                    FerryText(e.name, 14.sp, fg, weight = FontWeight.Medium, maxLines = 1)
                    Spacer(Modifier.height(1.dp))
                    FerryText(
                        e.path,
                        11.sp, c.text3,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp,
                    )
                    Spacer(Modifier.height(1.dp))
                    FerryText(detail, 11.5.sp, if (supported || e.dir) c.text2 else c.text3, maxLines = 1)
                }
                if (e.exists && (e.dir || supported)) {
                    FerryIcon("chevRight", size = 15.dp, tint = c.text3)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

private fun providedOpen(ctx: android.content.Context, path: String) {
    if (!FileOpener.isSupported(File(path).name)) {
        FerryController.showToast("不支持打开该文件类型")
        return
    }
    val err = FileOpener.open(ctx, path)
    if (err != null) FerryController.showToast(err)
}

// ------------------------------------------------------------------------------------------- 测速弹窗（过程 + 结果）

/** 测速弹窗：测试进行中显示进度与步骤，完成后在同一弹窗里显示上行 / 下行 / 延迟结果。 */
@Composable
fun SpeedTestDialog(peerId: String, peerName: String, measuring: Boolean, result: com.ferry.transfer.data.SpeedUi?) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = { FerryController.dismissSpeedDialog() }) {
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
                    modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    FerryIcon("gauge", size = 18.dp, tint = c.accent)
                }
                Column(Modifier.weight(1f)) {
                    FerryText("测试速度", 16.sp, c.text, weight = FontWeight.Bold)
                    FerryText(peerName, 12.5.sp, c.text2, maxLines = 1)
                }
            }
            Spacer(Modifier.height(16.dp))
            when {
                measuring || result == null -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        androidx.compose.material3.CircularProgressIndicator(
                            color = c.accent,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(26.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            FerryText("测速中 · $peerName", 14.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                            Spacer(Modifier.height(2.dp))
                            FerryText("测量 RTT 与上下行吞吐量。", 12.5.sp, c.text2, lineHeight = 18.sp)
                        }
                    }
                }
                !result.ok -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.dangerSoft)
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                    ) {
                        FerryIcon("alert", size = 17.dp, tint = c.danger)
                        FerryText("测速失败：${result.error ?: "未知错误"}", 13.sp, c.danger, lineHeight = 19.sp, weight = FontWeight.Medium)
                    }
                }
                else -> {
                    val est = minOf(result.upBps, result.downBps)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(c.card)
                            .border(1.dp, c.border, RoundedCornerShape(12.dp)),
                    ) {
                        SpeedRow("上行吞吐", fmtSpeed(result.upBps))
                        SpeedDivider()
                        SpeedRow("下行吞吐", fmtSpeed(result.downBps))
                        SpeedDivider()
                        SpeedRow("RTT", "${result.rttMs} ms")
                        SpeedDivider()
                        SpeedRow("估算带宽", "~ ${fmtSpeed(est)}", accent = true)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (measuring) {
                    FerryButton("取消", onClick = { FerryController.dismissSpeedDialog() }, modifier = Modifier.weight(1f), block = true)
                } else {
                    FerryButton("关闭", onClick = { FerryController.dismissSpeedDialog() }, modifier = Modifier.weight(1f), block = true)
                    FerryButton(
                        "重新测试",
                        onClick = { FerryController.measure(peerId) },
                        modifier = Modifier.weight(1f),
                        style = BtnStyle.Primary,
                        block = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpeedRow(label: String, value: String, accent: Boolean = false) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FerryText(label, 13.sp, c.text2, modifier = Modifier.weight(1f))
        FerryText(value, 14.5.sp, if (accent) c.accent else c.text, weight = FontWeight.SemiBold)
    }
}

@Composable
private fun SpeedDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(FerryTheme.colors.border))
}