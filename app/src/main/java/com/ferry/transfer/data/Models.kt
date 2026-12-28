package com.ferry.transfer.data

data class PeerUi(
    val id: String,
    val name: String,
    val os: String,
    val trusted: Boolean,
    val linkKind: String,
    val linkMbps: Int,
    val estimateBps: Long,
    val estimateSource: String,
    val rttMs: Int,
    /** 对方在局域网中的 IPv4 地址；尚未拿到时为空串。 */
    val ip: String = "",
) {
    val isComputer: Boolean get() = os == "windows" || os == "macos" || os == "linux"

    val osLabel: String
        get() = when (os) {
            "windows" -> "Windows"
            "macos" -> "macOS"
            "linux" -> "Linux"
            "android" -> "Android"
            "ios" -> "iOS"
            else -> os.replaceFirstChar { it.uppercase() }
        }

    val linkLabel: String
        get() = when (linkKind) {
            "wifi" -> "Wi-Fi"
            "ethernet" -> "以太网"
            "usb" -> "USB"
            else -> "网络"
        }

    val estimateText: String
        get() {
            if (estimateBps <= 0L) return ""
            val mb = estimateBps / 1_000_000.0
            val approx = if (estimateSource == "measured") "≈ " else "~ "
            return if (mb >= 100) "$approx${mb.toInt()} MB/s (${linkLabel})" else "$approx${"%.1f".format(mb)} MB/s (${linkLabel})"
        }
}

data class OfferUi(
    val id: Long,
    val transfer: Long,
    val fromId: String,
    val fromName: String,
    val fromOs: String,
    val trusted: Boolean,
    val names: List<String>,
    val fileCount: Int,
    val totalBytes: Long,
)

data class TransferUi(
    val id: Long,
    val outgoing: Boolean,
    val peerName: String,
    val label: String,
    val count: Int,
    val total: Long,
    val done: Long,
    val speedBps: Long,
    val status: String = "active", // active / done
    val error: String? = null,
    val peerId: String = "",
    /** 这次传输开始的时间戳（用于已配对列表按最近传输倒序排列）。 */
    val startedAt: Long = 0L,
    /** 发送方本次实际发出的本地路径（用于发送历史记录里查看文件）。 */
    val paths: List<String> = emptyList(),
)

/** 一条已完成（成功 / 失败 / 取消）的传输记录。 */
data class TransferRecord(
    val id: String,
    val ts: Long,
    val outgoing: Boolean,
    val peerId: String,
    val peerName: String,
    /** 文件摘要，如 "design.zip 等 4 项"、"project_data（文件夹）"。 */
    val itemsText: String,
    val totalBytes: Long,
    val status: String, // ok / failed / cancelled
    val error: String? = null,
    /** 本机落盘路径（仅接收成功时有值），用于「同时删除本地文件」。 */
    val paths: List<String> = emptyList(),
    /** 接收完成时保存到的目录简称，例如 Documents/Ferry。 */
    val savedTo: String = "",
)

/** 删除记录前的确认弹窗状态。 */
data class HistoryDeleteUi(
    val ids: List<String>,
    val title: String,
    val desc: String,
    /** 记录里登记过文件，但文件已不在原位时给用户的一句说明。 */
    val filesGoneNote: String? = null,
    /** 是否来自「清空全部记录」（用于提示文案）。 */
    val clearAll: Boolean = false,
    /** 仍然存在的本机路径；勾选「同时删除本地文件」后会被递归删除。 */
    val filePaths: List<String> = emptyList(),
)

/** 发送前警示弹窗里的单个待发送项。 */
data class PendingEntry(
    val name: String,
    val size: Long,
    val dir: Boolean = false,
)

/** 发送前警示弹窗：列出待发送文件清单，确认后才会真正开始传输。 */
data class PendingSendUi(
    val peerId: String,
    val peerName: String,
    val entries: List<PendingEntry>,
    val totalBytes: Long,
    /** 实际文件数量（文件夹按内部文件数统计）。 */
    val fileCount: Int,
    /** 交给核心的顶层路径（文件或文件夹）。 */
    val paths: List<String>,
) {
    val label: String
        get() = if (paths.size == 1) entries.firstOrNull()?.name ?: "文件" else "${entries.firstOrNull()?.name ?: "文件"} 等 ${paths.size} 项"
}

/** 「发送文本」弹窗状态。 */
data class TextPromptUi(
    val peerId: String,
    val peerName: String,
)

/** 历史记录里查看文件的弹窗状态。 */
data class HistoryFilesUi(
    val recordId: String,
    val title: String,
    val subtitle: String,
    val paths: List<String>,
)

/** 应用私有缓存目录统计（剪贴板/文本 TXT、拍照照片、发送临时副本等）。 */
data class CacheStatsUi(
    val totalFiles: Int = 0,
    val totalBytes: Long = 0L,
    val textFiles: Int = 0,
    val textBytes: Long = 0L,
    val clipFiles: Int = 0,
    val clipBytes: Long = 0L,
    val mediaFiles: Int = 0,
    val mediaBytes: Long = 0L,
    val cameraFiles: Int = 0,
    val cameraBytes: Long = 0L,
    val otherFiles: Int = 0,
    val otherBytes: Long = 0L,
)

/** 忘记设备、取消传输等危险操作前的二次确认弹窗。 */
data class ConfirmUi(
    val action: String, // forget / cancel_transfer
    val title: String,
    val desc: String,
    val confirmText: String,
    val icon: String = "trash",
    val targetId: String = "",
    val transferId: Long = 0L,
)

/** 版本更新状态：GitHub Releases 检测与 APK 下载进度。 */
data class UpdateUi(
    val checking: Boolean = false,
    val checked: Boolean = false,
    val currentVersion: String = "",
    val latestVersion: String = "",
    val latestName: String = "",
    val hasUpdate: Boolean = false,
    val notes: String = "",
    val assetName: String = "",
    val assetUrl: String = "",
    val assetSize: Long = 0L,
    val error: String? = null,
    val downloading: Boolean = false,
    val downloaded: Long = 0L,
    val downloadedPath: String = "",
    val downloadError: String? = null,
)

data class SpeedUi(
    val ok: Boolean,
    val upBps: Long = 0,
    val downBps: Long = 0,
    val rttMs: Int = 0,
    val error: String? = null,
)

data class PairingUi(
    val peerId: String,
    val code: String,
)

/** 系统分享进入后待发送的单个缓存文件。 */
data class ShareItem(
    val path: String,
    val name: String,
    val size: Long,
)

sealed interface SheetState {
    data class Peer(val peerId: String) : SheetState
    data class Picker(val mode: PickerMode, val peerId: String) : SheetState
    data object VisibilityPicker : SheetState
    data object NameEdit : SheetState
    data object InboxPicker : SheetState
    data object PhotoQuality : SheetState
    /** 历史记录重发：选择已配对设备。 */
    data class ResendPicker(val recordId: String) : SheetState

    /** 系统分享进入：选择已配对设备（仅列出已配对设备）。 */
    data class SharePicker(val items: List<ShareItem>) : SheetState
}

/** 文件与文件夹合并后的统一选择器（沿用原来的文件夹浏览器）。 */
enum class PickerMode { ALL }

data class UiState(
    val initialized: Boolean = false,
    val serviceOn: Boolean = false,
    val statusReady: Boolean = false,
    val statusReason: String? = null,
    val visibility: String = "trusted", // off / trusted / everyone
    val everyoneUntil: Long = 0L,
    val name: String = "",
    val inbox: String = "",
    val configuredInbox: String = "",
    val inboxDegraded: Boolean = false,
    val autoAccept: Boolean = true,
    val bgAnim: Boolean = true,
    /** 开机自启广播开关。 */
    val bootStart: Boolean = true,
    /** 拍照画质：original / light / standard / heavy。 */
    val photoQuality: String = "original",
    val storageOk: Boolean = true,
    val peers: List<PeerUi> = emptyList(),
    val trusted: List<PeerUi> = emptyList(),
    val transfers: List<TransferUi> = emptyList(),
    val offers: List<OfferUi> = emptyList(),
    val pairing: PairingUi? = null,
    val speeds: Map<String, SpeedUi> = emptyMap(),
    val measuring: String? = null,
    /** 正在显示测速弹窗的设备 id；测速过程与结果都只在弹窗里展示。 */
    val speedDialogPeer: String? = null,
    val sheet: SheetState? = null,
    val view: String = "home", // home / settings / history
    val history: List<TransferRecord> = emptyList(),
    val historyDelete: HistoryDeleteUi? = null,
    val confirm: ConfirmUi? = null,
    /** 发送前待确认的文件清单弹窗。 */
    val pendingSend: PendingSendUi? = null,
    /** 发送文本弹窗。 */
    val textPrompt: TextPromptUi? = null,
    /** 历史记录查看文件弹窗。 */
    val historyFiles: HistoryFilesUi? = null,
    /** 应用私有缓存目录统计。 */
    val cache: CacheStatsUi = CacheStatsUi(),
    /** 版本更新状态。 */
    val update: UpdateUi = UpdateUi(),
    /** 本机在局域网中的 IPv4 地址；未联网时为空串。 */
    val ip: String = "",
    val localId: String = "",
    val fingerprint: String = "",
    val port: Int = 0,
) {
    val activeOffer: OfferUi? get() = offers.firstOrNull()
    val activeTransfer: TransferUi? get() = transfers.lastOrNull { it.status == "active" }
}