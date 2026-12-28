package com.ferry.transfer.platform

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import com.ferry.transfer.core.PickedPath
import java.io.File
import java.util.Calendar
import java.util.Locale

/** 本机媒体库（图片 / 视频）读取、缩略图缓存，以及剪贴板文本落盘。 */
object MediaOps {
    data class MediaItem(
        val id: Long,
        val uri: Uri,
        val name: String,
        val mime: String,
        val size: Long,
        val dateMs: Long,
        val durationMs: Long,
        val path: String = "",
        val isVideo: Boolean,
    )

    /** 缩略图内存缓存（按条目计数，约 150 张 256px 缩略图）。 */
    private val thumbCache = LruCache<String, Bitmap>(150)

    fun queryAll(ctx: Context): List<MediaItem> {
        val out = ArrayList<MediaItem>(512)
        val resolver = ctx.contentResolver
        // 图片
        runCatching {
            val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val proj = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATE_MODIFIED,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATA,
            )
            resolver.query(base, proj, null, null, "${MediaStore.Images.Media.DATE_MODIFIED} DESC")?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val iDate = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val iMime = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val iData = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val name = c.getString(iName)?.takeIf { it.isNotBlank() } ?: "IMG_$id.jpg"
                    out.add(
                        MediaItem(
                            id = id,
                            uri = ContentUris.withAppendedId(base, id),
                            name = name,
                            mime = c.getString(iMime) ?: "image/*",
                            size = c.getLong(iSize),
                            dateMs = c.getLong(iDate).coerceAtLeast(0L) * 1000L,
                            durationMs = 0L,
                            path = c.getString(iData) ?: "",
                            isVideo = false,
                        )
                    )
                }
            }
        }
        // 视频
        runCatching {
            val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            val proj = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_MODIFIED,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATA,
            )
            resolver.query(base, proj, null, null, "${MediaStore.Video.Media.DATE_MODIFIED} DESC")?.use { c ->
                val iId = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val iName = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val iSize = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val iDate = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val iMime = c.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val iDur = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val iData = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATA)
                while (c.moveToNext()) {
                    val id = c.getLong(iId)
                    val name = c.getString(iName)?.takeIf { it.isNotBlank() } ?: "VID_$id.mp4"
                    out.add(
                        MediaItem(
                            id = id,
                            uri = ContentUris.withAppendedId(base, id),
                            name = name,
                            mime = c.getString(iMime) ?: "video/*",
                            size = c.getLong(iSize),
                            dateMs = c.getLong(iDate).coerceAtLeast(0L) * 1000L,
                            durationMs = c.getLong(iDur).coerceAtLeast(0L),
                            path = c.getString(iData) ?: "",
                            isVideo = true,
                        )
                    )
                }
            }
        }
        out.sortByDescending { it.dateMs }
        return out
    }

    fun loadThumb(ctx: Context, item: MediaItem, px: Int = 256): Bitmap? {
        val key = "${if (item.isVideo) "v" else "i"}:${item.id}"
        thumbCache.get(key)?.let { return it }
        val bmp = try {
            val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ctx.contentResolver.loadThumbnail(item.uri, Size(px, px), null)
            } else if (item.isVideo) {
                @Suppress("DEPRECATION")
                MediaStore.Video.Thumbnails.getThumbnail(ctx.contentResolver, item.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Thumbnails.getThumbnail(ctx.contentResolver, item.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
            }
            b
        } catch (_: Throwable) {
            null
        }
        if (bmp != null) {
            thumbCache.put(key, bmp)
            return bmp
        }
        // 未获得媒体权限但具备文件读取能力（如「所有文件访问」）时，直接从文件路径解码缩略图
        if (item.path.isNotBlank()) {
            val fb = decodeFileThumb(item.path, px)
            if (fb != null) {
                thumbCache.put(key, fb)
                return fb
            }
        }
        return null
    }

    private fun decodeFileThumb(path: String, px: Int): Bitmap? = runCatching {
        val f = File(path)
        if (!f.exists() || !f.canRead() || f.length() <= 0L) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val side = minOf(bounds.outWidth, bounds.outHeight)
        if (side <= 0) return@runCatching null
        var sample = 1
        while (side / sample > px * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(path, opts)
    }.getOrNull()

    fun decodeFile(uri: Uri, path: String, ctx: Context, maxPx: Int = 2048): Bitmap? = runCatching {
        if (path.isNotBlank()) {
            val f = File(path)
            if (f.exists() && f.canRead()) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val side = maxOf(bounds.outWidth, bounds.outHeight)
                var sample = 1
                while (side / sample > maxPx) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(path, opts)?.let { return@runCatching it }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = ImageDecoder.createSource(ctx.contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val side = maxOf(w, h)
                if (side > maxPx) {
                    val s = maxPx.toFloat() / side
                    decoder.setTargetSize((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1))
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            while (maxOf(opts.outWidth, opts.outHeight) / sample > maxPx) sample *= 2
            val opts2 = BitmapFactory.Options().apply { inSampleSize = sample }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts2) }
        }
    }.getOrNull()

    // ------------------------------------------------------------------ 剪贴板文本 → txt

    /**
     * 剪贴板文本保存为 txt（UTF-8，内容按原格式原样写入）。
     * 文件名 = 文本前 10 个字符（空白与非法文件名字符换成下划线）+ "_" + 当前时间 HHmmss + ".txt"。
     */
    fun saveClipboardText(ctx: Context, text: String): PickedPath? = saveTextFile(ctx, text, "outbox/clip", "clipboard")

    /** 手动输入的文本保存为 txt（UTF-8，内容按原格式原样写入），命名规则与剪贴板一致。 */
    fun saveComposedText(ctx: Context, text: String): PickedPath? = saveTextFile(ctx, text, "outbox/text", "text")

    private fun saveTextFile(ctx: Context, text: String, subDir: String, fallback: String): PickedPath? {
        return runCatching {
            val dir = File(ctx.cacheDir, subDir)
            dir.mkdirs()
            val now = Calendar.getInstance()
            var base = textFileBase(text, now, fallback)
            var target = File(dir, "$base.txt")
            var n = 2
            while (target.exists()) {
                target = File(dir, "${base}_$n.txt")
                n++
            }
            target.writeText(text, Charsets.UTF_8)
            PickedPath(target.absolutePath, target.name, target.length())
        }.getOrNull()
    }

    fun clipboardFileBase(text: String, now: Calendar): String = textFileBase(text, now, "clipboard")

    fun textFileBase(text: String, now: Calendar, fallback: String = "text"): String {
        val head = text.trimStart().take(10)
        val safe = buildString {
            for (ch in head) {
                val c = if (ch.isWhitespace() || ch in "/\\:*?\"<>|") '_' else ch
                if (c == '_' && (isEmpty() || last() == '_')) continue
                append(c)
            }
        }.trim('_').ifBlank { fallback }
        val hms = String.format(Locale.US, "%02d%02d%02d",
            now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), now.get(Calendar.SECOND))
        return "${safe}_$hms"
    }
}