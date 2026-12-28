package com.ferry.transfer.ui

import android.content.Context
import android.os.Environment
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.core.PickedPath
import com.ferry.transfer.data.OfferUi
import com.ferry.transfer.data.PairingUi
import com.ferry.transfer.data.PickerMode
import com.ferry.transfer.data.SheetState
import com.ferry.transfer.data.UiState
import com.ferry.transfer.platform.FileOps
import com.ferry.transfer.platform.MediaOps
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FerrySheetHost(state: UiState, pick: PickLauncher, onRequestAllFiles: () -> Unit) {
    val ctx = LocalContext.current
    val c = FerryTheme.colors
    val pairing = state.pairing
    val offer = state.activeOffer
    val sheet = state.sheet
    val dismiss: () -> Unit = {
        when {
            pairing != null -> FerryController.cancelPairing()
            offer != null -> FerryController.rejectOffer(ctx, offer.id)
            else -> FerryController.closeSheet()
        }
    }
    val key: Any? = when {
        pairing != null -> "pair:${pairing.peerId}"
        offer != null -> "offer:${offer.id}"
        sheet != null -> sheet
        else -> null
    }
    if (key != null) {
        key(key) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = dismiss,
                sheetState = sheetState,
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
                containerColor = c.sheet,
                scrimColor = c.overlay,
                tonalElevation = 0.dp,
                dragHandle = {
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
                        GrabHandle()
                    }
                },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp)
                        .padding(bottom = 22.dp)
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    when {
                        pairing != null -> PairSheet(pairing, state)
                        offer != null -> OfferSheet(offer, state, onReject = { FerryController.rejectOffer(ctx, offer.id) })
                        sheet is SheetState.Peer -> PeerSheet(sheet.peerId, state, pick)
                        sheet is SheetState.Picker -> PickerSheet(sheet, state)
                        sheet is SheetState.VisibilityPicker -> VisSheet(state)
                        sheet is SheetState.NameEdit -> NameSheet(state)
                        sheet is SheetState.InboxPicker -> InboxSheet(state, onRequestAllFiles)
                        sheet is SheetState.PhotoQuality -> PhotoQualitySheet(state)
                        sheet is SheetState.ResendPicker -> ResendSheet(sheet, state)
                        sheet is SheetState.SharePicker -> ShareSheet(sheet, state)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------------- 设备动作面板

@Composable
private fun PeerSheet(peerId: String, state: UiState, pick: PickLauncher) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = state.peers.firstOrNull { it.id == peerId } ?: state.trusted.firstOrNull { it.id == peerId }
    val name = p?.name ?: FerryController.displayName(peerId)
    val os = p?.os ?: "android"
    val trusted = p?.trusted ?: false
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FerryIconBox(
            if (trusted) "shield" else peerIconForOs(os),
            tint = if (trusted) c.accent else c.text2,
            size = 19.dp,
            modifier = Modifier.size(24.dp),
        )
        FerryText(name, 14.sp, c.text, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
        FerryText(
            osLabelOf(os) + (if (!p?.ip.isNullOrBlank()) " · ${p.ip}" else "") + if (trusted) " · 已配对" else " · 未配对",
            12.5.sp, c.text2, maxLines = 1,
        )
    }
    val menuShape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .clip(menuShape)
            .background(c.card)
            .border(1.dp, c.border, menuShape),
    ) {
        MenuRow("image", "发送图片 / 视频…") { launchMediaPicker(peerId, pick) }
        HorizontalDivider(color = c.border, thickness = 1.dp)
        MenuRow("camera", "拍照发送") { launchCameraPicker(peerId, pick) }
        HorizontalDivider(color = c.border, thickness = 1.dp)
        MenuRow("folder", "发送文件 / 文件夹…") { launchFileFolderPicker(state, peerId, pick) }
        HorizontalDivider(color = c.border, thickness = 1.dp)
        MenuRow("text", "发送文本…") { FerryController.openTextPrompt(peerId) }
        HorizontalDivider(color = c.border, thickness = 1.dp)
        MenuRow("clipboard", "发送剪贴板文本") { sendClipboardText(ctx, peerId, scope) }
        HorizontalDivider(color = c.border, thickness = 1.dp)
        MenuRow("gauge", "测试速度") { FerryController.measure(peerId) }
        if (!trusted) {
            HorizontalDivider(color = c.border, thickness = 1.dp)
            MenuRow("link", "配对此设备") { FerryController.pair(peerId) }
        }
        if (trusted) {
            HorizontalDivider(color = c.border, thickness = 1.dp)
            MenuRow("trash", "忘记此设备", danger = true) { FerryController.requestForget(peerId) }
        }
    }
    Spacer(Modifier.height(14.dp))
    FerryButton("取消", onClick = { FerryController.closeSheet() }, block = true)
}

/** 读取系统剪贴板文本，按原格式保存为 txt（前 10 个字符 + HHmmss.txt）后发送。 */
private fun sendClipboardText(ctx: Context, peerId: String, scope: kotlinx.coroutines.CoroutineScope) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
    val clip = cm?.primaryClip
    val text = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx)?.toString() ?: "" else ""
    if (text.isBlank()) {
        FerryController.showToast("剪贴板为空")
        return
    }
    scope.launch {
        val saved = withContext(Dispatchers.IO) { MediaOps.saveClipboardText(ctx.applicationContext, text) }
        if (saved == null) {
            FerryController.showToast("写入缓存失败")
        } else {
            FerryController.showToast("已生成 ${saved.name}")
            FerryController.requestSend(ctx.applicationContext, peerId, listOf(saved))
        }
    }
}

@Composable
private fun MenuRow(icon: String, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = FerryTheme.colors
    val fg = if (danger) c.danger else c.text
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        FerryIcon(icon, size = 19.dp, tint = if (danger) c.danger else c.text2)
        FerryText(text, 15.sp, fg, maxLines = 1)
    }
}

// ------------------------------------------------------------------------------------------- 文件 / 文件夹统一选择器

/**
 * 发送文件与发送文件夹合并后的选择器（沿用原来的文件夹浏览器）：
 * 文件夹点击整行即可选中（也可点「进入」继续浏览），文件可多选，可同时选择文件和文件夹。
 * 选择好后进入发送前待发送文件清单确认弹窗。
 */
@Composable
private fun PickerSheet(sh: SheetState.Picker, state: UiState) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val p = state.peers.firstOrNull { it.id == sh.peerId } ?: state.trusted.firstOrNull { it.id == sh.peerId }
    val peerName = p?.name ?: "设备"
    val root = remember { FileOps.publicRoot() }
    var curDir by remember {
        mutableStateOf(
            // 记住上次发送时停留的目录，下次直接从这里打开，不用重新逐级选择
            FerryController.savedPickerDir(sh.mode).ifBlank {
                val dl = File(root, Environment.DIRECTORY_DOWNLOADS)
                val hasEntries = dl.isDirectory && runCatching {
                    dl.listFiles()?.any { !it.name.startsWith(".") } == true
                }.getOrDefault(false)
                if (hasEntries) dl.absolutePath else root
            }
        )
    }
    LaunchedEffect(curDir) { FerryController.rememberPickerDir(sh.mode, curDir) }
    val selectedFiles = remember { mutableStateMapOf<String, PickedPath>() }
    var selectedFolder by remember { mutableStateOf<PickedPath?>(null) }
    var folderStats by remember { mutableStateOf<Pair<Int, Long>?>(null) }

    val entries by produceState(initialValue = emptyList<FileOps.FsEntry>(), curDir) {
        value = withContext(Dispatchers.IO) { FileOps.listDir(curDir) }
    }
    LaunchedEffect(selectedFolder?.path) {
        val f = selectedFolder
        folderStats = if (f == null) null else withContext(Dispatchers.IO) { FileOps.dirStats(f.path) }
    }

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        FerryText(
            "发送文件 / 文件夹到 $peerName",
            14.sp, c.text, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f),
        )
        IconCircleButton("x", onClick = { FerryController.closeSheet() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    FerryText(
        "多选文件或目录（目录递归包含子目录）；点「进入」浏览下级目录。",
        13.sp, c.text2, lineHeight = 21.sp, modifier = Modifier.padding(bottom = 8.dp),
    )

    // 路径导航
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (curDir != root && curDir.length > root.length) {
            FerryButton(
                "上一级",
                onClick = { curDir = File(curDir).parent ?: root },
                small = true,
                leadingIcon = "chevLeft",
                iconSize = 14.dp,
            )
        }
        val rel = curDir.removePrefix(root).trim('/')
        val crumb = if (rel.isEmpty()) "内部存储" else "内部存储 / " + rel.split("/").joinToString(" / ")
        FerryText(crumb, 12.sp, c.text2, maxLines = 1, modifier = Modifier.weight(1f))
    }

    if (curDir != root && curDir.length > root.length) {
        val curName = File(curDir).name
        PickerRow(
            name = curName,
            detail = "当前目录",
            on = selectedFolder?.path == curDir,
            radio = true,
            icon = "folder",
            showCheck = true,
            onClick = { selectedFolder = if (selectedFolder?.path == curDir) null else PickedPath(curDir, curName, 0L) },
        )
    }

    if (entries.isEmpty()) {
        FerryText("目录为空", 13.sp, c.text3, modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp), textAlign = TextAlign.Center)
    }
    entries.take(200).forEach { e ->
        if (e.dir) {
            PickerRow(
                name = e.name,
                detail = "文件夹",
                on = selectedFolder?.path == e.path,
                radio = true,
                icon = "folder",
                showCheck = true,
                onClick = { selectedFolder = if (selectedFolder?.path == e.path) null else PickedPath(e.path, e.name, 0L) },
                trailing = {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { curDir = e.path }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        FerryText("进入", 12.5.sp, c.accent, weight = FontWeight.SemiBold)
                        FerryIcon("chevRight", size = 14.dp, tint = c.accent)
                    }
                },
            )
        } else {
            val on = selectedFiles.containsKey(e.path)
            PickerRow(
                name = e.name,
                detail = fmtBytes(e.size),
                on = on,
                radio = false,
                icon = iconForName(e.name),
                showCheck = true,
                onClick = {
                    if (on) selectedFiles.remove(e.path)
                    else selectedFiles[e.path] = PickedPath(e.path, e.name, e.size)
                },
            )
        }
    }
    if (entries.size > 200) {
        FerryText("仅显示前 200 项，进入子目录查看其余项", 12.sp, c.text3, modifier = Modifier.padding(vertical = 6.dp))
    }

    // 底部确认按钮
    Spacer(Modifier.height(12.dp))
    val folder = selectedFolder
    val stats = folderStats
    val folderReady = folder == null || stats != null
    val selectedCount = selectedFiles.size + if (folder != null) 1 else 0
    val totalSize = selectedFiles.values.sumOf { it.size } + (if (folder != null) (stats?.second ?: 0L) else 0L)
    FerryButton(
        text = if (selectedCount == 0) "请选择文件或文件夹" else "发送 $selectedCount 项 · ${fmtBytes(totalSize)}",
        onClick = {
            val list = ArrayList<PickedPath>(selectedFiles.size + 1)
            list.addAll(selectedFiles.values)
            if (folder != null && stats != null) {
                list.add(PickedPath(folder.path, "${folder.name}（文件夹）", stats.second))
            }
            if (list.isNotEmpty()) {
                FerryController.requestSend(ctx, sh.peerId, list, folderFileCount = stats?.first ?: -1)
            }
        },
        block = true,
        style = BtnStyle.Primary,
        enabled = selectedCount > 0 && folderReady,
    )
}

private fun iconForName(name: String): String {
    val mime = com.ferry.transfer.platform.FileOpener.mimeOf(name) ?: return "file"
    return when {
        mime.startsWith("image/") -> "image"
        mime.startsWith("video/") -> "video"
        mime.startsWith("audio/") -> "play"
        else -> "file"
    }
}

@Composable
private fun PickerRow(
    name: String,
    detail: String,
    on: Boolean,
    radio: Boolean,
    icon: String,
    showCheck: Boolean,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showCheck) {
            CheckMark(on = on, radio = radio, size = if (radio) 22.dp else 22.dp)
        }
        FerryIcon(icon, size = 19.dp, tint = if (on) c.accent else c.text2)
        Column(Modifier.weight(1f)) {
            FerryText(name, 14.5.sp, c.text, weight = FontWeight.Medium, maxLines = 1)
            Spacer(Modifier.height(1.dp))
            FerryText(detail, 12.sp, c.text2, maxLines = 1)
        }
        trailing?.invoke()
    }
}

// ------------------------------------------------------------------------------------------- 收到报价

@Composable
private fun OfferSheet(offer: OfferUi, state: UiState, onReject: () -> Unit) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val queued = state.offers.size - 1
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FerryIcon("send", size = 18.dp, tint = c.accent)
        FerryText("Ferry", 14.sp, c.text2, weight = FontWeight.Medium)
        if (queued > 0) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.card)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                FerryText("+$queued", 12.sp, c.text2, weight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.weight(1f))
        IconCircleButton("x", onClick = onReject, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    FerryText(
        "「${offer.fromName}」发起文件传输",
        18.sp, c.text, weight = FontWeight.Bold, lineHeight = 24.sp, letterSpacing = (-0.18).sp,
    )
    Spacer(Modifier.height(5.dp))
    FerryText(offerSummary(offer), 13.5.sp, c.text2, lineHeight = 20.sp)
    if (!offer.trusted) {
        Spacer(Modifier.height(10.dp))
        WarnLine("未配对设备 · 身份未验证")
    }
    Spacer(Modifier.height(12.dp))
    FerryText("保存到：${FerryController.savedFolderLabel()}", 12.5.sp, c.text3)
    Spacer(Modifier.height(20.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FerryButton("拒绝", onClick = onReject, modifier = Modifier.weight(1f), block = true)
        FerryButton("接受", onClick = { FerryController.acceptOffer(ctx, offer.id) }, modifier = Modifier.weight(1f), style = BtnStyle.Primary, block = true)
    }
}

@Composable
private fun WarnLine(text: String) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(c.warnSoft)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FerryIcon("alert", size = 15.dp, tint = c.warn)
        FerryText(text, 12.sp, c.warn, weight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ------------------------------------------------------------------------------------------- 配对码

@Composable
private fun PairSheet(pairing: PairingUi, state: UiState) {
    val c = FerryTheme.colors
    val p = state.peers.firstOrNull { it.id == pairing.peerId } ?: state.trusted.firstOrNull { it.id == pairing.peerId }
    val name = p?.name ?: FerryController.displayName(pairing.peerId)
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FerryIcon("link", size = 18.dp, tint = c.accent)
        FerryText("与「$name」配对", 14.sp, c.text, weight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        IconCircleButton("x", onClick = { FerryController.cancelPairing() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    FerryText(
        "核对两端六位配对码，确认后写入受信任设备列表。",
        13.sp, c.text2, lineHeight = 21.sp, modifier = Modifier.padding(top = 4.dp),
    )
    val code = pairing.code.padStart(6, '0')
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FerryText(code.take(3), 40.sp, c.text, weight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace, letterSpacing = 4.sp)
        Spacer(Modifier.width(18.dp))
        FerryText(code.drop(3), 40.sp, c.text, weight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace, letterSpacing = 4.sp)
    }
    Spacer(Modifier.height(20.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FerryButton("取消", onClick = { FerryController.cancelPairing() }, modifier = Modifier.weight(1f), block = true)
        FerryButton("配对", onClick = { FerryController.confirmPairing(true) }, modifier = Modifier.weight(1f), style = BtnStyle.Primary, block = true)
    }
}

// ------------------------------------------------------------------------------------------- 可见性选择

@Composable
private fun VisSheet(state: UiState) {
    val c = FerryTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        FerryText("可见性", 14.sp, c.text, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconCircleButton("x", onClick = { FerryController.closeSheet() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    val opts = listOf(
        Triple("off", "无人", "关闭广播，拒绝所有入站连接"),
        Triple("trusted", "仅受信任设备", "仅已配对设备可发现并发送"),
        Triple("everyone", "所有人（10 分钟）", "临时开放广播，10 分钟后降级为仅受信任设备"),
    )
    opts.forEach { (key, title, desc) ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { FerryController.setVisibility(key) }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CheckMark(on = state.visibility == key, radio = true, size = 22.dp)
            Column(Modifier.weight(1f)) {
                FerryText(title, 14.5.sp, c.text, weight = FontWeight.Medium)
                Spacer(Modifier.height(1.dp))
                FerryText(desc, 12.sp, c.text2)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------- 拍照画质

@Composable
private fun PhotoQualitySheet(state: UiState) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        FerryText("拍照画质", 14.sp, c.text, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconCircleButton("x", onClick = { FerryController.closeSheet() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    com.ferry.transfer.platform.PhotoCompressor.presets.forEach { p ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { FerryController.setPhotoQuality(ctx, p.key) }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CheckMark(on = state.photoQuality == p.key, radio = true, size = 22.dp)
            Column(Modifier.weight(1f)) {
                FerryText(p.label, 14.5.sp, c.text, weight = FontWeight.Medium)
                Spacer(Modifier.height(1.dp))
                FerryText(p.desc, 12.sp, c.text2)
            }
        }
    }
}

// ------------------------------------------------------------------------------------------- 历史记录重发：选择已配对设备

@Composable
private fun ResendSheet(sheet: SheetState.ResendPicker, state: UiState) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val rec = state.history.firstOrNull { it.id == sheet.recordId }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        FerryText("重发到", 14.sp, c.text, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconCircleButton("x", onClick = { FerryController.closeSheet() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    if (rec != null) {
        FerryText("${rec.itemsText} · ${fmtBytes(rec.totalBytes)}", 12.5.sp, c.text2, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 10.dp))
    }
    val devices = state.trusted
    if (devices.isEmpty()) {
        FerryCard {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FerryIconBox("link")
                Column(Modifier.weight(1f)) {
                    FerryText("暂无已配对设备", 14.5.sp, c.text, weight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    FerryText("先在设备菜单中选择「配对此设备」完成配对。", 12.5.sp, c.text2)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FerryButton("取消", onClick = { FerryController.closeSheet() }, block = true)
        return
    }
    devices.forEach { d ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.card)
                .border(1.dp, c.border, RoundedCornerShape(14.dp))
                .clickable { FerryController.resendHistoryTo(ctx, sheet.recordId, d.id) }
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FerryIconBox("shield", tint = c.accent)
            Column(Modifier.weight(1f)) {
                FerryText(d.name, 14.5.sp, c.text, weight = FontWeight.Medium, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                FerryText(
                    "已配对" + if (d.ip.isNotBlank()) " · ${d.ip}" else "",
                    12.sp, c.text2, maxLines = 1,
                )
            }
            FerryIcon("chevRight", size = 16.dp, tint = c.text3)
        }
    }
    Spacer(Modifier.height(6.dp))
    FerryButton("取消", onClick = { FerryController.closeSheet() }, block = true)
}

// ------------------------------------------------------------------------------------------- 系统分享：选择已配对设备

@Composable
private fun ShareSheet(sheet: SheetState.SharePicker, state: UiState) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        FerryText("分享到已配对设备", 14.sp, c.text, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconCircleButton("x", onClick = { FerryController.closeSheet() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    val total = sheet.items.sumOf { it.size }
    val summary = if (sheet.items.size == 1) sheet.items.first().name else "${sheet.items.firstOrNull()?.name ?: "文件"} 等 ${sheet.items.size} 项"
    FerryText("$summary · ${fmtBytes(total)}", 12.5.sp, c.text2, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 10.dp))
    val devices = state.trusted
    if (devices.isEmpty()) {
        FerryCard {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FerryIconBox("link")
                Column(Modifier.weight(1f)) {
                    FerryText("暂无已配对设备", 14.5.sp, c.text, weight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    FerryText("系统分享仅支持发送给已配对设备，请先在首页完成配对。", 12.5.sp, c.text2, lineHeight = 18.sp)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FerryButton("取消", onClick = { FerryController.closeSheet() }, block = true)
        return
    }
    devices.forEach { d ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(c.card)
                .border(1.dp, c.border, RoundedCornerShape(14.dp))
                .clickable { FerryController.shareTo(ctx, d.id, sheet.items) }
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FerryIconBox("shield", tint = c.accent)
            Column(Modifier.weight(1f)) {
                FerryText(d.name, 14.5.sp, c.text, weight = FontWeight.Medium, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                FerryText(
                    "已配对" + if (d.ip.isNotBlank()) " · ${d.ip}" else "",
                    12.sp, c.text2, maxLines = 1,
                )
            }
            FerryIcon("chevRight", size = 16.dp, tint = c.text3)
        }
    }
    Spacer(Modifier.height(6.dp))
    FerryButton("取消", onClick = { FerryController.closeSheet() }, block = true)
}

// ------------------------------------------------------------------------------------------- 设备名称

@Composable
private fun NameSheet(state: UiState) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(state.name) }
    var focused by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { focusRequester.requestFocus() }
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        FerryText("设备名称", 14.sp, c.text, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconCircleButton("x", onClick = { FerryController.closeSheet() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    FerryText("留空使用设备型号（Build.MODEL）。", 13.sp, c.text2, lineHeight = 21.sp, modifier = Modifier.padding(top = 4.dp))
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = text,
        onValueChange = { if (it.length <= 32 && !it.contains('\n')) text = it },
        singleLine = true,
        textStyle = TextStyle(fontSize = 15.sp, color = c.text),
        cursorBrush = SolidColor(c.accent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { FerryController.saveName(ctx, text) }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .height(46.dp)
            .clip(shape)
            .background(c.card)
            .border(1.5.dp, if (focused) c.accent else c.border, shape)
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused },
        decorationBox = { inner ->
            Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (text.isEmpty()) {
                    FerryText("例如：Pixel 9 Pro", 15.sp, c.text3)
                }
                inner()
            }
        },
    )
    Spacer(Modifier.height(20.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FerryButton("取消", onClick = { FerryController.closeSheet() }, modifier = Modifier.weight(1f), block = true)
        FerryButton("保存", onClick = { FerryController.saveName(ctx, text) }, modifier = Modifier.weight(1f), style = BtnStyle.Primary, block = true)
    }
}

// ------------------------------------------------------------------------------------------- 接收目录

@Composable
private fun InboxSheet(state: UiState, onRequestAllFiles: () -> Unit) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        FerryText("接收目录", 14.sp, c.text, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        IconCircleButton("x", onClick = { FerryController.closeSheet() }, tint = c.text2, iconSize = 18.dp, modifier = Modifier.size(32.dp))
    }
    if (!state.storageOk) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 10.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(c.warnSoft)
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FerryText(
                "未授予 MANAGE_EXTERNAL_STORAGE，公共目录不可写。",
                12.sp, c.warn, lineHeight = 17.sp, modifier = Modifier.weight(1f),
            )
            FerryButton("去授权", onClick = onRequestAllFiles, small = true)
        }
    }
    val root = FileOps.publicRoot()
    val appDir = FileOps.appInbox(ctx)
    val options = listOf(
        Triple(File(root, "Download/Ferry").absolutePath, "Download/Ferry（推荐）", "公共下载目录") to false,
        Triple(File(root, "Documents/Ferry").absolutePath, "Documents/Ferry", "公共文档目录") to false,
        Triple(appDir, "应用专属目录", "免所有文件访问权限，仅本应用可见") to true,
    )
    options.forEach { (opt, useApp) ->
        val (path, title, desc) = opt
        val on = state.inbox == path
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { FerryController.saveInbox(ctx, path, useApp) }
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CheckMark(on = on, radio = true, size = 22.dp)
            Column(Modifier.weight(1f)) {
                FerryText(title, 14.5.sp, c.text, weight = FontWeight.Medium)
                Spacer(Modifier.height(1.dp))
                FerryText(desc, 12.sp, c.text2)
            }
        }
    }
}