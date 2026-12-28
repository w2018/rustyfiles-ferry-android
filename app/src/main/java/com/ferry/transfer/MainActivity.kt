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
    }

    override fun onResume() {
        super.onResume()
        FerryController.onAppForeground(this)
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