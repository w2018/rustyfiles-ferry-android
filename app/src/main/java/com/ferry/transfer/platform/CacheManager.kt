package com.ferry.transfer.platform

import android.content.Context
import com.ferry.transfer.data.CacheStatsUi
import java.io.File

/**
 * 应用私有缓存目录（context.cacheDir）统计与清理。
 * 剪贴板/文本转出的 TXT、拍照产生的照片、发送前复制的媒体副本都临时存放在这里：
 * 不写入系统相册或公共目录，应用卸载后随私有目录一并清除。
 */
object CacheManager {
    private fun dirs(ctx: Context) = File(ctx.cacheDir, "outbox")

    fun stats(ctx: Context): CacheStatsUi {
        val cache = ctx.cacheDir
        if (cache == null || !cache.isDirectory) return CacheStatsUi()
        var totalBytes = 0L
        var totalFiles = 0
        var textFiles = 0
        var textBytes = 0L
        var clipFiles = 0
        var clipBytes = 0L
        var mediaFiles = 0
        var mediaBytes = 0L
        var cameraFiles = 0
        var cameraBytes = 0L
        var otherFiles = 0
        var otherBytes = 0L

        fun walk(dir: File, onFile: (File) -> Unit, depth: Int = 0) {
            if (depth > 16) return
            val children = try {
                dir.listFiles()
            } catch (_: Throwable) {
                null
            } ?: return
            for (c in children) {
                if (c.isDirectory) walk(c, onFile, depth + 1) else onFile(c)
            }
        }

        val outbox = dirs(ctx)
        val clipDir = File(outbox, "clip")
        val textDir = File(outbox, "text")
        val cameraDir = File(ctx.cacheDir, "camera")

        // 剪贴板 TXT
        if (clipDir.isDirectory) walk(clipDir, { f ->
            val len = runCatching { f.length() }.getOrDefault(0L)
            clipFiles++; clipBytes += len; totalFiles++; totalBytes += len
        })
        // 手动输入的文本 TXT
        if (textDir.isDirectory) walk(textDir, { f ->
            val len = runCatching { f.length() }.getOrDefault(0L)
            textFiles++; textBytes += len; totalFiles++; totalBytes += len
        })
        // 拍照照片
        if (cameraDir.isDirectory) walk(cameraDir, { f ->
            val len = runCatching { f.length() }.getOrDefault(0L)
            cameraFiles++; cameraBytes += len; totalFiles++; totalBytes += len
        })
        // 媒体选择器 / 文件发送前复制的临时副本（outbox 下除 clip、text 之外的内容）
        if (outbox.isDirectory) {
            val children = runCatching { outbox.listFiles() }.getOrNull() ?: emptyArray()
            for (c in children) {
                if (c.name == "clip" || c.name == "text") continue
                if (c.isDirectory) walk(c, { f ->
                    val len = runCatching { f.length() }.getOrDefault(0L)
                    mediaFiles++; mediaBytes += len; totalFiles++; totalBytes += len
                }) else {
                    val len = runCatching { c.length() }.getOrDefault(0L)
                    mediaFiles++; mediaBytes += len; totalFiles++; totalBytes += len
                }
            }
        }
        // cacheDir 下其余文件/目录（不含 outbox 与 camera）
        runCatching {
            cache.listFiles()?.forEach { c ->
                if (c.name == "outbox" || c.name == "camera") return@forEach
                if (c.isDirectory) walk(c, { f ->
                    val len = runCatching { f.length() }.getOrDefault(0L)
                    otherFiles++; otherBytes += len; totalFiles++; totalBytes += len
                }) else {
                    val len = runCatching { c.length() }.getOrDefault(0L)
                    otherFiles++; otherBytes += len; totalFiles++; totalBytes += len
                }
            }
        }
        return CacheStatsUi(
            totalFiles = totalFiles,
            totalBytes = totalBytes,
            textFiles = textFiles,
            textBytes = textBytes,
            clipFiles = clipFiles,
            clipBytes = clipBytes,
            mediaFiles = mediaFiles,
            mediaBytes = mediaBytes,
            cameraFiles = cameraFiles,
            cameraBytes = cameraBytes,
            otherFiles = otherFiles,
            otherBytes = otherBytes,
        )
    }

    /** 删除应用私有缓存目录下的全部内容（保留目录本身），返回（删除文件数, 释放字节数）。 */
    fun clear(ctx: Context): Pair<Int, Long> {
        val cache = ctx.cacheDir ?: return 0 to 0L
        var files = 0
        var bytes = 0L
        fun walk(dir: File, depth: Int = 0) {
            if (depth > 16) return
            val children = try {
                dir.listFiles()
            } catch (_: Throwable) {
                null
            } ?: return
            for (c in children) {
                if (c.isDirectory) {
                    walk(c, depth + 1)
                    runCatching { c.delete() }
                } else {
                    val len = runCatching { c.length() }.getOrDefault(0L)
                    if (runCatching { c.delete() }.getOrDefault(false)) {
                        files++
                        bytes += len
                    }
                }
            }
        }
        walk(cache)
        return files to bytes
    }
}