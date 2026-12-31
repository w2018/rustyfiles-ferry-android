package com.ferry.transfer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.ferry.transfer.core.FerryController
import com.ferry.transfer.core.PickedPath
import com.ferry.transfer.ui.FerryRoot
import com.ferry.transfer.ui.theme.FerryTheme
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var pendingPeerId: String? = null
    private var pendingPhotoFile: File? = null
    private var pendingShareIntent: Intent? = null

    /** 无存储权限时的文件夹回退：系统目录选择器，复制到缓存后进入发送前确认。 */
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val peerId = pendingPeerId
        if (uri == null || peerId == null) return@registerForActivityResult
        lifecycleScope.launch {
            val copied = FerryController.copyTreeToCache(applicationContext, uri)
            if (copied == null) {
                FerryController.showToast("无法读取所选文件夹")
            } else {
                FerryController.requestSend(applicationContext, peerId, listOf(copied))
            }
        }
    }

    /** 拍照发送：系统相机把照片写入应用缓存里的临时文件，拍完进入发送前确认。 */
    private val cameraPicker = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val peerId = pendingPeerId
        val file = pendingPhotoFile
        pendingPhotoFile = null
        if (!ok || file == null || peerId == null) return@registerForActivityResult
        if (!file.exists() || file.length() <= 0L) {
            FerryController.showToast("没有拍到照片")
            return@registerForActivityResult
        }
        val quality = FerryController.state.value.photoQuality
        lifecycleScope.launch {
            // 按「拍照画质」设置压缩；原图直传，压缩失败回退原图
            val out = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.ferry.transfer.platform.PhotoCompressor.process(applicationContext, file, quality)
            }
            FerryController.requestSend(
                applicationContext,
                peerId,
                listOf(PickedPath(out.absolutePath, out.name, out.length())),
            )
        }
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val legacyStoragePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { legacyStoragePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
        }

        setContent {
            FerryTheme {
                val dark = isSystemInDarkTheme()
                val view = LocalView.current
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !dark
                    controller.isAppearanceLightNavigationBars = !dark
                }
                FerryRoot(
                    onPickCamera = { peerId -> launchCamera(peerId) },
                    onPickFolder = { peerId ->
                        pendingPeerId = peerId
                        runCatching { folderPicker.launch(null) }
                    },
                    onRequestAllFiles = { openAllFilesAccess() },
                )
            }
        }
        if (isShareIntent(intent)) pendingShareIntent = intent
    }

    override fun onStop() {
        super.onStop()
        FerryController.onAppBackground(this)
    }

    override fun onResume() {
        super.onResume()
        FerryController.onAppForeground(this)
        val share = pendingShareIntent
        if (share != null) {
            pendingShareIntent = null
            dispatchShare(share)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (isShareIntent(intent)) {
            pendingShareIntent = intent
            val share = pendingShareIntent
            pendingShareIntent = null
            if (share != null) dispatchShare(share)
        }
    }

    private fun isShareIntent(i: Intent?): Boolean {
        val a = i?.action ?: return false
        return a == Intent.ACTION_SEND || a == Intent.ACTION_SEND_MULTIPLE
    }

    /** 解析系统分享的文本 / 单文件 / 多文件（含混合类型），交给 Controller 复制到缓存并弹出已配对设备面板。 */
    private fun dispatchShare(intent: Intent) {
        val uris = extractShareUris(intent)
        val text = if (uris.isEmpty()) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() else null
        FerryController.handleSystemShare(applicationContext, uris, text)
    }

    private fun extractShareUris(intent: Intent): List<Uri> {
        val out = ArrayList<Uri>()
        val raw = intent.extras?.get(Intent.EXTRA_STREAM)
        when (raw) {
            is Uri -> out.add(raw)
            is String -> runCatching { Uri.parse(raw) }.getOrNull()?.let { out.add(it) }
            is Iterable<*> -> raw.forEach { item ->
                when (item) {
                    is Uri -> out.add(item)
                    is String -> runCatching { Uri.parse(item) }.getOrNull()?.let { out.add(it) }
                }
            }
            is Array<*> -> raw.forEach { item ->
                when (item) {
                    is Uri -> out.add(item)
                    is String -> runCatching { Uri.parse(item) }.getOrNull()?.let { out.add(it) }
                }
            }
        }
        if (out.isEmpty()) {
            val clip = intent.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) {
                    clip.getItemAt(i).uri?.let { out.add(it) }
                }
            }
        }
        return out.distinct()
    }

    private fun launchCamera(peerId: String) {
        pendingPeerId = peerId
        try {
            val dir = File(cacheDir, "camera").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(dir, "IMG_$stamp.jpg")
            val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            pendingPhotoFile = file
            cameraPicker.launch(uri)
        } catch (_: Throwable) {
            pendingPhotoFile = null
            FerryController.showToast("未找到可用的相机应用")
        }
    }

    private fun openAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val direct = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
            try {
                startActivity(direct)
            } catch (_: Throwable) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Throwable) {
                }
            }
        }
    }
}