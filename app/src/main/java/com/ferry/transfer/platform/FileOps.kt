package com.ferry.transfer.platform

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.ferry.transfer.core.PickedPath
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale

object FileOps {
    data class FsEntry(
        val name: String,
        val path: String,
        val dir: Boolean,
        val size: Long,
        val mtime: Long,
    )

    fun listDir(path: String): List<FsEntry> {
        val dir = File(path)
        val files = try {
            dir.listFiles()
        } catch (_: SecurityException) {
            null
        } ?: return emptyList()
        return files
            .filter { !it.name.startsWith(".") }
            .map {
                FsEntry(
                    name = it.name,
                    path = it.absolutePath,
                    dir = it.isDirectory,
                    size = if (it.isDirectory) 0L else it.length(),
                    mtime = it.lastModified(),
                )
            }
            .sortedWith(compareByDescending<FsEntry> { it.dir }.thenBy { it.name.lowercase() })
    }

    /** 递归统计文件夹内的文件数与总字节数。 */
    fun dirStats(path: String): Pair<Int, Long> {
        var count = 0
        var total = 0L
        fun walk(f: File, depth: Int) {
            if (depth > 24) return
            val children = try {
                f.listFiles()
            } catch (_: SecurityException) {
                null
            } ?: return
            for (c in children) {
                if (c.name.startsWith(".")) continue
                if (c.isDirectory) {
                    walk(c, depth + 1)
                } else {
                    count++
                    total += c.length()
                }
            }
        }
        val root = File(path)
        if (root.isDirectory) walk(root, 0) else if (root.isFile) {
            count = 1
            total = root.length()
        }
        return count to total
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        val gb = 1024.0 * 1024.0 * 1024.0
        val mb = 1024.0 * 1024.0
        val kb = 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb * 100 -> String.format(Locale.US, "%.0f MB", bytes / mb)
            bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
            else -> "$bytes B"
        }
    }

    fun formatSpeed(bps: Long): String {
        if (bps <= 0) return "0 MB/s"
        val mb = bps / 1_000_000.0
        return if (mb >= 100) String.format(Locale.US, "%.0f MB/s", mb) else String.format(Locale.US, "%.1f MB/s", mb)
    }

    fun publicRoot(): String = Environment.getExternalStorageDirectory().absolutePath

    /** 本机在局域网中的 IPv4 地址（优先 Wi-Fi / 以太网接口）；没有可用地址时返回空串。 */
    fun lanIp(): String {
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return ""
            var fallback = ""
            for (nif in Collections.list(ifaces)) {
                if (!nif.isUp || nif.isLoopback) continue
                val name = nif.name.lowercase(Locale.US)
                val preferred = name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("en") || name.startsWith("ap") || name.startsWith("sw")
                for (addr in Collections.list(nif.inetAddresses)) {
                    if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                    val ip = addr.hostAddress ?: continue
                    if (!addr.isSiteLocalAddress) continue
                    if (preferred) return ip
                    if (fallback.isEmpty()) fallback = ip
                }
            }
            fallback
        } catch (_: Throwable) {
            ""
        }
    }

    fun defaultInbox(): String =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Ferry").absolutePath

    fun appInbox(ctx: Context): String =
        File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir, "Ferry").absolutePath

    fun isPublicPath(path: String): Boolean =
        path.startsWith(Environment.getExternalStorageDirectory().absolutePath)

    fun storagePermissionGranted(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

    /** 配置目录是否因缺少「所有文件访问」权限而退回到应用专属目录。 */
    fun inboxDegraded(ctx: Context, configured: String, effective: String): Boolean {
        if (!configured.isBlank() && configured != effective) return true
        return configured.isBlank() && effective != defaultInbox()
    }

    fun resolveInbox(ctx: Context, configured: String): String {
        val want = if (configured.isBlank()) defaultInbox() else configured
        if (isPublicPath(want) && !storagePermissionGranted()) return appInbox(ctx)
        return want
    }

    // ------------------------------------------------------------------ SAF 回退：复制到应用缓存

    fun copyUriToCache(ctx: Context, uri: Uri, dir: File): PickedPath? {
        val resolver = ctx.contentResolver
        var name = "file_${System.currentTimeMillis()}"
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) name = n
                }
            }
        } catch (_: Throwable) {
        }
        name = name.replace('/', '_')
        dir.mkdirs()
        val out = File(dir, name)
        val ok = try {
            resolver.openInputStream(uri)?.use { input -> out.outputStream().use { input.copyTo(it) } }
            out.exists()
        } catch (_: Throwable) {
            false
        }
        if (!ok) return null
        return PickedPath(out.absolutePath, name, out.length())
    }

    /** 直接把本机文件复制到缓存（内容 URI 无权限读取时的回退路径）。 */
    fun copyFileToCache(srcPath: String, dir: File): PickedPath? {
        val src = File(srcPath)
        if (!src.isFile || !src.canRead()) return null
        dir.mkdirs()
        val name = src.name.replace('/', '_')
        val out = File(dir, name)
        val ok = try {
            src.inputStream().use { input -> out.outputStream().use { input.copyTo(it) } }
            out.exists() && out.length() == src.length()
        } catch (_: Throwable) {
            false
        }
        if (!ok) return null
        return PickedPath(out.absolutePath, name, out.length())
    }

    fun copyTreeToCache(ctx: Context, treeUri: Uri, destParent: File): PickedPath? {
        val resolver = ctx.contentResolver
        return try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
            var rootName = "文件夹"
            resolver.query(rootDocUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) rootName = n.replace('/', '_')
                }
            }
            val outDir = File(destParent, rootName)
            outDir.mkdirs()
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            fun walk(docId: String, target: File, depth: Int) {
                if (depth > 24) return
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                try {
                    resolver.query(childrenUri, projection, null, null, null)?.use { c ->
                        while (c.moveToNext()) {
                            val id = c.getString(0) ?: continue
                            val name = (c.getString(1) ?: "unnamed").replace('/', '_')
                            val mime = c.getString(2)
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                val d = File(target, name)
                                d.mkdirs()
                                walk(id, d, depth + 1)
                            } else {
                                val f = File(target, name)
                                try {
                                    resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(treeUri, id))?.use { i ->
                                        f.outputStream().use { i.copyTo(it) }
                                    }
                                } catch (_: Throwable) {
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            walk(rootId, outDir, 0)
            val stats = dirStats(outDir.absolutePath)
            PickedPath(outDir.absolutePath, "$rootName（文件夹）", stats.second)
        } catch (_: Throwable) {
            null
        }
    }
}