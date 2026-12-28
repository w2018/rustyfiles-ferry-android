package com.ferry.transfer.platform

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** GitHub Releases 检测与 APK 下载。 */
object UpdateManager {
    private const val API_URL = "https://api.github.com/repos/w2018/rustyfiles-ferry-android/releases/latest"

    data class ReleaseInfo(
        val tag: String,
        val name: String,
        val notes: String,
        val assetName: String,
        val assetUrl: String,
        val assetSize: Long,
    )

    fun fetchLatest(): ReleaseInfo {
        val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "ferry-android")
        }
        try {
            val code = conn.responseCode
            if (code != 200) {
                if (code == 403 || code == 429) throw IOException("GitHub API 请求受限")
                if (code == 404) throw IOException("未找到 Release")
                throw IOException("HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            if (tag.isEmpty()) throw IOException("Release 缺少版本标签")
            val notes = json.optString("body").trim()
            var pick: JSONObject? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val n = a.optString("name")
                    if (!n.endsWith(".apk", ignoreCase = true)) continue
                    pick = a
                    if (!n.contains("debug", ignoreCase = true)) break
                }
            }
            return ReleaseInfo(
                tag = tag,
                name = json.optString("name").trim().ifBlank { tag },
                notes = notes,
                assetName = pick?.optString("name") ?: "",
                assetUrl = pick?.optString("browser_download_url") ?: "",
                assetSize = pick?.optLong("size", 0L) ?: 0L,
            )
        } finally {
            conn.disconnect()
        }
    }

    /** 去掉前缀 v 与预发布后缀，用于版本号比较。 */
    fun normalizeVersion(tag: String): String {
        val t = tag.trim().removePrefix("v").removePrefix("V")
        return t.substringBefore('-').substringBefore('+').ifBlank { t }
    }

    fun isNewer(latest: String, current: String): Boolean {
        val a = normalizeVersion(latest).split('.').map { it.toIntOrNull() ?: 0 }
        val b = normalizeVersion(current).split('.').map { it.toIntOrNull() ?: 0 }
        val n = maxOf(a.size, b.size)
        for (i in 0 until n) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** 下载到目标文件，支持 GitHub Release 302 跳转与进度回调。 */
    fun download(url: String, target: File, onProgress: (done: Long, total: Long) -> Unit) {
        var cur = url
        var conn: HttpURLConnection? = null
        try {
            for (hop in 0 until 6) {
                conn?.disconnect()
                val c = (URL(cur).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "ferry-android")
                    setRequestProperty("Accept", "application/octet-stream")
                }
                conn = c
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location") ?: throw IOException("下载跳转缺少地址")
                    cur = if (loc.startsWith("http", ignoreCase = true)) loc else URL(URL(cur), loc).toString()
                    continue
                }
                if (code != 200) throw IOException("HTTP $code")
                val total = c.contentLengthLong.takeIf { it > 0 } ?: 0L
                target.parentFile?.mkdirs()
                val part = File(target.parentFile, target.name + ".part")
                var done = 0L
                var lastReport = 0L
                c.inputStream.use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastReport >= 120 || (total > 0 && done >= total)) {
                                lastReport = now
                                onProgress(done, total)
                            }
                        }
                        out.flush()
                    }
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                onProgress(done, total.takeIf { it > 0 } ?: done)
                return
            }
            throw IOException("下载跳转过多")
        } finally {
            conn?.disconnect()
        }
    }
}