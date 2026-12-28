package com.ferry.transfer.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.data.SheetState
import com.ferry.transfer.data.UiState
import com.ferry.transfer.platform.FileOps
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.delay
import kotlin.math.max

private val CARD_Click_Desc = "mDNS 发现 · TLS 点对点加密直连 · 无服务器"

@Composable
private fun SmallSelectButton(text: String, onClick: () -> Unit) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(shape)
            .background(c.segOn)
            .border(1.dp, c.border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        FerryText(text, 12.5.sp, c.text, weight = FontWeight.Medium, maxLines = 1)
        FerryIcon("chevDown", size = 14.dp, tint = c.text)
    }
}

@Composable
fun SettingsScreen(state: UiState, pick: PickLauncher) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val dim = !state.serviceOn
    val guard: () -> Boolean = {
        if (!state.serviceOn) {
            FerryController.showToast("请先开启 Ferry")
            false
        } else true
    }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.visibility) {
        while (state.visibility == "everyone") {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { FerryController.refreshCacheStats(ctx) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var batteryIgnored by remember { mutableStateOf(isIgnoringBattery(ctx)) }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) batteryIgnored = isIgnoringBattery(ctx)
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp)
            .padding(top = 2.dp, bottom = 30.dp),
    ) {
        // 子页顶栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconCircleButton(
                "chevLeft",
                onClick = { FerryController.setView("home") },
                iconSize = 22.dp,
                modifier = Modifier.offset(x = (-8).dp),
            )
            FerryText("Ferry", 15.sp, c.text2, weight = FontWeight.SemiBold)
        }

        // 通用设置分组：使用 Ferry / 可见性 / 设备名称 / 接收目录 / 自动接收 / 背景动效
        SectionTitle("通用", modifier = Modifier.padding(bottom = 10.dp).padding(horizontal = 2.dp))

        // 1. 使用 Ferry
        FerryCard {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FerryIconBox("send")
                Column(Modifier.weight(1f)) {
                    FerryText("使用 Ferry", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText(CARD_Click_Desc, 12.5.sp, c.text2, lineHeight = 19.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText("传输端口 ${state.port} · 本机 IP ${state.ip.ifBlank { "未连接" }}", 11.5.sp, c.text3, lineHeight = 17.sp)
                }
                FerrySwitch(checked = state.serviceOn, onCheckedChange = { FerryController.setEnabled(ctx, it) })
            }
        }

        // 2. 谁可以看到此手机
        FerryCard(
            dim = dim,
            onClick = {
                if (guard()) FerryController.openSettingsSheet(SheetState.VisibilityPicker)
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FerryIconBox("eye")
                Column(Modifier.weight(1f)) {
                    FerryText("可见性", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                }
                SmallSelectButton(visSettingsLabel(state.visibility)) {
                    if (guard()) FerryController.openSettingsSheet(SheetState.VisibilityPicker)
                }
            }
            Spacer(Modifier.height(12.dp))
            Column {
                val sub = buildAnnotatedString {
                    append(visShortLabel(state.visibility))
                    if (state.visibility == "everyone" && state.serviceOn) {
                        append(" · 剩余 ")
                        withStyle(SpanStyle(color = c.accent, fontWeight = FontWeight.Bold)) {
                            append(fmtCountdown(max(0L, state.everyoneUntil - now)))
                        }
                    }
                }
                Text(sub, color = c.text, fontSize = 12.5.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(4.dp))
                FerryText(
                    "「所有人」为 10 分钟临时广播，到期降级为仅受信任设备。",
                    12.5.sp, c.text2, lineHeight = 19.sp,
                )
            }
        }

        // 3. 设备名称
        FerryCard(
            dim = dim,
            onClick = { if (guard()) FerryController.openSettingsSheet(SheetState.NameEdit) },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FerryIconBox("pencil")
                Column(Modifier.weight(1f)) {
                    FerryText("设备名称", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText(state.name, 12.5.sp, c.text2, lineHeight = 19.sp)
                }
                FerryButton(
                    "更改…",
                    onClick = { if (guard()) FerryController.openSettingsSheet(SheetState.NameEdit) },
                    small = true,
                )
            }
        }

        // 4. 接收的文件
        FerryCard(
            dim = dim,
            onClick = { if (guard()) FerryController.openSettingsSheet(SheetState.InboxPicker) },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FerryIconBox("folderDown")
                Column(Modifier.weight(1f)) {
                    FerryText("接收目录", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText(state.inbox.ifBlank { FileOps.defaultInbox() }, 11.5.sp, c.text2, lineHeight = 17.sp)
                    if (state.inboxDegraded) {
                        Spacer(Modifier.height(3.dp))
                        FerryText("未授予 MANAGE_EXTERNAL_STORAGE，使用应用专属目录", 11.5.sp, c.warn, lineHeight = 16.sp)
                    }
                }
                FerryButton(
                    "更改…",
                    onClick = { if (guard()) FerryController.openSettingsSheet(SheetState.InboxPicker) },
                    small = true,
                )
            }
        }

        // 5. 无需询问
        FerryCard(dim = dim) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FerryIconBox("shield")
                Column(Modifier.weight(1f)) {
                    FerryText(
                        "已配对设备自动接收",
                        15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp,
                    )
                    Spacer(Modifier.height(3.dp))
                    FerryText(
                        "关闭后全部 Offer 需手动确认。",
                        12.5.sp, c.text2, lineHeight = 19.sp,
                    )
                }
                FerrySwitch(
                    checked = state.autoAccept,
                    onCheckedChange = { on ->
                        if (guard()) FerryController.setAutoAccept(ctx, on)
                    },
                )
            }
        }

        // 6. 拍照画质
        FerryCard(
            dim = dim,
            onClick = { if (guard()) FerryController.openSettingsSheet(SheetState.PhotoQuality) },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FerryIconBox("camera")
                Column(Modifier.weight(1f)) {
                    FerryText("拍照画质", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText(
                        "${com.ferry.transfer.platform.PhotoCompressor.labelOf(state.photoQuality)} · " +
                            com.ferry.transfer.platform.PhotoCompressor.presetOf(state.photoQuality).desc,
                        12.5.sp, c.text2, lineHeight = 19.sp,
                    )
                }
                SmallSelectButton(com.ferry.transfer.platform.PhotoCompressor.labelOf(state.photoQuality)) {
                    if (guard()) FerryController.openSettingsSheet(SheetState.PhotoQuality)
                }
            }
        }

        // 7. 背景动效（属于「通用」分组）
        FerryCard(dim = dim) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FerryIconBox("image")
                Column(Modifier.weight(1f)) {
                    FerryText("背景动效", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText("涟漪与粒子动画；关闭后为纯色背景。", 12.5.sp, c.text2, lineHeight = 19.sp)
                }
                FerrySwitch(
                    checked = state.bgAnim,
                    onCheckedChange = { on -> FerryController.setBgAnim(ctx, on) },
                )
            }
        }

        // 受信任的设备
        SectionTitle("受信任的设备", modifier = Modifier.padding(top = 20.dp, bottom = 10.dp).padding(horizontal = 2.dp))
        if (state.trusted.isNotEmpty()) {
            state.trusted.forEach { d ->
                FerryCard(dim = dim) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FerryIconBox("shield", tint = c.accent)
                        Column(Modifier.weight(1f)) {
                            FerryText(d.name, 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                            Spacer(Modifier.height(3.dp))
                            FerryText(
                                "已配对" + if (d.ip.isNotBlank()) " · ${d.ip}" else "",
                                12.5.sp, c.text2, lineHeight = 19.sp,
                            )
                        }
                        FerryButton("忘记", onClick = { if (guard()) FerryController.requestForget(d.id) }, small = true)
                    }
                }
            }
        } else {
            FerryCard(dim = dim) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FerryIconBox("link")
                    Column(Modifier.weight(1f)) {
                        FerryText("暂无受信任设备", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                        Spacer(Modifier.height(3.dp))
                        FerryText(
                            "在设备菜单中选择「配对此设备」完成配对。",
                            12.5.sp, c.text2, lineHeight = 19.sp,
                        )
                    }
                }
            }
        }

        // 缓存
        SectionTitle("缓存", modifier = Modifier.padding(top = 20.dp, bottom = 10.dp).padding(horizontal = 2.dp))
        FerryCard {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FerryIconBox("folderDown")
                Column(Modifier.weight(1f)) {
                    FerryText("应用私有缓存", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText(
                        "${fmtBytes(state.cache.totalBytes)} · ${state.cache.totalFiles} 项",
                        12.5.sp, c.text2, lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(3.dp))
                    FerryText(
                        "剪贴板/文本 ${state.cache.clipFiles + state.cache.textFiles} 项 · 拍照 ${state.cache.cameraFiles} 项 · 发送副本 ${state.cache.mediaFiles} 项（${fmtBytes(state.cache.mediaBytes)}）",
                        11.5.sp, c.text3, lineHeight = 17.sp,
                    )
                    Spacer(Modifier.height(4.dp))
                    FerryText(
                        "仅存于私有目录 cache/，不进入相册与公共目录，卸载后清除。",
                        11.5.sp, c.text3, lineHeight = 17.sp,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FerryButton(
                    "刷新统计",
                    onClick = { FerryController.refreshCacheStats(ctx) },
                    modifier = Modifier.weight(1f),
                    block = true,
                )
                FerryButton(
                    "清理缓存",
                    onClick = { FerryController.requestClearCache() },
                    modifier = Modifier.weight(1f),
                    style = BtnStyle.DangerSoft,
                    block = true,
                    enabled = state.cache.totalFiles > 0,
                )
            }
        }

        // 其它：电池优化白名单入口 / 开机自启
        SectionTitle("其它", modifier = Modifier.padding(top = 20.dp, bottom = 10.dp).padding(horizontal = 2.dp))
        FerryCard(onClick = { openBatteryWhitelist(ctx) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FerryIconBox("power", tint = if (batteryIgnored) c.accent else c.text2)
                Column(Modifier.weight(1f)) {
                    FerryText("忽略电池优化", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText(
                        if (batteryIgnored) "已加入电池白名单，允许后台常驻" else "未加入白名单 · 点击前往系统设置",
                        12.5.sp,
                        if (batteryIgnored) c.accent else c.text2,
                        lineHeight = 19.sp,
                    )
                }
                FerryIcon("chevRight", size = 18.dp, tint = c.text3)
            }
        }
        FerryCard {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FerryIconBox("refresh")
                Column(Modifier.weight(1f)) {
                    FerryText("开机自启", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText("系统开机后自动恢复 Ferry 后台服务。", 12.5.sp, c.text2, lineHeight = 19.sp)
                }
                FerrySwitch(
                    checked = state.bootStart,
                    onCheckedChange = { on -> FerryController.setBootStart(ctx, on) },
                )
            }
        }

        // 关于
        SectionTitle("关于", modifier = Modifier.padding(top = 20.dp, bottom = 10.dp).padding(horizontal = 2.dp))
        FerryCard(onClick = { FerryController.setView("about") }) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FerryIconBox("info")
                Column(Modifier.weight(1f)) {
                    FerryText("关于 Ferry", 15.sp, c.text, weight = FontWeight.Medium, lineHeight = 20.sp)
                    Spacer(Modifier.height(3.dp))
                    FerryText("版本与协议信息 · GitHub 仓库", 12.5.sp, c.text2, lineHeight = 19.sp)
                }
                FerryIcon("chevRight", size = 18.dp, tint = c.text3)
            }
        }
        FerryCard {
            val copy: (String, String) -> Unit = { text, msg ->
                clipboard.setText(AnnotatedString(text))
                FerryController.showToast(msg)
            }
            AboutRow(
                k = "本机 ID",
                v = state.localId.ifBlank { "—" },
                onCopy = if (state.localId.isNotBlank()) ({ copy(state.localId, "已复制到剪贴板") }) else null,
            )
            HorizontalDivider(color = c.border, thickness = 1.dp)
            AboutRow(
                k = "证书指纹",
                v = state.fingerprint.ifBlank { "—" },
                onCopy = if (state.fingerprint.isNotBlank()) ({ copy(state.fingerprint, "已复制证书指纹") }) else null,
            )
            HorizontalDivider(color = c.border, thickness = 1.dp)
            AboutRow(k = "协议版本", v = "rustyfiles-nearby / 1", onCopy = null)
        }
    }
}

private fun isIgnoringBattery(ctx: Context): Boolean {
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
    return runCatching { pm.isIgnoringBatteryOptimizations(ctx.packageName) }.getOrDefault(false)
}

private fun openBatteryWhitelist(ctx: Context) {
    val app = ctx.applicationContext
    val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val ignored = runCatching { pm?.isIgnoringBatteryOptimizations(app.packageName) == true }.getOrDefault(false)
    if (!ignored) {
        try {
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            return
        } catch (_: Throwable) {
        }
    }
    try {
        ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Throwable) {
        FerryController.showToast("无法打开系统电池优化设置")
    }
}

@Composable
private fun AboutRow(k: String, v: String, onCopy: (() -> Unit)?) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FerryText(k, 12.sp, c.text2, modifier = Modifier.width(62.dp), maxLines = 1)
        FerryText(
            v,
            12.5.sp, c.text,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (onCopy != null) {
            FerryButton("复制", onClick = onCopy, small = true, leadingIcon = "copy", iconSize = 13.dp)
        }
    }
}