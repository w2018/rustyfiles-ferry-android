package com.ferry.transfer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.ui.theme.FerryIcon
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.delay

@Composable
fun FerryRoot(
    onPickCamera: (String) -> Unit,
    onPickFolder: (String) -> Unit,
    onRequestAllFiles: () -> Unit,
) {
    val c = FerryTheme.colors
    val state by FerryController.state.collectAsStateWithLifecycle()
    // 图片 / 视频使用应用内可预览的媒体选择器；文件与文件夹合并为应用内浏览器；拍照走系统相机
    var mediaPickerPeer by remember { mutableStateOf<String?>(null) }
    var filePickerPeer by remember { mutableStateOf<String?>(null) }
    val pick = remember(onPickCamera, onPickFolder) {
        PickLauncher(
            pickMedia = { peerId ->
                FerryController.closeSheet()
                mediaPickerPeer = peerId
            },
            pickCamera = onPickCamera,
            pickFileFolder = { peerId ->
                FerryController.closeSheet()
                filePickerPeer = peerId
            },
            pickFolder = onPickFolder,
        )
    }

    // Toast
    var toastMsg by remember { mutableStateOf<String?>(null) }
    var lastToast by remember { mutableStateOf("") }
    var toastSeq by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        FerryController.toasts.collect { msg ->
            lastToast = msg
            toastSeq++
            toastMsg = msg
        }
    }
    LaunchedEffect(toastSeq) {
        if (toastMsg != null) {
            delay(2200)
            toastMsg = null
        }
    }

    // 顶部悬浮通知
    var headsUp by remember { mutableStateOf<Pair<String, String>?>(null) }
    var lastHeadsUp by remember { mutableStateOf("" to "") }
    var headsUpSeq by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        FerryController.headsUp.collect { item ->
            lastHeadsUp = item
            headsUpSeq++
            headsUp = item
        }
    }
    LaunchedEffect(headsUpSeq) {
        if (headsUp != null) {
            delay(3800)
            headsUp = null
        }
    }

    BackHandler(
        enabled = (state.view == "settings" || state.view == "history" || state.view == "about") && state.pairing == null && state.activeOffer == null && state.sheet == null,
    ) {
        FerryController.setView(if (state.view == "about") "settings" else "home")
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        // 非纯色背景：SVG 路径动效层（渐变底 + 有机色块 + 流动虚线 + 数据包）
        if (state.bgAnim) {
            FerryAnimatedBackground(Modifier.matchParentSize())
        }
        AnimatedContent(
            targetState = state.view,
            transitionSpec = {
                val fromDepth = viewDepth(initialState)
                val toDepth = viewDepth(targetState)
                if (toDepth >= fromDepth) {
                    (slideInHorizontally(tween(300)) { it / 5 } + fadeIn(tween(240))) togetherWith
                        (slideOutHorizontally(tween(260)) { -it / 7 } + fadeOut(tween(170)))
                } else {
                    (slideInHorizontally(tween(300)) { -it / 5 } + fadeIn(tween(240))) togetherWith
                        (slideOutHorizontally(tween(260)) { it / 7 } + fadeOut(tween(170)))
                }
            },
            label = "ferry_view",
            modifier = Modifier.fillMaxSize(),
        ) { view ->
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                when (view) {
                    "settings" -> SettingsScreen(state, pick)
                    "history" -> HistoryScreen(state)
                    "about" -> AboutScreen(state)
                    else -> HomeScreen(state, pick)
                }
            }
        }

        // Heads-up 卡片（与原型 .heads-up 一致）
        AnimatedVisibility(
            visible = headsUp != null,
            enter = slideInVertically(tween(340)) { -it } + fadeIn(tween(250)),
            exit = slideOutVertically(tween(300)) { -it } + fadeOut(tween(220)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 6.dp, start = 10.dp, end = 10.dp),
        ) {
            HeadsUpCard(lastHeadsUp.first, lastHeadsUp.second)
        }

        // Toast（与原型 .toast 一致）
        AnimatedVisibility(
            visible = toastMsg != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 34.dp, start = 24.dp, end = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(c.toastBg)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                FerryText(lastToast, 13.sp, c.toastText, weight = FontWeight.Medium, maxLines = 1)
            }
        }

        FerrySheetHost(state = state, pick = pick, onRequestAllFiles = onRequestAllFiles)
        val mp = mediaPickerPeer
        if (mp != null) {
            key(mp) {
                MediaPickerScreen(
                    peerId = mp,
                    state = state,
                    onDismiss = { mediaPickerPeer = null },
                )
            }
        }
        val fp = filePickerPeer
        if (fp != null) {
            key(fp) {
                FilePickerScreen(
                    peerId = fp,
                    state = state,
                    onDismiss = { filePickerPeer = null },
                )
            }
        }
        state.historyDelete?.let { d -> DeleteHistoryDialog(d) }
        state.confirm?.let { c2 -> ConfirmDialog(c2) }
        state.pendingSend?.let { p -> SendConfirmDialog(p) }
        state.textPrompt?.let { t -> TextComposeDialog(t) }
        state.historyFiles?.let { h -> HistoryFilesDialog(h) }
        val sp = state.speedDialogPeer
        if (sp != null) {
            val p = state.peers.firstOrNull { it.id == sp } ?: state.trusted.firstOrNull { it.id == sp }
            SpeedTestDialog(
                peerId = sp,
                peerName = p?.name ?: FerryController.displayName(sp),
                measuring = state.measuring == sp,
                result = state.speeds[sp],
            )
        }
    }
}

private fun viewDepth(view: String): Int = when (view) {
    "history" -> 1
    "settings" -> 1
    "about" -> 2
    else -> 0
}

@Composable
private fun HeadsUpCard(title: String, text: String) {
    val c = FerryTheme.colors
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(14.dp, shape)
            .clip(shape)
            .background(if (c.dark) c.sheet.copy(alpha = 0.96f) else c.sheet.copy(alpha = 0.94f))
            .border(1.dp, c.border, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(c.accent),
            contentAlignment = Alignment.Center,
        ) {
            FerryIcon("send", size = 15.dp, tint = c.onAccent)
        }
        Column(Modifier.weight(1f)) {
            FerryText("Ferry", 11.sp, c.text2, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(1.dp))
            FerryText(title, 13.5.sp, c.text, weight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.height(1.dp))
            FerryText(text, 12.sp, c.text2, lineHeight = 17.sp, maxLines = 2)
        }
        FerryText("现在", 11.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
    }
}