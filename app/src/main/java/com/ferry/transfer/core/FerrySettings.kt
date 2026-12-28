package com.ferry.transfer.core

import android.content.Context
import android.content.SharedPreferences

class FerrySettings(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("ferry", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = sp.getBoolean("enabled", true)
        set(value) = sp.edit().putBoolean("enabled", value).apply()

    var visibility: String
        get() = sp.getString("visibility", "trusted") ?: "trusted"
        set(value) = sp.edit().putString("visibility", value).apply()

    var name: String
        get() = sp.getString("name", "") ?: ""
        set(value) = sp.edit().putString("name", value).apply()

    /** 用户配置的接收目录；空串表示默认公共目录 Download/Ferry。 */
    var inbox: String
        get() = sp.getString("inbox", "") ?: ""
        set(value) = sp.edit().putString("inbox", value).apply()

    var autoAccept: Boolean
        get() = sp.getBoolean("auto_accept", true)
        set(value) = sp.edit().putBoolean("auto_accept", value).apply()

    /** 拍照画质：original / light / standard / heavy，默认原图。 */
    var photoQuality: String
        get() = sp.getString("photo_quality", "original") ?: "original"
        set(value) = sp.edit().putString("photo_quality", value).apply()

    /** 背景动效开关（涟漪 + 粒子动画），默认开启。 */
    var bgAnim: Boolean
        get() = sp.getBoolean("bg_anim", true)
        set(value) = sp.edit().putBoolean("bg_anim", value).apply()

    /** 开机自启广播开关：系统开机后自动恢复 Ferry 后台服务，默认开启。 */
    var bootStart: Boolean
        get() = sp.getBoolean("boot_start", true)
        set(value) = sp.edit().putBoolean("boot_start", value).apply()

    /** 上次成功监听的 UDP 端口：重启核心时优先复用，PC 端缓存的发现记录不会因端口变化而失效。 */
    var listenPort: Int
        get() = sp.getInt("listen_port", 0)
        set(value) = sp.edit().putInt("listen_port", value).apply()

    /** 上次发送文件夹时浏览到的目录（文件选择器下次直接从这里打开）。 */
    var lastFolderDir: String
        get() = sp.getString("last_folder_dir", "") ?: ""
        set(value) = sp.edit().putString("last_folder_dir", value).apply()

    /** 上次发送文件时所在的目录。 */
    var lastFilesDir: String
        get() = sp.getString("last_files_dir", "") ?: ""
        set(value) = sp.edit().putString("last_files_dir", value).apply()
}