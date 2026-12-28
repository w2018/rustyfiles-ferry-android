package com.ferry.transfer.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.platform.MediaOps
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private sealed interface PickerRow {
    data class Header(val label: String, val items: List<MediaOps.MediaItem>) : PickerRow
    data class Grid(val items: List<MediaOps.MediaItem>) : PickerRow
}

private fun mediaPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 33) {
        arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    } else {
        arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

private fun hasMediaPermission(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT >= 33) {
        // 注意：不能把 READ_MEDIA_VISUAL_USER_SELECTED 单独算作已授权，它在 Android 14+ 默认就是 granted，
        // 只看它会导致永远不弹「照片和视频访问权限」申请、缩略图全部读取失败。
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
    }
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return true
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
}

private fun dayLabel(ms: Long): String {
    if (ms <= 0) return "未知日期"
    val t = Calendar.getInstance().apply { timeInMillis = ms }
    val now = Calendar.getInstance()
    val sameYear = t.get(Calendar.YEAR) == now.get(Calendar.YEAR)
    if (sameYear && t.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) return "今天"
    val y = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (y.get(Calendar.YEAR) == t.get(Calendar.YEAR) && y.get(Calendar.DAY_OF_YEAR) == t.get(Calendar.DAY_OF_YEAR)) return "昨天"
    val sdf = SimpleDateFormat(if (sameYear) "M月d日 EEE" else "yyyy年M月d日 EEE", Locale.CHINA)
    return sdf.format(Date(ms))
}

private fun dayKey(ms: Long): Int {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
}

fun fmtDuration(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/**
 * 应用内媒体选择器：图片 / 视频，按日期倒序分组、缩略图预览、视频播放，
 * 不限数量多选，并支持按日期「全选本日」与顶部「全选」快速批量选择。
 */
@Composable
fun MediaPickerScreen(
    peerId: String,
    state: com.ferry.transfer.data.UiState,
    onDismiss: () -> Unit,
) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val peerName = (state.peers.firstOrNull { it.id == peerId } ?: state.trusted.firstOrNull { it.id == peerId })?.name ?: "设备"
    val scope = rememberCoroutineScope()

    var granted by remember { mutableStateOf(hasMediaPermission(ctx)) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        granted = hasMediaPermission(ctx) ||
            (Build.VERSION.SDK_INT >= 34 && res["android.permission.READ_MEDIA_VISUAL_USER_SELECTED"] == true)
    }
    LaunchedEffect(Unit) {
        if (!granted) runCatching { permLauncher.launch(mediaPermissions()) }
    }

    var loading by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<MediaOps.MediaItem>>(emptyList()) }
    LaunchedEffect(granted) {
        if (granted) {
            loading = true
            items = withContext(Dispatchers.IO) { runCatching { MediaOps.queryAll(ctx.applicationContext) }.getOrDefault(emptyList()) }
            loading = false
        } else {
            loading = false
        }
    }

    val selected = remember { mutableStateMapOf<Long, MediaOps.MediaItem>() }
    var previewId by remember { mutableStateOf<Long?>(null) }
    var preparing by remember { mutableStateOf(false) }
    var prepDone by remember { mutableStateOf(0) }

    val rows: List<PickerRow> = remember(items) {
        val groups = LinkedHashMap<Int, MutableList<MediaOps.MediaItem>>()
        for (it in items) groups.getOrPut(dayKey(it.dateMs)) { mutableListOf() }.add(it)
        buildList {
            for ((_, list) in groups) {
                add(PickerRow.Header(dayLabel(list.first().dateMs), list))
                list.chunked(3).forEach { add(PickerRow.Grid(it)) }
            }
        }
    }
    val allSelected = items.isNotEmpty() && selected.size == items.size
    val totalSize = selected.values.sumOf { it.size }

    fun doSend() {
        val list = items.filter { selected.containsKey(it.id) }
        if (list.isEmpty() || preparing) return
        preparing = true
        prepDone = 0
        scope.launch {
            val copied = ArrayList<com.ferry.transfer.core.PickedPath>()
            withContext(Dispatchers.IO) {
                for (it in list) {
                    val dir = java.io.File(ctx.cacheDir, "outbox/${System.currentTimeMillis()}/${it.id}")
                    val p = com.ferry.transfer.platform.FileOps.copyUriToCache(ctx.applicationContext, it.uri, dir)
                        ?: com.ferry.transfer.platform.FileOps.copyFileToCache(it.path, dir)
                    if (p != null) copied.add(p)
                    prepDone += 1
                }
            }
            preparing = false
            if (copied.isEmpty()) {
                FerryController.showToast("无法读取所选文件")
            } else {
                if (copied.size < list.size) FerryController.showToast("有 ${list.size - copied.size} 项无法读取，已跳过")
                FerryController.requestSend(ctx.applicationContext, peerId, copied)
                onDismiss()
            }
        }
    }

    BackHandler(enabled = previewId == null) { onDismiss() }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // 顶栏
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconCircleButton("chevLeft", onClick = onDismiss, iconSize = 22.dp)
                Column(Modifier.weight(1f)) {
                    FerryText("发送图片 / 视频", 17.sp, c.text, weight = FontWeight.Bold)
                    FerryText("按日期倒序 · 到 $peerName", 12.sp, c.text2, maxLines = 1)
                }
                if (items.isNotEmpty()) {
                    val pillShape = RoundedCornerShape(999.dp)
                    Row(
                        modifier = Modifier
                            .clip(pillShape)
                            .background(if (allSelected) c.accentSoft else c.card)
                            .border(1.dp, c.border, pillShape)
                            .clickable {
                                if (allSelected) selected.clear()
                                else items.forEach { selected[it.id] = it }
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        FerryIcon(if (allSelected) "check" else "maximize", size = 13.dp, tint = if (allSelected) c.accent else c.text2)
                        FerryText(if (allSelected) "取消全选" else "全选", 12.5.sp, if (allSelected) c.accent else c.text, weight = FontWeight.SemiBold)
                    }
                }
            }

            when {
                !granted -> PermissionDenied(onGrant = { runCatching { permLauncher.launch(mediaPermissions()) } }, modifier = Modifier.weight(1f))
                loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = c.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                }
                items.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        FerryIcon("image", size = 34.dp, tint = c.text3)
                        Spacer(Modifier.height(10.dp))
                        FerryText("没有找到图片或视频", 14.sp, c.text2, weight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        FerryText("本机相册里暂时没有可发送的媒体文件", 12.sp, c.text3, textAlign = TextAlign.Center)
                    }
                }
                else -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(rows, key = { r ->
                        when (r) {
                            is PickerRow.Header -> "h:${r.label}:${r.items.firstOrNull()?.id ?: 0}"
                            is PickerRow.Grid -> "g:${r.items.first().id}"
                        }
                    }) { r ->
                        when (r) {
                            is PickerRow.Header -> {
                                val allDay = r.items.all { selected.containsKey(it.id) }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 14.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FerryText(r.label, 14.5.sp, c.text, weight = FontWeight.Bold)
                                    Spacer(Modifier.width(8.dp))
                                    FerryText("${r.items.size} 项", 12.sp, c.text3)
                                    Spacer(Modifier.weight(1f))
                                    val pillShape = RoundedCornerShape(999.dp)
                                    Row(
                                        modifier = Modifier
                                            .clip(pillShape)
                                            .background(if (allDay) c.accentSoft else c.card)
                                            .border(1.dp, c.border, pillShape)
                                            .clickable {
                                                if (allDay) r.items.forEach { selected.remove(it.id) }
                                                else r.items.forEach { selected[it.id] = it }
                                            }
                                            .padding(horizontal = 9.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        CheckMark(on = allDay, size = 15.dp)
                                        FerryText(if (allDay) "取消本日" else "全选本日", 12.sp, if (allDay) c.accent else c.text, weight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            is PickerRow.Grid -> {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    for (i in 0 until 3) {
                                        val it = r.items.getOrNull(i)
                                        if (it == null) {
                                            Spacer(Modifier.weight(1f).aspectRatio(1f))
                                        } else {
                                            MediaCell(
                                                item = it,
                                                selected = selected.containsKey(it.id),
                                                modifier = Modifier.weight(1f).aspectRatio(1f),
                                                onToggle = {
                                                    if (selected.containsKey(it.id)) selected.remove(it.id) else selected[it.id] = it
                                                },
                                                onPreview = { previewId = it.id },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(10.dp)) }
                }
            }

            // 底部汇总与发送
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(c.sheet)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    FerryText(
                        if (selected.isEmpty()) "未选择文件" else "已选 ${selected.size} 项",
                        14.sp, c.text, weight = FontWeight.SemiBold, maxLines = 1,
                    )
                    FerryText(
                        if (selected.isEmpty()) "点选缩略图，右下角图标可预览"
                        else fmtBytes(totalSize),
                        11.5.sp, c.text2, maxLines = 1,
                    )
                }
                FerryButton(
                    text = if (selected.isEmpty()) "发送" else "发送 ${selected.size} 项",
                    onClick = { doSend() },
                    style = BtnStyle.Primary,
                    enabled = selected.isNotEmpty() && !preparing,
                )
            }
        }

        // 预览 / 播放浮层
        val pv = previewId?.let { id -> items.firstOrNull { it.id == id } }
        if (pv != null) {
            PreviewMediaDialog(
                item = pv,
                selected = selected.containsKey(pv.id),
                onToggleSelect = { if (selected.containsKey(pv.id)) selected.remove(pv.id) else selected[pv.id] = pv },
                onDismiss = { previewId = null },
            )
        }

        // 准备发送遮罩（复制到缓存中）
        if (preparing) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color(0x8C000000)).clickable(onClick = {}),
                contentAlignment = Alignment.Center,
            ) {
                val shape = RoundedCornerShape(18.dp)
                Column(
                    modifier = Modifier
                        .padding(horizontal = 48.dp)
                        .clip(shape)
                        .background(c.sheet)
                        .border(1.dp, c.border, shape)
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CircularProgressIndicator(color = c.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.height(12.dp))
                    FerryText("正在准备 $prepDone / ${selected.size}", 14.sp, c.text, weight = FontWeight.Medium)
                    Spacer(Modifier.height(3.dp))
                    FerryText("复制到应用缓存", 11.5.sp, c.text2, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun PermissionDenied(onGrant: () -> Unit, modifier: Modifier = Modifier) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    Box(modifier.fillMaxWidth().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            FerryIcon("image", size = 34.dp, tint = c.text3)
            Spacer(Modifier.height(10.dp))
            FerryText("需要访问本机相册", 15.sp, c.text, weight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            FerryText("读取相册中的图片与视频用于发送。", 12.5.sp, c.text2, textAlign = TextAlign.Center, lineHeight = 19.sp)
            Spacer(Modifier.height(16.dp))
            FerryButton("允许访问", onClick = onGrant, style = BtnStyle.Primary)
            Spacer(Modifier.height(10.dp))
            FerryButton(
                "去系统设置开启",
                onClick = {
                    runCatching {
                        ctx.startActivity(
                            android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${ctx.packageName}"),
                            )
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun MediaCell(
    item: MediaOps.MediaItem,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
    onPreview: () -> Unit,
) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val shape = RoundedCornerShape(10.dp)
    val bmp by produceState<ImageBitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) { runCatching { MediaOps.loadThumb(ctx.applicationContext, item, 300) }.getOrNull()?.asImageBitmap() }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(c.card)
            .border(if (selected) 2.dp else 1.dp, if (selected) c.accent else c.border, shape)
            .clickable(onClick = onToggle),
    ) {
        val b = bmp
        if (b != null) {
            Image(bitmap = b, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                FerryIcon(if (item.isVideo) "video" else "image", size = 26.dp, tint = c.text3)
            }
        }
        // 左上角选中标记
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(5.dp)
                .size(23.dp)
                .clip(CircleShape)
                .background(if (selected) c.accent else Color(0x99000000)),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                FerryIcon("check", size = 14.dp, tint = c.onAccent)
            } else {
                Box(Modifier.size(17.dp).clip(CircleShape).border(1.5.dp, Color.White, CircleShape))
            }
        }
        // 视频：时长角标
        if (item.isVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xB3000000))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                FerryIcon("play", size = 10.dp, tint = Color.White)
                FerryText(fmtDuration(item.durationMs), 10.sp, Color.White, weight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        // 右下角预览 / 播放按钮
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color(0x99000000))
                .clickable(onClick = onPreview),
            contentAlignment = Alignment.Center,
        ) {
            FerryIcon("maximize", size = 13.dp, tint = Color.White)
        }
    }
}

@Composable
private fun PreviewMediaDialog(
    item: MediaOps.MediaItem,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (item.isVideo) VideoPreview(item.uri, item.path, Modifier.fillMaxSize())
            else ZoomableImagePreview(item.uri, item.path, Modifier.fillMaxSize())

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Color(0x80000000))
                    .statusBarsPadding()
                    .padding(start = 6.dp, end = 14.dp, top = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconCircleButton("x", onClick = onDismiss, tint = Color.White, iconSize = 21.dp)
                Column(Modifier.weight(1f)) {
                    FerryText(item.name, 13.sp, Color.White, weight = FontWeight.Medium, maxLines = 1)
                    FerryText(
                        fmtBytes(item.size) + if (item.isVideo) " · ${fmtDuration(item.durationMs)}" else "",
                        11.sp, Color(0xFFB9B9B9), maxLines = 1,
                    )
                }
            }

            FerryButton(
                text = if (selected) "取消选择" else "选择并发送",
                onClick = onToggleSelect,
                style = if (selected) BtnStyle.DangerSoft else BtnStyle.Primary,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 22.dp, start = 24.dp, end = 24.dp),
            )
        }
    }
}

@Composable
private fun VideoPreview(uri: Uri, path: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    AndroidView(
        modifier = modifier,
        factory = { c ->
            VideoView(c).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                val mc = MediaController(c)
                mc.setAnchorView(this)
                setMediaController(mc)
                setOnPreparedListener { mp ->
                    mp.isLooping = false
                    start()
                }
                val source = if (path.isNotBlank() && java.io.File(path).canRead()) path else uri.toString()
                if (source.startsWith("/")) setVideoPath(source) else setVideoURI(uri)
                tag = source
            }
        },
        update = { vv ->
            val source = if (path.isNotBlank() && java.io.File(path).canRead()) path else uri.toString()
            if (vv.tag != source) {
                vv.tag = source
                if (source.startsWith("/")) vv.setVideoPath(source) else vv.setVideoURI(uri)
            }
        },
    )
}

@Composable
private fun ZoomableImagePreview(uri: Uri, path: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<ImageBitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) { MediaOps.decodeFile(uri, path, ctx.applicationContext)?.asImageBitmap() }
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        val ns = (scale * zoom).coerceIn(1f, 6f)
        scale = ns
        offset = if (ns > 1f) Offset(offset.x + pan.x, offset.y + pan.y) else Offset.Zero
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .transformable(transform)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        } else {
            CircularProgressIndicator(color = Color.White, strokeWidth = 2.5.dp, modifier = Modifier.size(30.dp))
        }
    }
}