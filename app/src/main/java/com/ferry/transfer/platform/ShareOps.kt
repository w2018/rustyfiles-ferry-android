package com.ferry.transfer.platform

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.ferry.transfer.core.PickedPath
import java.io.File
import java.util.Locale

/** 处理系统分享传入的 content:// 内容：复制到私有缓存目录，供 Ferry 核心按本地路径发送。 */
object ShareOps {
    /**
     * 把系统分享的 URI 列表复制到 cache/share/<stamp>/ 下，返回可用于发送的本地路径列表。
     * 单个 URI 读取失败不会中断其它项；全部失败返回空列表。
     */
    fun copyUris(ctx: Context, uris: List<Uri>): List<PickedPath> {
        if (uris.isEmpty()) return emptyList()
        val dir = File(ctx.cacheDir, "share/${System.currentTimeMillis()}").apply { mkdirs() }
        val out = ArrayList<PickedPath>(uris.size)
        val usedNames = HashSet<String>()
        uris.forEachIndexed { index, uri ->
            val copied = runCatching { copyOne(ctx, uri, dir, index, usedNames) }.getOrNull()
            if (copied != null) out.add(copied)
        }
        if (out.isEmpty()) runCatching { dir.deleteRecursively() }
        return out
    }

    private fun copyOne(ctx: Context, uri: Uri, dir: File, index: Int, usedNames: MutableSet<String>): PickedPath? {
        val name = resolveName(ctx, uri, index)
        var target = File(dir, name)
        var n = 2
        while (!usedNames.add(target.name)) {
            val base = name.substringBeforeLast('.', name)
            val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            target = File(dir, "${base}_$n$ext")
            n++
        }
        val input = ctx.contentResolver.openInputStream(uri) ?: return null
        input.use { ins ->
            target.outputStream().use { outs ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val r = ins.read(buf)
                    if (r < 0) break
                    outs.write(buf, 0, r)
                }
                outs.flush()
            }
        }
        if (!target.exists()) return null
        return PickedPath(target.absolutePath, target.name, target.length())
    }

    private fun resolveName(ctx: Context, uri: Uri, index: Int): String {
        var display: String? = null
        var size: Long = -1L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) display = c.getString(ni)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        val mime = runCatching { ctx.contentResolver.getType(uri) }.getOrNull() ?: ""
        var raw = display?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "share_${index + 1}"
        raw = sanitize(raw)
        if (raw.isEmpty()) raw = "share_${index + 1}"
        // 没有扩展名时按 MIME 补全，便于接收端识别类型
        if (!raw.contains('.') && mime.isNotBlank()) {
            val ext = runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) }.getOrNull()
            if (!ext.isNullOrBlank()) raw = "$raw.$ext"
        }
        return raw.take(180)
    }

    private fun sanitize(name: String): String {
        val cleaned = buildString {
            for (ch in name.trim()) {
                val c = if (ch in "/\\:*?\"<>|" || ch.code < 32) '_' else ch
                append(c)
            }
        }.trim('.', ' ')
        return cleaned
    }
}