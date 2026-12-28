package com.ferry.transfer.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.os.Environment
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.core.PickedPath
import com.ferry.transfer.data.PickerMode
import com.ferry.transfer.data.UiState
import com.ferry.transfer.platform.FileOpener
import com.ferry.transfer.platform.FileOps
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 文件类型分类：用于列表图标与预览方式选择。 */
private enum class FileKind { Dir, Image, Video, Audio, Text, Other }

private fun kindOf(e: FileOps.FsEntry): FileKind {
    if (e.dir) return FileKind.Dir
    val mime = FileOpener.mimeOf(e.name) ?: ""
    val ext = e.name.substringAfterLast('.', "").lowercase(Locale.US)
    return when {
        mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic") -> FileKind.Image
        mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "flv") -> FileKind.Video
        mime.startsWith("audio/") || ext in setOf("mp3", "flac", "wav", "aac", "ogg", "m4a", "amr") -> FileKind.Audio
        mime.startsWith("text/") || ext in setOf("txt", "md", "json", "xml", "csv", "log", "ini", "conf", "yaml", "yml", "html", "css", "js", "kt", "java", "py", "sh", "properties") -> FileKind.Text
        else -> FileKind.Other
    }
}

private fun iconOf(kind: FileKind): String = when (kind) {
    FileKind.Dir -> "folder"
    FileKind.Image -> "image"
    FileKind.Video -> "video"
    FileKind.Audio -> "play"
    FileKind.Text -> "file"
    FileKind.Other -> "file"
}

private fun iconTint(kind: FileKind): Long = when (kind) {
    FileKind.Image -> 0xFF2E8B57
    FileKind.Video -> 0xFF4A6FD4
    FileKind.Audio -> 0xFFB06A2C
    FileKind.Text -> 0xFF6E6E6E
    else -> 0xFF6E6E6E
}

/**
 * 发送文件 / 文件夹统一选择器（全屏页面）：
 * - 列表同时展示文件夹与文件；文件夹点击整行进入下级，文件点击整行打开轻量化格式预览；
 * - 左侧勾选框多选文件，文件夹也可勾选整个发送；可跨目录累计已选内容；
 * - 右上角 X 与系统返回键均可关闭选择器，列表滚动不会误触发关闭。
 */
@Composable
fun FilePickerScreen(
    peerId: String,
    state: UiState,
    onDismiss: () -> Unit,
) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val peerName = (state.peers.firstOrNull { it.id == peerId } ?: state.trusted.firstOrNull { it.id == peerId })?.name ?: "设备"
    val root = remember { FileOps.publicRoot() }
    var curDir by remember {
        mutableStateOf(
            FerryController.savedPickerDir(PickerMode.ALL).ifBlank {
                val dl = File(root, Environment.DIRECTORY_DOWNLOADS)
                val hasEntries = dl.isDirectory && runCatching {
                    dl.listFiles()?.any { !it.name.startsWith(".") } == true
                }.getOrDefault(false)
                if (hasEntries) dl.absolutePath else root
            }
        )
    }
    LaunchedEffect(curDir) { FerryController.rememberPickerDir(PickerMode.ALL, curDir) }

    val selectedFiles = remember { mutableStateMapOf<String, PickedPath>() }
    val selectedFolders = remember { mutableStateMapOf<String, PickedPath>() }
    val folderStats = remember { mutableStateMapOf<String, Pair<Int, Long>>() }
    var preview by remember { mutableStateOf<FileOps.FsEntry?>(null) }

    val entries by produceState(initialValue = emptyList<FileOps.FsEntry>(), curDir) {
        value = withContext(Dispatchers.IO) { FileOps.listDir(curDir) }
    }

    // 计算已选文件夹内的文件数与大小
    LaunchedEffect(selectedFolders.keys.toList()) {
        val missing = selectedFolders.keys.filter { !folderStats.containsKey(it) }
        if (missing.isNotEmpty()) {
            val computed = withContext(Dispatchers.IO) {
                missing.associateWith { FileOps.dirStats(it) }
            }
            computed.forEach { (path, stats) -> folderStats[path] = stats }
        }
        folderStats.keys.retainAll(selectedFolders.keys)
    }

    fun toggleFile(e: FileOps.FsEntry) {
        if (selectedFiles.containsKey(e.path)) selectedFiles.remove(e.path)
        else selectedFiles[e.path] = PickedPath(e.path, e.name, e.size)
    }

    fun toggleFolder(e: FileOps.FsEntry) {
        if (selectedFolders.containsKey(e.path)) {
            selectedFolders.remove(e.path)
            folderStats.remove(e.path)
        } else {
            selectedFolders[e.path] = PickedPath(e.path, e.name, 0L)
        }
    }

    val selectedCount = selectedFiles.size + selectedFolders.size
    val totalSize = selectedFiles.values.sumOf { it.size } + selectedFolders.keys.sumOf { folderStats[it]?.second ?: 0L }

    BackHandler(enabled = preview == null) { onDismiss() }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // 顶栏：返回键/左上返回与右上角 X 均可关闭选择器
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconCircleButton("chevLeft", onClick = onDismiss, iconSize = 22.dp)
                Column(Modifier.weight(1f)) {
                    FerryText("发送文件 / 文件夹", 17.sp, c.text, weight = FontWeight.Bold)
                    FerryText("到 $peerName · 已选 $selectedCount 项", 12.sp, c.text2, maxLines = 1)
                }
                IconCircleButton("x", onClick = onDismiss, iconSize = 21.dp)
            }

            // 路径导航
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 6.dp),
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

            // 当前目录整目录选择
            if (curDir != root && curDir.length > root.length) {
                val curName = File(curDir).name
                val curEntry = FileOps.FsEntry(curName, curDir, true, 0L, 0L)
                val on = selectedFolders.containsKey(curDir)
                PickerListRow(
                    entry = curEntry,
                    detail = "当前目录（整目录发送）",
                    checked = on,
                    onToggleCheck = { toggleFolder(curEntry) },
                    onOpen = { toggleFolder(curEntry) },
                    trailingChevron = false,
                )
            }

            if (entries.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FerryIcon("folder", size = 34.dp, tint = c.text3)
                        Spacer(Modifier.height(10.dp))
                        FerryText("目录为空", 14.sp, c.text2, weight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        FerryText("点击左上角返回上一级目录", 12.sp, c.text3, textAlign = TextAlign.Center)
                    }
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp)) {
                    items(entries, key = { it.path }) { e ->
                        val kind = kindOf(e)
                        val checked = if (e.dir) selectedFolders.containsKey(e.path) else selectedFiles.containsKey(e.path)
                        PickerListRow(
                            entry = e,
                            detail = if (e.dir) "文件夹" else "${fmtBytes(e.size)} · ${mimeLabel(e.name)}",
                            checked = checked,
                            onToggleCheck = { if (e.dir) toggleFolder(e) else toggleFile(e) },
                            onOpen = {
                                if (e.dir) curDir = e.path else preview = e
                            },
                            trailingChevron = e.dir,
                        )
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }

            // 底部发送栏
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 8.dp, bottom = 8.dp),
            ) {
                FerryButton(
                    text = if (selectedCount == 0) "请选择文件或文件夹" else "发送 $selectedCount 项 · ${fmtBytes(totalSize)}",
                    onClick = {
                        val list = ArrayList<PickedPath>(selectedCount)
                        list.addAll(selectedFiles.values)
                        selectedFolders.forEach { (path, _) ->
                            val name = File(path).name.ifBlank { "文件夹" }
                            val stats = folderStats[path]
                            if (stats != null) list.add(PickedPath(path, "$name（文件夹）", stats.second))
                        }
                        if (list.isNotEmpty()) {
                            FerryController.requestSend(ctx.applicationContext, peerId, list)
                            onDismiss()
                        }
                    },
                    block = true,
                    style = BtnStyle.Primary,
                    enabled = selectedCount > 0,
                )
            }
        }

        preview?.let { e ->
            FilePreviewDialog(
                entry = e,
                selected = selectedFiles.containsKey(e.path),
                onToggleSelect = {
                    toggleFile(e)
                    preview = null
                },
                onDismiss = { preview = null },
            )
        }
    }
}

private fun mimeLabel(name: String): String {
    val mime = FileOpener.mimeOf(name) ?: return "文件"
    return mime.substringAfter('/').uppercase(Locale.US).let { if (it.length > 8) it.take(8) else it }
}

@Composable
private fun PickerListRow(
    entry: FileOps.FsEntry,
    detail: String,
    checked: Boolean,
    onToggleCheck: () -> Unit,
    onOpen: () -> Unit,
    trailingChevron: Boolean,
) {
    val c = FerryTheme.colors
    val kind = kindOf(entry)
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(shape)
            .background(if (checked) c.accentSoft.copy(alpha = 0.55f) else Color.Transparent),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.clickable(onClick = onToggleCheck).padding(start = 8.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            CheckMark(on = checked, size = 22.dp)
        }
        Row(
            modifier = Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 10.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            FileThumb(entry, kind)
            Column(Modifier.weight(1f)) {
                FerryText(entry.name, 14.5.sp, c.text, weight = FontWeight.Medium, maxLines = 1)
                Spacer(Modifier.height(1.dp))
                FerryText(detail, 12.sp, c.text2, maxLines = 1)
            }
            if (trailingChevron) {
                Row(
                    modifier = Modifier.padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    FerryText("进入", 12.sp, c.text3)
                    FerryIcon("chevRight", size = 14.dp, tint = c.text3)
                }
            }
        }
    }
}

/** 列表左侧：图片 / 视频显示缩略图，其它类型显示已知类型图标。 */
@Composable
private fun FileThumb(entry: FileOps.FsEntry, kind: FileKind) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(8.dp)
    val box = Modifier.size(42.dp).clip(shape).background(c.card).border(1.dp, c.border, shape)
    val bmp by produceState<ImageBitmap?>(null, entry.path, kind) {
        if (kind == FileKind.Image || kind == FileKind.Video) {
            value = withContext(Dispatchers.IO) {
                val b = runCatching {
                    if (kind == FileKind.Image) decodeSampled(entry.path, 144, 144) else videoFrame(entry.path, 144, 144)
                }.getOrNull()
                b?.asImageBitmap()
            }
        }
    }
    if ((kind == FileKind.Image || kind == FileKind.Video) && bmp != null) {
        Image(
            bitmap = bmp!!,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = box,
        )
    } else {
        Box(box, contentAlignment = Alignment.Center) {
            FerryIcon(iconOf(kind), size = 19.dp, tint = if (kind == FileKind.Dir) c.accent else Color(0xFF000000 or iconTint(kind)))
        }
    }
}

private fun decodeSampled(path: String, reqW: Int, reqH: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, opts)
    if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
    var sample = 1
    while (opts.outWidth / (sample * 2) >= reqW && opts.outHeight / (sample * 2) >= reqH) sample *= 2
    val o = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(path, o)
}

private fun videoFrame(path: String, reqW: Int, reqH: Int): Bitmap? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(path)
        val frame = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val w = frame.width.coerceAtLeast(1)
        val h = frame.height.coerceAtLeast(1)
        val scale = maxOf(reqW.toFloat() / w, reqH.toFloat() / h)
        val outW = (w * scale).toInt().coerceAtLeast(1)
        val outH = (h * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(frame, outW, outH, true)
        if (scaled !== frame) frame.recycle()
        scaled
    } catch (_: Throwable) {
        null
    } finally {
        runCatching { r.release() }
    }
}

/** 轻量化格式预览弹窗：图片、视频、音频、文本、其它文件各自的预览，并可直接勾选 / 取消选择。 */
@Composable
private fun FilePreviewDialog(
    entry: FileOps.FsEntry,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onDismiss: () -> Unit,
) {
    val c = FerryTheme.colors
    val kind = kindOf(entry)
    val shape = RoundedCornerShape(20.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(c.sheet)
                .border(1.dp, c.border, shape)
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    FerryText(entry.name, 15.sp, c.text, weight = FontWeight.Bold, maxLines = 1)
                    FerryText("${fmtBytes(entry.size)} · ${mimeLabel(entry.name)}", 12.sp, c.text2, maxLines = 1)
                }
                IconCircleButton("x", onClick = onDismiss, iconSize = 18.dp, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(12.dp))
            when (kind) {
                FileKind.Image -> ImagePreview(entry.path)
                FileKind.Video -> VideoPreview(entry.path)
                FileKind.Audio -> AudioPreview(entry.path, entry.name)
                FileKind.Text -> TextPreview(entry.path)
                else -> OtherPreview(entry, kind)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FerryButton("关闭", onClick = onDismiss, block = true, modifier = Modifier.weight(1f))
                FerryButton(
                    if (selected) "取消选择" else "选择此文件",
                    onClick = onToggleSelect,
                    block = true,
                    style = if (selected) BtnStyle.Normal else BtnStyle.Primary,
                    leadingIcon = if (selected) null else "check",
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ImagePreview(path: String) {
    val c = FerryTheme.colors
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching { decodeSampled(path, 1080, 1080)?.asImageBitmap() }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(shape).background(c.card),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b == null) {
            CircularProgressIndicator(color = c.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
        } else {
            Image(bitmap = b, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun VideoPreview(path: String) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    setVideoPath(path)
                    val mc = MediaController(ctx)
                    mc.setAnchorView(this)
                    setMediaController(mc)
                    setOnPreparedListener {
                        it.isLooping = false
                    }
                    setOnCompletionListener { mc.show(0) }
                    start()
                }
            },
            update = { vv ->
                if (!vv.isPlaying && vv.duration > 0 && vv.currentPosition == 0) {
                    vv.start()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    Spacer(Modifier.height(4.dp))
    FerryText("点击画面显示播放控制条", 11.sp, c.text3)
}

@Composable
private fun AudioPreview(path: String, name: String) {
    val c = FerryTheme.colors
    var player by remember(path) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(path) { mutableStateOf(false) }
    var failed by remember(path) { mutableStateOf(false) }
    var duration by remember(path) { mutableStateOf(0) }
    DisposableEffect(path) {
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setDataSource(path)
            mp.setOnPreparedListener {
                duration = it.duration
                it.start()
                playing = true
            }
            mp.setOnCompletionListener { playing = false }
            mp.setOnErrorListener { _, _, _ ->
                failed = true
                playing = false
                true
            }
            mp.prepareAsync()
        } catch (_: Throwable) {
            failed = true
        }
        onDispose {
            runCatching { mp.stop() }
            runCatching { mp.release() }
            player = null
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).background(c.card).border(1.dp, c.border, shape).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FerryIcon("play", size = 30.dp, tint = c.accent)
        Spacer(Modifier.height(8.dp))
        FerryText(name, 13.sp, c.text, weight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        FerryText(
            when {
                failed -> "无法播放该音频"
                duration > 0 -> fmtDuration(duration.toLong())
                else -> "准备播放…"
            },
            12.sp, c.text2,
        )
        Spacer(Modifier.height(10.dp))
        FerryButton(
            if (playing) "暂停" else "播放",
            onClick = {
                val mp = player ?: return@FerryButton
                try {
                    if (mp.isPlaying) {
                        mp.pause()
                        playing = false
                    } else {
                        mp.start()
                        playing = true
                    }
                } catch (_: Throwable) {
                    failed = true
                }
            },
            small = true,
            enabled = !failed,
        )
    }
}

@Composable
private fun TextPreview(path: String) {
    val c = FerryTheme.colors
    val text by produceState<String?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                File(path).bufferedReader(Charsets.UTF_8).use { r ->
                    val buf = CharArray(8192)
                    val n = r.read(buf).coerceAtLeast(0)
                    String(buf, 0, n)
                }
            }.getOrNull()
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 340.dp).clip(shape).background(c.card).border(1.dp, c.border, shape),
    ) {
        val t = text
        if (t == null) {
            Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(color = c.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
            }
        } else {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
                FerryText(
                    t.ifEmpty { "（空文本）" },
                    size = 12.5.sp,
                    color = c.text,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 19.sp,
                )
                if (t.length >= 8192) {
                    Spacer(Modifier.height(6.dp))
                    FerryText("仅预览前 8192 字符", 11.sp, c.text3)
                }
            }
        }
    }
}

@Composable
private fun OtherPreview(entry: FileOps.FsEntry, kind: FileKind) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(12.dp)
    val fmt = remember(entry.mtime) {
        if (entry.mtime <= 0) "—" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(entry.mtime))
    }
    Column(
        modifier = Modifier.fillMaxWidth().clip(shape).background(c.card).border(1.dp, c.border, shape).padding(vertical = 22.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FerryIcon(iconOf(kind), size = 38.dp, tint = c.text2)
        Spacer(Modifier.height(10.dp))
        FerryText("该类型无内置预览", 13.sp, c.text2, weight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        FerryText("大小 ${fmtBytes(entry.size)} · 修改时间 $fmt", 12.sp, c.text3, textAlign = TextAlign.Center)
    }
}