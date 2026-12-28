package com.ferry.transfer.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.data.UiState
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme

const val FERRY_REPO_URL = "https://github.com/w2018/rustyfiles-ferry-android"

/** 关于页：应用来源、作用与开源仓库入口。 */
@Composable
fun AboutScreen(state: UiState) {
    val c = FerryTheme.colors
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" }.getOrNull() ?: ""
    }
    // 顶部状态栏亮色/暗色由主题控制；子页仅负责内容
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .padding(top = 2.dp, bottom = 30.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconCircleButton(
                "chevLeft",
                onClick = { FerryController.setView("settings") },
                iconSize = 22.dp,
                modifier = Modifier.offset(x = (-8).dp),
            )
            FerryText("关于 Ferry", 15.sp, c.text2, weight = FontWeight.SemiBold)
        }

        // 标识
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier.size(68.dp).clip(RoundedCornerShape(20.dp)).background(c.accent),
                contentAlignment = Alignment.Center,
            ) {
                FerryIcon("send", size = 32.dp, tint = c.onAccent)
            }
            Spacer(Modifier.height(12.dp))
            FerryText("Ferry", 22.sp, c.text, weight = FontWeight.Bold, letterSpacing = (-0.22).sp)
            Spacer(Modifier.height(3.dp))
            FerryText(
                if (version.isNotBlank()) "版本 $version · 局域网文件互传" else "局域网文件互传",
                12.5.sp, c.text2,
            )
        }

        // 来源与作用
        FerryCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 16.dp)) {
            FerryText("来源", 13.sp, c.accent, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            FerryText(
                "取自 rustyfiles 的 Ferry 模块，Android 独立实现（Kotlin + Compose + Rust ferry-core）。",
                13.sp, c.text, lineHeight = 21.sp,
            )
            Spacer(Modifier.height(14.dp))
            FerryText("功能", 13.sp, c.accent, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            FerryText(
                "mDNS 发现 · TLS 点对点传输，与 rustyfiles 桌面端互通。",
                13.sp, c.text, lineHeight = 21.sp,
            )
            Spacer(Modifier.height(12.dp))
            AboutFeature("发送：图片 / 视频、拍照、文本、剪贴板、文件与目录。")
            AboutFeature("接收：受信任设备自动接收，接收目录可配置。")
            AboutFeature("历史：保留本地路径，可递归浏览并调用系统默认应用打开。")
        }

        // 开源地址
        SectionTitle("开源地址", modifier = Modifier.padding(top = 14.dp, bottom = 10.dp, start = 2.dp))
        FerryCard(padding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.segment),
                    contentAlignment = Alignment.Center,
                ) {
                    FerryIcon("github", size = 21.dp, tint = c.text)
                }
                Column(Modifier.weight(1f)) {
                    FerryText("GitHub 仓库", 14.5.sp, c.text, weight = FontWeight.Medium)
                    Spacer(Modifier.height(2.dp))
                    FerryText(FERRY_REPO_URL, 11.sp, c.text2, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FerryButton(
                    text = "在 GitHub 打开",
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(FERRY_REPO_URL))
                        val ok = runCatching { ctx.startActivity(intent) }.isSuccess
                        if (!ok) {
                            clipboard.setText(AnnotatedString(FERRY_REPO_URL))
                            FerryController.showToast("无法启动浏览器，已复制仓库链接")
                        }
                    },
                    style = BtnStyle.Primary,
                    leadingIcon = "github",
                    iconSize = 16.dp,
                    block = true,
                    modifier = Modifier.weight(1f),
                )
                FerryButton(
                    text = "复制链接",
                    onClick = {
                        clipboard.setText(AnnotatedString(FERRY_REPO_URL))
                        FerryController.showToast("已复制仓库链接")
                    },
                    leadingIcon = "copy",
                    iconSize = 14.dp,
                    block = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        FerryText(
            "开源许可 MIT License · 协议版本 rustyfiles-nearby / 1 · 本机 ID ${state.localId.ifBlank { "—" }}",
            11.5.sp, c.text3, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
}

@Composable
private fun AboutFeature(text: String) {
    val c = FerryTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 5.dp).size(6.dp).clip(RoundedCornerShape(3.dp)).background(c.accent))
        FerryText(text, 12.5.sp, c.text2, lineHeight = 19.sp, modifier = Modifier.weight(1f))
    }
}