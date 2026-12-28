package com.ferry.transfer.platform

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/** 用系统默认应用打开本地文件；没有默认应用时弹出系统的「选择打开方式」选择器。 */
object FileOpener {
    private val mimeByExt: Map<String, String> = mapOf(
        // 图片
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif",
        "webp" to "image/webp", "bmp" to "image/bmp", "heic" to "image/heic", "heif" to "image/heif",
        // 视频
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mkv" to "video/x-matroska", "webm" to "video/webm",
        "3gp" to "video/3gpp", "mov" to "video/quicktime", "avi" to "video/x-msvideo", "ts" to "video/mp2t",
        "flv" to "video/x-flv",
        // 音频
        "mp3" to "audio/mpeg", "wav" to "audio/wav", "flac" to "audio/flac", "aac" to "audio/aac",
        "ogg" to "audio/ogg", "m4a" to "audio/mp4", "amr" to "audio/amr",
        // 文本
        "txt" to "text/plain", "log" to "text/plain", "md" to "text/markdown", "json" to "application/json",
        "xml" to "text/xml", "csv" to "text/csv", "ini" to "text/plain", "yaml" to "text/plain",
        "yml" to "text/plain", "html" to "text/html", "htm" to "text/html",
        // 文档
        "pdf" to "application/pdf",
        "doc" to "application/msword",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xls" to "application/vnd.ms-excel",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "ppt" to "application/vnd.ms-powerpoint",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        // 压缩包
        "zip" to "application/zip", "rar" to "application/vnd.rar", "7z" to "application/x-7z-compressed",
    )

    fun mimeOf(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isEmpty()) return null
        return mimeByExt[ext]
    }

    fun isSupported(name: String): Boolean = mimeOf(name) != null

    fun isMedia(name: String): Boolean {
        val mime = mimeOf(name) ?: return false
        return mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("audio/")
    }

    /**
     * 打开文件：有默认应用时直接用默认应用查看；未设置默认应用时弹出系统选择器让用户选择。
     * 成功发起时返回 null，否则返回可直接展示给用户的提示文案。
     */
    fun open(ctx: Context, path: String): String? {
        val file = File(path)
        if (!file.isFile || !file.exists()) return "文件已不存在"
        val mime = mimeOf(file.name) ?: return "暂不支持打开此类型的文件"
        val uri: Uri = try {
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        } catch (_: Throwable) {
            return "无法读取该文件"
        }
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pm = ctx.packageManager
        val resolved = runCatching { pm.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY) }.getOrNull()
        if (resolved == null) {
            return if (isMedia(file.name)) "未找到可以播放或查看该媒体的应用" else "未找到可以打开该文件的应用"
        }
        val cls = resolved.activityInfo?.name.orEmpty()
        val noDefault = resolved.activityInfo?.packageName == "android" ||
            cls.contains("ResolverActivity") || cls.contains("ChooserActivity")
        val launch = if (noDefault) {
            Intent.createChooser(view, "未设置默认应用，请选择打开方式")
        } else {
            view
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(launch)
            null
        } catch (_: Throwable) {
            "没有可以打开该文件的应用"
        }
    }
}