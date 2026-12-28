package com.ferry.transfer.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream

/**
 * 拍照画质预设：原图 + 3 档压缩（轻度 / 标准 / 重度）。
 * 压缩在原图写入 cache/camera 后进行：按 EXIF 方向纠正 -> 按长边缩放 -> JPEG 重编码。
 */
object PhotoCompressor {
    data class Preset(
        val key: String,
        val label: String,
        val maxSide: Int,
        val quality: Int,
        val desc: String,
    )

    val presets: List<Preset> = listOf(
        Preset("original", "原图", 0, 0, "不压缩，保留原始分辨率与画质"),
        Preset("light", "轻度压缩", 2560, 90, "长边 2560 px · JPEG 90"),
        Preset("standard", "标准压缩", 1920, 80, "长边 1920 px · JPEG 80"),
        Preset("heavy", "重度压缩", 1280, 65, "长边 1280 px · JPEG 65"),
    )

    fun presetOf(key: String?): Preset = presets.firstOrNull { it.key == key } ?: presets[0]

    fun labelOf(key: String?): String = presetOf(key).label

    /**
     * 按画质预设处理拍到的照片，返回待发送文件。
     * 原图直接返回 src；压缩失败时回退原图。压缩成功会删除原始临时文件。
     */
    fun process(ctx: Context, src: File, qualityKey: String?): File {
        val preset = presetOf(qualityKey)
        if (preset.key == "original" || preset.maxSide <= 0) return src
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(src.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return src

            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > preset.maxSide * 2) sample *= 2
            var bmp = BitmapFactory.decodeFile(
                src.absolutePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return src

            // EXIF 方向纠正
            val orientation = runCatching {
                ExifInterface(src.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            }
            if (!matrix.isIdentity) {
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                if (rotated !== bmp) {
                    bmp.recycle()
                    bmp = rotated
                }
            }

            // 长边缩放
            val side = maxOf(bmp.width, bmp.height)
            if (side > preset.maxSide) {
                val s = preset.maxSide.toFloat() / side
                val nw = (bmp.width * s).toInt().coerceAtLeast(1)
                val nh = (bmp.height * s).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true)
                if (scaled !== bmp) {
                    bmp.recycle()
                    bmp = scaled
                }
            }

            val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
            val out = File(dir, src.nameWithoutExtension + "_q${preset.quality}.jpg")
            FileOutputStream(out).use { fos ->
                if (!bmp.compress(Bitmap.CompressFormat.JPEG, preset.quality, fos)) return src
            }
            bmp.recycle()
            if (out.exists() && out.length() > 0L) {
                // 压缩成功：删除原始临时文件，只在私有缓存保留压缩副本
                runCatching { src.delete() }
                out
            } else {
                runCatching { out.delete() }
                src
            }
        }.getOrDefault(src)
    }
}