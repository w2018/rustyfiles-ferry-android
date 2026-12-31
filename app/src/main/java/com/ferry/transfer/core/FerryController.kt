package com.ferry.transfer.core

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.ferry.transfer.data.*
import com.ferry.transfer.platform.CacheManager
import com.ferry.transfer.platform.FileOps
import com.ferry.transfer.platform.LinkMonitor
import com.ferry.transfer.platform.MediaOps
import com.ferry.transfer.platform.Notifications
import com.ferry.transfer.platform.PowerGovernor
import com.ferry.transfer.platform.ShareOps
import com.ferry.transfer.platform.UpdateManager
import com.ferry.transfer.service.FerryService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PickedPath(val path: String, val name: String, val size: Long)

/**
 * 应用唯一的状态与控制中心：把 Rust 核心的 JNI 回调翻译成 UI 状态，并把 UI 动作翻译成 JNI 调用。
 */
object FerryController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nativeLock = Mutex()
    private val eventScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val headsUp = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private var appCtx: Context? = null
    private var prefs: FerrySettings? = null
    private var started = false
    private var eventsJob: Job? = null
    private val speedSamples = mutableMapOf<Long, Pair<Long, Long>>()
    private val pendingByTransfer = mutableMapOf<Long, MutableList<Pair<String, String>>>()
    private val clearJobs = mutableMapOf<Long, Job>()
    private val knownNames = mutableMapOf<String, String>()

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        if (appCtx != null) return
        appCtx = app
        val p = FerrySettings(app)
        prefs = p
        Notifications.ensureChannels(app)
        val storageOk = FileOps.storagePermissionGranted()
        val configured = p.inbox
        val effInbox = FileOps.resolveInbox(app, configured)
        _state.update {
            it.copy(
                initialized = true,
                name = p.name.ifBlank { Build.MODEL },
                inbox = effInbox,
                configuredInbox = configured,
                inboxDegraded = FileOps.inboxDegraded(app, configured, effInbox),
                autoAccept = p.autoAccept,
                bgAnim = p.bgAnim,
                bootStart = p.bootStart,
                photoQuality = p.photoQuality,
                storageOk = storageOk,
                history = HistoryStore.load(app),
            )
        }
        eventsJob = eventScope.launch {
            for ((kind, payload) in NativeBridge.events) {
                runCatching { handleEvent(kind, payload) }
            }
        }
        // 首页显示的本机局域网 IP：网络变化时由系统回调被动刷新，不再定时轮询唤醒 CPU
        registerIpMonitor(app)
        PowerGovernor.init(app)
        PowerGovernor.setInteractiveListener { on ->
            if (on) {
                if (PowerGovernor.isAppForeground()) {
                    PowerGovernor.requestDiscoveryWindow(app)
                    scope.launch {
                        if (started) {
                            runCatching { NativeBridge.nativeSetBrowsing(true) }
                            runCatching { NativeBridge.nativeRefresh() }
                        }
                    }
                    LinkMonitor.refresh(app) { kind, mbps ->
                        scope.launch {
                            if (started) runCatching { NativeBridge.nativeSetLink(kind, mbps) }
                        }
                    }
                }
            } else {
                // 熄屏后停止 mDNS browse，仅保留已注册广播 + QUIC 单播监听
                scope.launch {
                    if (started) runCatching { NativeBridge.nativeSetBrowsing(false) }
                }
            }
        }
    }

    private var ipMonitorRegistered = false

    private var lastTransportKey = -1

    private fun registerIpMonitor(ctx: Context) {
        if (ipMonitorRegistered) return
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = refreshLanIp()

            override fun onLost(network: Network) {
                lastTransportKey = -1
                refreshLanIp()
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                // 只在链路类型变化时刷新，避免 Wi-Fi 速率波动触发无意义的接口查询
                val key = (if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) 1 else 0) or
                    (if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) 2 else 0) or
                    (if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) 4 else 0)
                if (key != lastTransportKey) {
                    lastTransportKey = key
                    refreshLanIp()
                }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            ipMonitorRegistered = true
        } catch (_: Throwable) {
        }
    }

    private fun refreshLanIp() {
        val ip = runCatching { FileOps.lanIp() }.getOrDefault("")
        if (ip != _state.value.ip) _state.update { it.copy(ip = ip) }
    }

    /** 被系统回收后由 START_STICKY 前台服务拉起：按持久化设置恢复核心运行。 */
    fun onServiceStickyRestart(ctx: Context) {
        init(ctx)
        val p = prefs ?: return
        val app = ctx.applicationContext
        if (!p.enabled) {
            runCatching { app.stopService(Intent(app, FerryService::class.java)) }
            return
        }
        if (started) return
        scope.launch { startNativeInternal(app) }
    }

    private fun toast(msg: String) {
        toasts.tryEmit(msg)
    }

    fun showToast(msg: String) = toast(msg)

    /** 同时发系统通知与 App 内顶部悬浮卡片（与原型一致）。 */
    private fun alert(ctx: Context?, title: String, text: String) {
        ctx?.let { Notifications.alert(it, title, text) }
        headsUp.tryEmit(title to text)
    }

    fun savedFolderLabel(): String = savedFolderName()

    // --------------------------------------------------------------------------------------------- lifecycle

    /** Activity 回到前台时调用：首次自动开启，权限变化后重启核心以应用新的接收目录。 */
    fun onAppForeground(ctx: Context) {
        init(ctx)
        refreshCacheStats(ctx)
        val p = prefs ?: return
        val app = ctx.applicationContext
        // 应用回到前台：开启前台状态与短时发现窗口，重新接收局域网组播
        PowerGovernor.setAppForeground(true)
        PowerGovernor.requestDiscoveryWindow(app)
        scope.launch {
            if (started) {
                runCatching { NativeBridge.nativeSetBrowsing(PowerGovernor.isInteractive()) }
                if (PowerGovernor.isInteractive()) runCatching { NativeBridge.nativeRefresh() }
            }
        }
        val storageOk = FileOps.storagePermissionGranted()
        val configured = p.inbox
        val effInbox = FileOps.resolveInbox(app, configured)
        val degraded = FileOps.inboxDegraded(app, configured, effInbox)
        val s = _state.value
        if (!started) {
            _state.update {
                it.copy(storageOk = storageOk, inbox = effInbox, configuredInbox = configured, inboxDegraded = degraded)
            }
            if (p.enabled) {
                ensureService(app)
                scope.launch { startNativeInternal(app) }
            }
        } else {
            val changed = storageOk != s.storageOk || effInbox != s.inbox
            _state.update {
                it.copy(storageOk = storageOk, inbox = effInbox, configuredInbox = configured, inboxDegraded = degraded)
            }
            if (changed) {
                scope.launch { startNativeInternal(app) }
            }
        }
    }

    /** Activity 退到后台（可能仍亮屏）：立即释放组播锁并暂停 mDNS browse，仅保留 120 秒空闲广播与 QUIC 单播监听。 */
    fun onAppBackground(ctx: Context) {
        val app = ctx.applicationContext
        PowerGovernor.setAppForeground(false)
        scope.launch {
            if (started) runCatching { NativeBridge.nativeSetBrowsing(false) }
        }
    }

    private fun ensureService(ctx: Context) {
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, FerryService::class.java))
        } catch (_: Throwable) {
        }
    }

    private suspend fun startNativeInternal(ctx: Context) {
        nativeLock.withLock {
            val p = prefs ?: return
            val app = ctx.applicationContext
            val inbox = FileOps.resolveInbox(app, p.inbox)
            val name = p.name.ifBlank { Build.MODEL }
            speedSamples.clear()
            pendingByTransfer.clear()
            fun startNative(port: Int): String = runCatching {
                NativeBridge.nativeStart(
                    NativeBridge,
                    name,
                    File(app.filesDir, "ferry").absolutePath,
                    inbox,
                    p.autoAccept,
                    10,
                    port,
                )
            }.getOrElse { it.message ?: "native error" }
            // 复用上次的监听端口，让对端（PC 的 rustyfiles）缓存的发现信息长期有效；端口被占用或首次启动时退回系统分配。
            val wanted = p.listenPort
            var err = startNative(wanted)
            if (err.isNotEmpty() && wanted != 0) err = startNative(0)
            if (err.isNotEmpty()) {
                started = false
                _state.update {
                    it.copy(serviceOn = false, statusReady = false, statusReason = err)
                }
                app.stopService(Intent(app, FerryService::class.java))
                toast("启动失败：$err")
                return
            }
            started = true
            runCatching { NativeBridge.nativePort() }.getOrDefault(0).let { if (it > 0) p.listenPort = it }
            // 重命名 / 改接收目录 / 切换自动接收等会重启核心：若「所有人」的 10 分钟窗口尚未到点，重启后按原截止时间续上，
            // 不因为一次设置变更意外收回可见性。
            val keepUntil = _state.value.everyoneUntil
            val keepEveryone = keepUntil > System.currentTimeMillis()
            val vis = when {
                keepEveryone -> "everyone"
                p.visibility == "off" -> "off"
                else -> "trusted"
            }
            NativeBridge.nativeSetVisibility(vis)
            // 仅应用前台可见且亮屏时保持 browse；后台/熄屏立即暂停 browse，保留广播与单播监听
            runCatching { NativeBridge.nativeSetBrowsing(PowerGovernor.isInteractive() && PowerGovernor.isAppForeground()) }
            val trusted = parsePeers(runCatching { NativeBridge.nativeTrustedJson() }.getOrDefault("[]"))
            trusted.forEach { knownNames[it.id] = it.name }
            val storageOk = FileOps.storagePermissionGranted()
            _state.update {
                it.copy(
                    serviceOn = true,
                    visibility = vis,
                    everyoneUntil = if (keepEveryone) keepUntil else 0L,
                    name = name,
                    inbox = inbox,
                    configuredInbox = p.inbox,
                    inboxDegraded = FileOps.inboxDegraded(app, p.inbox, inbox),
                    autoAccept = p.autoAccept,
                    storageOk = storageOk,
                    peers = emptyList(),
                    trusted = trusted,
                    transfers = emptyList(),
                    offers = emptyList(),
                    pairing = null,
                    measuring = null,
                    speedDialogPeer = null,
                    pendingSend = null,
                    textPrompt = null,
                    sheet = null,
                    localId = NativeBridge.nativeId(),
                    fingerprint = NativeBridge.nativeFingerprint(),
                    port = NativeBridge.nativePort(),
                    ip = runCatching { FileOps.lanIp() }.getOrDefault(it.ip),
                )
            }
            LinkMonitor.start(app) { kind, mbps ->
                scope.launch {
                    if (started) runCatching { NativeBridge.nativeSetLink(kind, mbps) }
                }
            }
            if (keepEveryone) scheduleEveryoneExpiry(keepUntil)
        }
    }

    /** 核心重启后续上「所有人」窗口的原截止时间：到点自动切回仅受信任设备并提示。 */
    private fun scheduleEveryoneExpiry(until: Long) {
        scope.launch {
            val left = until - System.currentTimeMillis()
            if (left > 0) delay(left)
            val s = _state.value
            if (s.visibility != "everyone" || s.everyoneUntil != until) return@launch
            prefs?.visibility = "trusted"
            _state.update { it.copy(visibility = "trusted", everyoneUntil = 0L) }
            runCatching { NativeBridge.nativeSetVisibility("trusted") }
            toast("已恢复为「仅受信任设备」可见")
        }
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        init(ctx)
        val app = ctx.applicationContext
        val p = prefs ?: return
        if (on == _state.value.serviceOn && on == started) {
            if (!on) toast("Ferry 已关闭")
            return
        }
        p.enabled = on
        if (on) {
            appCtx?.let { PowerGovernor.requestDiscoveryWindow(it) }
            val vis = if (_state.value.visibility == "off") "trusted" else _state.value.visibility
            _state.update { it.copy(serviceOn = true, visibility = vis) }
            ensureService(app)
            scope.launch { startNativeInternal(app) }
            toast("Ferry 已开启")
        } else {
            val offers = _state.value.offers
            _state.update {
                it.copy(
                    serviceOn = false,
                    peers = emptyList(),
                    transfers = emptyList(),
                    offers = emptyList(),
                    pairing = null,
                    sheet = null,
                    measuring = null,
                    everyoneUntil = 0L,
                )
            }
            offers.forEach { Notifications.cancelOffer(app, it.id) }
            pendingByTransfer.clear()
            speedSamples.clear()
            LinkMonitor.stop(app)
            PowerGovernor.releaseAll(app)
            app.stopService(Intent(app, FerryService::class.java))
            scope.launch {
                nativeLock.withLock {
                    started = false
                    runCatching { NativeBridge.nativeStop() }
                }
            }
            toast("Ferry 已关闭")
        }
    }

    // --------------------------------------------------------------------------------------------- events

    private fun handleEvent(kind: String, payload: String) {
        val ctx = appCtx
        when (kind) {
            "peers" -> {
                val peers = parsePeers(payload)
                val trusted = parsePeers(runCatching { NativeBridge.nativeTrustedJson() }.getOrDefault("[]"))
                peers.forEach { knownNames[it.id] = it.name }
                trusted.forEach { knownNames[it.id] = it.name }
                _state.update { it.copy(peers = peers, trusted = trusted) }
            }
            "status" -> {
                val o = JSONObject(payload)
                val ready = o.optBoolean("ready")
                val reason = if (o.isNull("reason")) null else o.optString("reason")
                _state.update { it.copy(statusReady = ready, statusReason = reason) }
            }
            "offer" -> {
                val offer = parseOffer(JSONObject(payload))
                knownNames[offer.fromId] = offer.fromName
                _state.update { s ->
                    if (s.offers.any { it.id == offer.id }) s else s.copy(offers = s.offers + offer)
                }
                ctx?.let { Notifications.offer(it, offer) }
            }
            "receiving" -> {
                val offer = parseOffer(JSONObject(payload))
                if (_state.value.transfers.none { it.id == offer.transfer }) {
                    addIncomingTransfer(offer)
                }
                val what = if (offer.names.size == 1) offer.names[0] else "${offer.names[0]} 等 ${offer.fileCount} 项"
                alert(ctx, "${offer.fromName} 正在发送", "$what · ${FileOps.formatBytes(offer.totalBytes)}")
                toast("${offer.fromName} 正在发送…")
            }
            "progress" -> {
                val o = JSONObject(payload)
                val id = o.optLong("transfer")
                if (bufferIfUnknown(id, kind, payload)) return
                handleProgress(id, o.optLong("done"), o.optLong("total"))
            }
            "finished" -> {
                val o = JSONObject(payload)
                val id = o.optLong("transfer")
                if (bufferIfUnknown(id, kind, payload)) return
                handleFinished(id, o)
            }
            "pairing_code" -> {
                val o = JSONObject(payload)
                _state.update {
                    it.copy(
                        pairing = PairingUi(o.optString("peer"), o.optString("code")),
                        sheet = null,
                    )
                }
            }
            "paired" -> {
                val o = JSONObject(payload)
                val peerId = o.optString("peer")
                val ok = o.optBoolean("ok")
                val name = peerName(peerId)
                if (ok) {
                    val trusted = parsePeers(runCatching { NativeBridge.nativeTrustedJson() }.getOrDefault("[]"))
                    _state.update { it.copy(pairing = null, sheet = null, trusted = trusted) }
                    toast("已与 $name 配对")
                    alert(ctx, "配对成功", "已与「$name」配对，可直接互发文件")
                } else if (_state.value.pairing != null) {
                    _state.update { it.copy(pairing = null) }
                    toast("配对未完成")
                }
            }
            "visibility_changed" -> {
                val o = JSONObject(payload)
                val v = o.optString("visibility", "trusted")
                val prev = _state.value.visibility
                if (prev == v && v != "everyone") return
                if (v != "everyone") prefs?.visibility = v
                _state.update { it.copy(visibility = v, everyoneUntil = if (v == "everyone") it.everyoneUntil else 0L) }
                if (prev == "everyone" && v == "trusted") toast("已恢复为「仅受信任设备」可见")
            }
            "speed_measured" -> {
                val o = JSONObject(payload)
                val peerId = o.optString("peer")
                val r = o.optJSONObject("result") ?: return
                val res = SpeedUi(
                    ok = r.optBoolean("ok"),
                    upBps = r.optLong("up_bps"),
                    downBps = r.optLong("down_bps"),
                    rttMs = r.optInt("rtt_ms"),
                    error = if (r.isNull("error")) null else r.optString("error"),
                )
                _state.update { s ->
                    val est = if (res.ok) minOf(res.upBps, res.downBps) else 0L
                    s.copy(
                        measuring = if (s.measuring == peerId) null else s.measuring,
                        speeds = s.speeds + (peerId to res),
                        peers = s.peers.map { p ->
                            if (p.id == peerId && res.ok) p.copy(estimateBps = est, estimateSource = "measured") else p
                        },
                    )
                }
                // 测速结果只在弹窗里展示，不弹 toast、不写到设备列表副标题
            }
        }
    }

    private fun bufferIfUnknown(id: Long, kind: String, payload: String): Boolean {
        if (_state.value.transfers.any { it.id == id }) return false
        val list = pendingByTransfer.getOrPut(id) { mutableListOf() }
        if (list.size < 64) list.add(kind to payload)
        return true
    }

    private fun replayPending(id: Long) {
        val list = pendingByTransfer.remove(id) ?: return
        for ((kind, payload) in list) {
            val o = JSONObject(payload)
            if (kind == "progress") handleProgress(id, o.optLong("done"), o.optLong("total"))
            else if (kind == "finished") handleFinished(id, o)
        }
    }

    private fun handleProgress(id: Long, done: Long, total: Long) {
        val now = System.currentTimeMillis()
        val sample = speedSamples[id]
        var speed: Long? = null
        if (sample != null) {
            val dt = now - sample.first
            val dd = done - sample.second
            if (dt >= 60 && dd >= 0) {
                val inst = dd * 1000L / dt
                val old = _state.value.transfers.firstOrNull { it.id == id }?.speedBps ?: 0L
                speed = if (old <= 0L) inst else (old * 0.6 + inst * 0.4).toLong()
                speedSamples[id] = now to done
            } else if (dt >= 1500) {
                speedSamples[id] = now to done
            }
        } else {
            speedSamples[id] = now to done
        }
        _state.update { s ->
            s.copy(
                transfers = s.transfers.map { t ->
                    if (t.id != id) t else t.copy(
                        done = if (total > 0) done.coerceAtMost(total) else done,
                        total = if (total > 0) total else t.total,
                        speedBps = speed ?: t.speedBps,
                    )
                }
            )
        }
    }

    private fun handleFinished(id: Long, o: JSONObject) {
        val ctx = appCtx
        val ok = o.optBoolean("ok")
        val cancelled = o.optBoolean("cancelled")
        val error = if (o.isNull("error")) null else o.optString("error")
        val t = _state.value.transfers.firstOrNull { it.id == id }
        speedSamples.remove(id)
        pendingByTransfer.remove(id)
        if (t == null) {
            return
        }
        val itemsText = when {
            t.outgoing -> t.label
            t.count > 1 -> "${t.label} 等 ${t.count} 项"
            else -> t.label
        }
        // 发送成功时保留本次发出的本地路径，接收成功时用核心回报的落盘路径，便于在历史记录里查看文件
        val paths = if (!ok) emptyList() else if (t.outgoing) t.paths else parsePaths(o)
        if (ok) {
            _state.update { s ->
                s.copy(transfers = s.transfers.map {
                    if (it.id == id) it.copy(done = it.total, status = "done") else it
                })
            }
            if (t.outgoing) {
                // 发送成功仅 toast 提示，不发送系统通知，也不弹应用内通知卡片
                toast("已发送给 ${t.peerName}")
            } else {
                val what = if (t.count <= 1) t.label else "${t.label} 等 ${t.count} 项"
                toast("接收完成，已保存到 ${inboxShort()}")
                alert(ctx, "已接收来自 ${t.peerName} 的文件", "$what · 已保存到 ${savedFolderName()}")
            }
            clearJobs.remove(id)?.cancel()
            clearJobs[id] = scope.launch {
                delay(2600)
                _state.update { s -> s.copy(transfers = s.transfers.filter { it.id != id }) }
                clearJobs.remove(id)
            }
        } else {
            _state.update { s -> s.copy(transfers = s.transfers.filter { it.id != id }) }
            clearJobs.remove(id)?.cancel()
            if (cancelled) {
                toast(if (t.outgoing) "已取消发送" else "已取消接收")
            } else {
                val msg = friendlyError(error)
                toast(if (t.outgoing) "发送失败：$msg" else "接收失败：$msg")
                alert(
                    ctx,
                    if (t.outgoing) "未能发送给 ${t.peerName}" else "接收 ${t.peerName} 的文件失败",
                    msg,
                )
            }
        }
        val now = System.currentTimeMillis()
        addHistory(
            TransferRecord(
                id = "$now-$id",
                ts = now,
                outgoing = t.outgoing,
                peerId = t.peerId,
                peerName = t.peerName,
                itemsText = itemsText,
                totalBytes = t.total,
                status = if (ok) "ok" else if (cancelled) "cancelled" else "failed",
                error = if (ok || cancelled) null else friendlyError(error),
                paths = paths,
                savedTo = if (ok && !t.outgoing) savedFolderName() else "",
            )
        )
    }

    private fun parsePaths(o: JSONObject): List<String> {
        val arr = o.optJSONArray("paths") ?: return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val p = arr.optString(i)
            if (p.isNotBlank()) out.add(p)
        }
        return out
    }

    private fun parseOffer(o: JSONObject): OfferUi {
        val names = mutableListOf<String>()
        val arr = o.optJSONArray("names") ?: JSONArray()
        for (i in 0 until arr.length()) names.add(arr.optString(i))
        return OfferUi(
            id = o.optLong("id"),
            transfer = o.optLong("transfer"),
            fromId = o.optString("from_id"),
            fromName = o.optString("from_name"),
            fromOs = o.optString("from_os"),
            trusted = o.optBoolean("trusted"),
            names = names,
            fileCount = o.optInt("file_count", names.size),
            totalBytes = o.optLong("total_bytes"),
        )
    }

    private fun addOutgoingTransfer(id: Long, peerId: String, peerName: String, label: String, count: Int, total: Long, paths: List<String> = emptyList()) {
        if (_state.value.transfers.any { it.id == id }) return
        val peer = _state.value.peers.firstOrNull { it.id == peerId }
        val est = peer?.estimateBps ?: 0L
        val t = TransferUi(
            id = id,
            outgoing = true,
            peerName = peerName,
            label = label,
            count = count,
            total = total,
            done = 0L,
            speedBps = if (est > 0) (est * 0.9).toLong() else 0L,
            peerId = peerId,
            startedAt = System.currentTimeMillis(),
            paths = paths,
        )
        speedSamples[id] = System.currentTimeMillis() to 0L
        _state.update { it.copy(transfers = it.transfers + t) }
        replayPending(id)
    }

    private fun addIncomingTransfer(offer: OfferUi) {
        val t = TransferUi(
            id = offer.transfer,
            outgoing = false,
            peerName = offer.fromName,
            label = offer.names.firstOrNull() ?: "文件",
            count = offer.fileCount,
            total = offer.totalBytes,
            done = 0L,
            speedBps = 0L,
            peerId = offer.fromId,
            startedAt = System.currentTimeMillis(),
        )
        speedSamples[offer.transfer] = System.currentTimeMillis() to 0L
        _state.update { s ->
            if (s.transfers.any { it.id == offer.transfer }) s else s.copy(transfers = s.transfers + t)
        }
        replayPending(offer.transfer)
    }

    // --------------------------------------------------------------------------------------------- helpers

    private fun parsePeers(json: String): List<PeerUi> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).map { parsePeer(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun parsePeer(o: JSONObject): PeerUi = PeerUi(
        id = o.optString("id"),
        name = o.optString("name"),
        os = o.optString("os"),
        trusted = o.optBoolean("trusted"),
        linkKind = o.optString("link_kind", "unknown"),
        linkMbps = o.optInt("link_mbps"),
        estimateBps = o.optLong("estimate_bps"),
        estimateSource = o.optString("estimate_source", "unknown"),
        rttMs = o.optInt("rtt_ms"),
        ip = o.optString("ip", ""),
    )

    private fun peer(id: String): PeerUi? =
        _state.value.peers.firstOrNull { it.id == id } ?: _state.value.trusted.firstOrNull { it.id == id }

    private fun peerName(id: String): String = peer(id)?.name ?: knownNames[id] ?: "设备"

    /** 界面展示用的设备名：已发现/已配对优先，其次此前见过的名字，最后回退为「设备」。 */
    fun displayName(id: String): String = peerName(id)

    private fun inboxShort(): String {
        val inbox = _state.value.inbox
        val idx = inbox.indexOf("/Download/")
        return when {
            idx >= 0 -> inbox.substring(idx + 1)
            inbox.contains("/Documents/") -> "Documents" + inbox.substringAfter("/Documents/").let { "/$it" }
            else -> inbox.substringAfterLast("/")
        }
    }

    private fun savedFolderName(): String {
        val inbox = _state.value.inbox
        val idx = inbox.indexOf("/Download/")
        if (idx >= 0) return inbox.substring(idx + 1)
        val d = inbox.indexOf("/Documents/")
        if (d >= 0) return inbox.substring(d + 1)
        return inbox.substringAfterLast("/")
    }

    fun friendlyError(raw: String?): String {
        if (raw.isNullOrBlank()) return "未知错误"
        val s = raw.trim()
        val map = listOf(
            "only takes files from its trusted devices" to "对方只接收来自受信任设备的文件",
            "busy with other offers" to "对方正在处理其他传输",
            "busy with another speed test" to "对方正在进行测速",
            "arrived damaged" to "文件校验失败，内容可能已损坏",
            "did not answer" to "对方没有响应",
            "no answer" to "对方没有响应",
            "declined" to "对方拒绝了本次传输",
            "no device" to "设备已离线",
            "not running" to "Ferry 未开启",
            "not known" to "设备信息已过期，请刷新后重试",
            "announced no address" to "尚未获取到对方地址，请刷新设备列表后重试",
            "unreachable" to "无法连接到对方设备",
            "timed out" to "连接超时",
            "Connection refused" to "对方拒绝了连接",
            "connection lost" to "连接中断，对方可能已离线或不再可见",
            "closed by peer" to "连接被对方关闭，可能已离线或切换为仅受信任设备可见",
            "Connection closed" to "连接被对方关闭",
            "reset by peer" to "连接被对方重置",
            "No route to host" to "无法到达对方设备，请检查是否在同一网络",
            "Network is unreachable" to "网络不可用",
            "No such file" to "找不到所选文件",
            "Permission denied" to "没有读写该位置的权限",
            "No space left" to "存储空间不足",
            "Read-only file system" to "目标文件夹不可写，请在设置中更改接收位置",
        )
        for ((k, v) in map) {
            if (s.contains(k, ignoreCase = true)) return v
        }
        return s.removePrefix("network: ").removePrefix("io: ").take(80)
    }

    // --------------------------------------------------------------------------------------------- UI actions

    fun setView(view: String) {
        _state.update { it.copy(view = view, sheet = null) }
    }

    fun setSheet(sheet: SheetState?) {
        _state.update { it.copy(sheet = sheet) }
    }

    // --------------------------------------------------------------------------------------------- 历史记录

    private fun addHistory(rec: TransferRecord) {
        val list = (listOf(rec) + _state.value.history).take(HistoryStore.MAX)
        _state.update { it.copy(history = list) }
        val ctx = appCtx ?: return
        scope.launch { runCatching { HistoryStore.save(ctx, list) } }
    }

    /** 历史记录「重发」：先检查本地文件是否仍存在，再弹出已配对设备选择面板。 */
    fun requestResend(id: String) {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        val rec = s.history.firstOrNull { it.id == id } ?: return
        val existing = rec.paths.distinct().filter { runCatching { File(it).exists() }.getOrDefault(false) }
        if (existing.isEmpty()) {
            toast("本地文件已不存在，无法重发")
            return
        }
        _state.update { it.copy(sheet = SheetState.ResendPicker(rec.id)) }
    }

    /** 选中已配对设备后，用记录里的本地文件构造待发送清单（进入发送前确认弹窗）。 */
    fun resendHistoryTo(ctx: Context, recordId: String, peerId: String) {
        init(ctx)
        val rec = _state.value.history.firstOrNull { it.id == recordId } ?: return
        val picked = ArrayList<PickedPath>()
        for (p in rec.paths.distinct()) {
            val f = File(p)
            if (!runCatching { f.exists() }.getOrDefault(false)) continue
            val dir = runCatching { f.isDirectory }.getOrDefault(false)
            val size = if (dir) runCatching { FileOps.dirStats(p).second }.getOrDefault(0L) else runCatching { f.length() }.getOrDefault(0L)
            picked.add(PickedPath(p, f.name.ifBlank { p }, size))
        }
        if (picked.isEmpty()) {
            _state.update { it.copy(sheet = null) }
            toast("本地文件已不存在，无法重发")
            return
        }
        _state.update { it.copy(sheet = null) }
        requestSend(ctx.applicationContext, peerId, picked)
    }

    /** 点击某条记录的删除按钮：弹出确认框，并找出仍然存在的本地文件供勾选是否一并删除。 */
    fun requestDeleteHistory(id: String) {
        val rec = _state.value.history.firstOrNull { it.id == id } ?: return
        val existing = rec.paths.filter { canDeletePath(it) && File(it).exists() }.distinct()
        val dir = if (rec.outgoing) "发送给" else "接收自"
        _state.update {
            it.copy(
                historyDelete = HistoryDeleteUi(
                    ids = listOf(rec.id),
                    title = "删除这条记录？",
                    desc = "$dir ${rec.peerName} · ${rec.itemsText}",
                    filePaths = existing,
                    filesGoneNote = if (rec.paths.isNotEmpty() && existing.isEmpty()) "本地文件已不在原位置，仅删除记录。" else null,
                )
            )
        }
    }

    fun requestClearHistory() {
        val list = _state.value.history
        if (list.isEmpty()) return
        val existing = list.flatMap { it.paths }.filter { canDeletePath(it) && File(it).exists() }.distinct()
        _state.update {
            it.copy(
                historyDelete = HistoryDeleteUi(
                    ids = list.map { r -> r.id },
                    title = "清空全部记录？",
                    desc = "共 ${list.size} 条传输记录，清空后无法恢复。",
                    clearAll = true,
                    filePaths = existing,
                )
            )
        }
    }

    fun dismissHistoryDelete() {
        _state.update { it.copy(historyDelete = null) }
    }

    fun confirmHistoryDelete(alsoDeleteFiles: Boolean) {
        val d = _state.value.historyDelete ?: return
        val ctx = appCtx
        val ids = d.ids.toSet()
        val remaining = _state.value.history.filter { it.id !in ids }
        _state.update { it.copy(history = remaining, historyDelete = null) }
        val targets = if (alsoDeleteFiles) d.filePaths else emptyList()
        val many = d.clearAll
        scope.launch {
            if (ctx != null) runCatching { HistoryStore.save(ctx, remaining) }
            val base = if (many) "已清空全部记录" else "已删除记录"
            if (targets.isEmpty()) {
                toast(base)
                return@launch
            }
            var removed = 0
            var failed = 0
            for (p in targets) {
                val done = runCatching { File(p).deleteRecursively() }.getOrDefault(false)
                if (done || !File(p).exists()) removed++ else failed++
            }
            toast(
                when {
                    failed == 0 -> "$base，并删除 $removed 项本地文件"
                    removed == 0 -> "$base，但本地文件未能删除"
                    else -> "$base，已删除 $removed 项本地文件，$failed 项未能删除"
                }
            )
        }
    }

    private fun canDeletePath(p: String): Boolean {
        if (p.isBlank()) return false
        val abs = try {
            File(p).absolutePath
        } catch (_: Throwable) {
            return false
        }
        if (abs == "/" || abs == FileOps.publicRoot()) return false
        if (abs.split('/').any { it == ".." }) return false
        return true
    }

    fun openPeerSheet(peerId: String) {
        if (!_state.value.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        _state.update { it.copy(sheet = SheetState.Peer(peerId)) }
    }

    fun openPickerSheet(mode: PickerMode, peerId: String) {
        if (!_state.value.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        _state.update { it.copy(sheet = SheetState.Picker(mode, peerId)) }
    }

    fun openSettingsSheet(sheet: SheetState) {
        if (!_state.value.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        _state.update { it.copy(sheet = sheet) }
    }

    fun closeSheet() {
        _state.update { it.copy(sheet = null) }
    }

    fun refresh() {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        scope.launch {
            runCatching { NativeBridge.nativeRefresh() }
        }
        appCtx?.let { PowerGovernor.requestDiscoveryWindow(it) }
        toast("正在重新查找设备…")
        scope.launch {
            delay(1100)
            toast("已刷新，发现 ${_state.value.peers.size} 台设备")
        }
    }

    fun setVisibility(v: String) {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        if (v == "everyone") {
            appCtx?.let { PowerGovernor.requestDiscoveryWindow(it) }
            val until = System.currentTimeMillis() + 10 * 60 * 1000L
            _state.update { it.copy(visibility = "everyone", everyoneUntil = until, sheet = null) }
            prefs?.visibility = "trusted"
            scope.launch { runCatching { NativeBridge.nativeSetVisibility("everyone") } }
            toast("对所有人可见（10 分钟）")
        } else {
            prefs?.visibility = v
            _state.update { it.copy(visibility = v, everyoneUntil = 0L, sheet = null) }
            scope.launch { runCatching { NativeBridge.nativeSetVisibility(v) } }
            toast(if (v == "off") "已设为「无人」可见" else "已设为「仅受信任设备」可见")
        }
    }

    fun measure(peerId: String) {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        val p = peer(peerId)
        // 测速过程与结果只在弹窗里显示：打开测速弹窗，不弹 toast，不把结果写进设备列表
        _state.update {
            it.copy(sheet = null, measuring = peerId, speedDialogPeer = peerId, speeds = it.speeds - peerId, view = "home")
        }
        scope.launch {
            val ret = runCatching { NativeBridge.nativeMeasureSpeed(peerId) }.getOrElse { it.message ?: "error" }
            if (ret.isNotEmpty()) {
                val msg = friendlyError(ret)
                _state.update { st ->
                    if (st.measuring != peerId) st
                    else st.copy(measuring = null, speeds = st.speeds + (peerId to SpeedUi(ok = false, error = msg)))
                }
            }
        }
    }

    fun dismissSpeedDialog() {
        _state.update { it.copy(speedDialogPeer = null) }
    }

    fun pair(peerId: String) {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        _state.update { it.copy(sheet = null) }
        scope.launch {
            val ret = runCatching { NativeBridge.nativePair(peerId) }.getOrElse { it.message ?: "error" }
            if (ret.isNotEmpty()) {
                _state.update { it.copy(pairing = null) }
                toast("无法配对：${friendlyError(ret)}")
            }
        }
    }

    fun confirmPairing(ok: Boolean) {
        val pairing = _state.value.pairing ?: return
        scope.launch {
            runCatching { NativeBridge.nativeConfirmPairing(pairing.peerId, ok) }
        }
        if (!ok) {
            _state.update { it.copy(pairing = null) }
            toast("配对未完成")
        }
    }

    /** 关闭配对弹窗 / 点击遮罩：取消配对。 */
    fun cancelPairing() {
        if (_state.value.pairing == null) return
        confirmPairing(false)
    }

    /** 危险操作二次确认：忘记设备（真正执行见 [forget]）。 */
    fun requestForget(peerId: String) {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        val name = peerName(peerId)
        _state.update {
            it.copy(
                sheet = null,
                confirm = ConfirmUi(
                    action = "forget",
                    title = "忘记此设备？",
                    desc = "「$name」将不再受信任；再次互传前需要重新配对确认。",
                    confirmText = "忘记设备",
                    icon = "shield",
                    targetId = peerId,
                ),
            )
        }
    }

    /** 危险操作二次确认：取消正在进行的传输（真正执行见 [cancelTransfer]）。 */
    fun requestCancelTransfer(id: Long) {
        val t = _state.value.transfers.firstOrNull { it.id == id } ?: return
        _state.update {
            it.copy(
                confirm = ConfirmUi(
                    action = "cancel_transfer",
                    title = "取消这次传输？",
                    desc = "「${t.label}」将中断，已传输的部分不会保留。",
                    confirmText = "取消传输",
                    transferId = id,
                ),
            )
        }
    }

    fun dismissConfirm() {
        _state.update { it.copy(confirm = null) }
    }

    /** 刷新应用私有缓存目录统计（设置页展示）。 */
    fun refreshCacheStats(ctx: Context) {
        init(ctx)
        val app = ctx.applicationContext
        scope.launch {
            val s = withContextIo { runCatching { CacheManager.stats(app) }.getOrDefault(CacheStatsUi()) }
            _state.update { it.copy(cache = s) }
        }
    }

    /** 危险操作二次确认：一键清理应用私有缓存目录（剪贴板/文本 TXT、拍照照片、发送临时副本）。 */
    fun requestClearCache() {
        val c = _state.value.cache
        if (c.totalFiles <= 0) {
            toast("缓存为空")
            return
        }
        _state.update {
            it.copy(
                confirm = ConfirmUi(
                    action = "clear_cache",
                    title = "清理应用缓存？",
                    desc = "将删除私有缓存目录中的 ${c.totalFiles} 项文件（${FileOps.formatBytes(c.totalBytes)}），不可恢复；不影响已接收文件与历史记录。",
                    confirmText = "清理缓存",
                    icon = "trash",
                ),
            )
        }
    }

    fun clearCache() {
        val ctx = appCtx ?: return
        val app = ctx.applicationContext
        scope.launch {
            val (files, bytes) = withContextIo { runCatching { CacheManager.clear(app) }.getOrDefault(0 to 0L) }
            val s = withContextIo { runCatching { CacheManager.stats(app) }.getOrDefault(CacheStatsUi()) }
            _state.update { it.copy(cache = s) }
            toast(
                if (files <= 0) "缓存已为空"
                else "已清理 $files 项缓存，释放 ${FileOps.formatBytes(bytes)}"
            )
        }
    }

    fun confirmAction() {
        val c = _state.value.confirm ?: return
        _state.update { it.copy(confirm = null) }
        when (c.action) {
            "forget" -> forget(c.targetId)
            "cancel_transfer" -> cancelTransfer(c.transferId)
            "clear_cache" -> clearCache()
        }
    }

    /** 文件/文件夹选择器上次停留的目录（文件与文件夹已合并为同一个选择器）；目录已不存在或不可读时返回空串。 */
    fun savedPickerDir(@Suppress("UNUSED_PARAMETER") mode: PickerMode): String {
        val p = prefs ?: return ""
        val saved = p.lastFolderDir
        if (saved.isBlank()) return ""
        val f = File(saved)
        return if (f.isDirectory && f.canRead()) saved else ""
    }

    fun rememberPickerDir(@Suppress("UNUSED_PARAMETER") mode: PickerMode, path: String) {
        val p = prefs ?: return
        if (path.isBlank()) return
        if (p.lastFolderDir != path) p.lastFolderDir = path
    }

    fun forget(peerId: String) {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        val name = peerName(peerId)
        _state.update { st ->
            st.copy(
                sheet = null,
                trusted = st.trusted.filter { it.id != peerId },
                peers = st.peers.map { if (it.id == peerId) it.copy(trusted = false) else it },
            )
        }
        scope.launch {
            val ret = runCatching { NativeBridge.nativeForget(peerId) }.getOrElse { it.message ?: "error" }
            if (ret.isNotEmpty()) toast("操作失败：${friendlyError(ret)}") else toast("已忘记 $name")
        }
    }

    fun acceptOffer(ctx: Context, offerId: Long) {
        init(ctx)
        val offer = _state.value.offers.firstOrNull { it.id == offerId } ?: return
        val app = ctx.applicationContext
        removeOffer(offerId)
        if (!_state.value.serviceOn) return
        val inbox = _state.value.inbox
        addIncomingTransfer(offer)
        scope.launch {
            runCatching { NativeBridge.nativeAccept(offer.id, inbox) }
        }
        toast("正在接收，保存到 ${savedFolderName()}")
    }

    fun rejectOffer(ctx: Context, offerId: Long) {
        init(ctx)
        val offer = _state.value.offers.firstOrNull { it.id == offerId } ?: return
        removeOffer(offerId)
        if (_state.value.serviceOn) {
            scope.launch { runCatching { NativeBridge.nativeReject(offer.id) } }
        }
        toast("已拒绝")
    }

    private fun removeOffer(offerId: Long) {
        appCtx?.let { Notifications.cancelOffer(it, offerId) }
        _state.update { s -> s.copy(offers = s.offers.filter { it.id != offerId }) }
    }

    /**
     * 发送前先弹出待发送文件清单警示弹窗（真正的发送在 [confirmPendingSend] 里执行）。
     * paths 里每一项可以是文件，也可以是文件夹（选择器里选择的文件夹用 stats 统计文件数与大小）。
     */
    fun requestSend(ctx: Context, peerId: String, paths: List<PickedPath>, folderFileCount: Int = -1) {
        init(ctx)
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        if (paths.isEmpty()) return
        val name = peerName(peerId)
        val entries = ArrayList<PendingEntry>(paths.size)
        var fileCount = 0
        for (it in paths) {
            val dir = runCatching { File(it.path).isDirectory }.getOrDefault(false)
            val count = if (!dir) 1 else {
                val stats = runCatching { FileOps.dirStats(it.path).first }.getOrDefault(0).coerceAtLeast(1)
                if (folderFileCount > 0) folderFileCount else stats
            }
            fileCount += count
            entries.add(PendingEntry(name = it.name, size = it.size, dir = dir))
        }
        val total = paths.sumOf { it.size }
        _state.update {
            it.copy(
                pendingSend = PendingSendUi(
                    peerId = peerId,
                    peerName = name,
                    entries = entries,
                    totalBytes = total,
                    fileCount = fileCount.coerceAtLeast(1),
                    paths = paths.map { p -> p.path },
                )
            )
        }
    }

    fun dismissPendingSend() {
        _state.update { it.copy(pendingSend = null) }
    }

    /** 用户在待发送文件清单弹窗里点击「确认发送」后才真正调用核心开始传输。 */
    fun confirmPendingSend() {
        val p = _state.value.pendingSend ?: return
        _state.update { it.copy(pendingSend = null) }
        val ctx = appCtx
        initIfNeeded(ctx)
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        val pathsJson = JSONArray().apply { p.paths.forEach { put(it) } }.toString()
        appCtx?.let { PowerGovernor.requestDiscoveryWindow(it) }
        _state.update { it.copy(sheet = null, view = "home") }
        toast("已开始发送到 ${p.peerName}")
        scope.launch {
            val ret = runCatching { NativeBridge.nativeSend(p.peerId, pathsJson) }.getOrElse { "ERR:${it.message ?: "error"}" }
            val tid = ret.toLongOrNull()
            if (tid != null) {
                addOutgoingTransfer(tid, p.peerId, p.peerName, p.label, p.fileCount, p.totalBytes, p.paths)
            } else {
                val msg = if (ret.startsWith("ERR:")) ret.removePrefix("ERR:") else ret
                toast("发送失败：${friendlyError(msg)}")
            }
        }
    }

    private fun initIfNeeded(ctx: Context?) {
        if (appCtx == null && ctx != null) init(ctx)
    }

    // --------------------------------------------------------------------------------------------- 发送文本

    fun openTextPrompt(peerId: String) {
        val s = _state.value
        if (!s.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        _state.update { it.copy(textPrompt = TextPromptUi(peerId, peerName(peerId))) }
    }

    fun dismissTextPrompt() {
        _state.update { it.copy(textPrompt = null) }
    }

    /** 把弹窗里输入的文本按原格式原样存成 txt（前 10 个字符 + HHmmss.txt），再进入发送前确认。 */
    fun sendText(ctx: Context, text: String) {
        val prompt = _state.value.textPrompt ?: return
        if (text.isEmpty()) {
            toast("请输入要发送的文本")
            return
        }
        _state.update { it.copy(textPrompt = null) }
        scope.launch {
            val saved = withContextIo { MediaOps.saveComposedText(ctx.applicationContext, text) }
            if (saved == null) {
                toast("无法保存文本")
            } else {
                requestSend(ctx.applicationContext, prompt.peerId, listOf(saved))
            }
        }
    }

    // --------------------------------------------------------------------------------------------- 历史记录查看文件

    fun openHistoryFiles(id: String) {
        val rec = _state.value.history.firstOrNull { it.id == id } ?: return
        val dir = if (rec.outgoing) "发送给" else "接收自"
        val status = when (rec.status) {
            "ok" -> "成功"
            "failed" -> "失败"
            else -> "已取消"
        }
        _state.update {
            it.copy(
                historyFiles = HistoryFilesUi(
                    recordId = rec.id,
                    title = "$dir ${rec.peerName}",
                    subtitle = "${rec.itemsText} · ${FileOps.formatBytes(rec.totalBytes)} · $status",
                    paths = rec.paths,
                )
            )
        }
    }

    fun closeHistoryFiles() {
        _state.update { it.copy(historyFiles = null) }
    }

    fun cancelTransfer(id: Long) {
        val t = _state.value.transfers.firstOrNull { it.id == id } ?: return
        _state.update { s -> s.copy(transfers = s.transfers.filter { it.id != id }) }
        speedSamples.remove(id)
        pendingByTransfer.remove(id)
        clearJobs.remove(id)?.cancel()
        scope.launch { runCatching { NativeBridge.nativeCancel(id) } }
        toast(if (t.outgoing) "已取消发送" else "已取消接收")
    }

    // --------------------------------------------------------------------------------------------- settings

    fun saveName(ctx: Context, raw: String) {
        init(ctx)
        val p = prefs ?: return
        val name = raw.trim().ifBlank { Build.MODEL }
        p.name = if (raw.trim().isEmpty()) "" else name
        _state.update { it.copy(sheet = null, name = name) }
        toast("已更新设备名称")
        if (_state.value.serviceOn) scope.launch { startNativeInternal(ctx.applicationContext) }
    }

    fun saveInbox(ctx: Context, path: String, useAppDir: Boolean) {
        init(ctx)
        val p = prefs ?: return
        val app = ctx.applicationContext
        p.inbox = if (useAppDir) FileOps.appInbox(app) else path
        _state.update { it.copy(sheet = null) }
        toast("已更改接收文件夹")
        if (_state.value.serviceOn) scope.launch { startNativeInternal(app) }
        else onAppForeground(app)
    }

    fun setAutoAccept(ctx: Context, on: Boolean) {
        init(ctx)
        val p = prefs ?: return
        if (!_state.value.serviceOn) {
            toast("请先开启 Ferry")
            return
        }
        p.autoAccept = on
        _state.update { it.copy(autoAccept = on) }
        toast(if (on) "受信任设备的文件将直接接收" else "接收受信任设备的文件前会先询问")
        scope.launch { startNativeInternal(ctx.applicationContext) }
    }

    /** 设置拍照画质（original / light / standard / heavy），持久化并关闭选择面板。 */
    fun setPhotoQuality(ctx: Context, key: String) {
        init(ctx)
        prefs?.photoQuality = key
        _state.update { it.copy(photoQuality = key, sheet = null) }
        toast("拍照画质：${com.ferry.transfer.platform.PhotoCompressor.labelOf(key)}")
    }

    /** 背景动效开关，持久化到 FerrySettings，默认开启。 */
    fun setBgAnim(ctx: Context, on: Boolean) {
        init(ctx)
        prefs?.bgAnim = on
        _state.update { it.copy(bgAnim = on) }
    }

    /** 开机自启广播开关，持久化到 FerrySettings。 */
    fun setBootStart(ctx: Context, on: Boolean) {
        init(ctx)
        prefs?.bootStart = on
        _state.update { it.copy(bootStart = on) }
    }

    // --------------------------------------------------------------------------------------------- 系统分享

    private var shareJob: Job? = null

    /**
     * 处理其它 App 通过系统分享面板传入的内容：
     * 文件 / 多文件先把 content:// 复制到私有缓存，文本按原格式存为 TXT，然后进入已配对设备选择面板。
     */
    fun handleSystemShare(ctx: Context, uris: List<Uri>, text: String?) {
        init(ctx)
        val app = ctx.applicationContext
        val hasContent = uris.isNotEmpty() || !text.isNullOrBlank()
        _state.update { it.copy(view = "home", sheet = null) }
        if (!hasContent) {
            toast("没有可分享的内容")
            return
        }
        shareJob?.cancel()
        shareJob = scope.launch {
            var waited = 0
            while (!_state.value.serviceOn && prefs?.enabled == true && waited < 4000) {
                delay(100)
                waited += 100
            }
            if (!_state.value.serviceOn) {
                toast("请先开启 Ferry 后再分享")
                return@launch
            }
            toast("正在准备分享内容…")
            val items: List<PickedPath> = if (uris.isNotEmpty()) {
                withContextIo { ShareOps.copyUris(app, uris) }
            } else {
                val saved = withContextIo { MediaOps.saveComposedText(app, text ?: "") }
                listOfNotNull(saved)
            }
            if (items.isEmpty()) {
                toast("无法读取分享内容")
                return@launch
            }
            val shareItems = items.map { ShareItem(it.path, it.name, it.size) }
            _state.update { it.copy(view = "home", sheet = SheetState.SharePicker(shareItems)) }
        }
    }

    /** 系统分享选择已配对设备后发送：只允许已配对设备，并保留待发送清单确认弹窗。 */
    fun shareTo(ctx: Context, peerId: String, items: List<ShareItem>) {
        init(ctx)
        if (_state.value.trusted.none { it.id == peerId }) {
            toast("仅支持分享给已配对设备")
            return
        }
        _state.update { it.copy(sheet = null, view = "home") }
        requestSend(ctx.applicationContext, peerId, items.map { PickedPath(it.path, it.name, it.size) })
    }

    // --------------------------------------------------------------------------------------------- 版本更新

    private fun versionNameOf(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "" }.getOrNull() ?: ""

    /** 通过 GitHub Releases API 检测最新版本。 */
    fun checkUpdate(ctx: Context) {
        init(ctx)
        val app = ctx.applicationContext
        val cur = _state.value.update
        if (cur.checking || cur.downloading) return
        val current = versionNameOf(app)
        _state.update {
            it.copy(update = it.update.copy(checking = true, checked = false, currentVersion = current, error = null))
        }
        scope.launch {
            val res = runCatching { UpdateManager.fetchLatest() }
            res.onSuccess { info ->
                val ver = UpdateManager.normalizeVersion(info.tag)
                val newer = UpdateManager.isNewer(info.tag, current)
                _state.update {
                    it.copy(
                        update = UpdateUi(
                            checked = true,
                            currentVersion = current,
                            latestVersion = ver,
                            latestName = info.name,
                            hasUpdate = newer,
                            notes = info.notes,
                            assetName = info.assetName,
                            assetUrl = info.assetUrl,
                            assetSize = info.assetSize,
                            error = if (newer && info.assetUrl.isBlank()) "最新版本未提供 APK 资源" else null,
                        )
                    )
                }
                toast(if (newer) "发现新版本 v$ver" else "当前已是最新版本")
            }.onFailure { e ->
                val msg = e.message ?: "网络错误"
                _state.update {
                    it.copy(update = it.update.copy(checking = false, checked = true, error = msg))
                }
                toast("检查更新失败：$msg")
            }
        }
    }

    /** 下载最新 Release APK 到应用私有缓存目录，并持续更新进度。 */
    fun downloadUpdate(ctx: Context) {
        val app = ctx.applicationContext
        val u = _state.value.update
        if (u.downloading || u.assetUrl.isBlank()) return
        scope.launch {
            _state.update {
                it.copy(update = it.update.copy(downloading = true, downloaded = 0L, downloadError = null))
            }
            val dir = File(app.cacheDir, "updates").apply { mkdirs() }
            val safeName = u.assetName.ifBlank { "ferry-update.apk" }.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val target = File(dir, safeName)
            try {
                var lastEmit = 0L
                UpdateManager.download(u.assetUrl, target) { done, total ->
                    val now = System.currentTimeMillis()
                    if (now - lastEmit >= 120L || (total > 0 && done >= total)) {
                        lastEmit = now
                        _state.update { s ->
                            s.copy(
                                update = s.update.copy(
                                    downloaded = done,
                                    assetSize = if (total > 0) total else s.update.assetSize,
                                )
                            )
                        }
                    }
                }
                val len = target.length()
                _state.update {
                    it.copy(
                        update = it.update.copy(
                            downloading = false,
                            downloaded = len,
                            assetSize = len.takeIf { v -> v > 0 } ?: it.update.assetSize,
                            downloadedPath = target.absolutePath,
                            downloadError = null,
                        )
                    )
                }
                toast("更新包下载完成")
            } catch (e: Exception) {
                val msg = e.message ?: "下载失败"
                _state.update {
                    it.copy(update = it.update.copy(downloading = false, downloadError = msg))
                }
                toast("下载失败：$msg")
            }
        }
    }

    /** 调起系统安装器安装已下载的 APK；未授权未知来源时先跳转授权页。 */
    fun installUpdate(ctx: Context) {
        val app = ctx.applicationContext
        val path = _state.value.update.downloadedPath
        val file = if (path.isNotBlank()) File(path) else null
        if (file == null || !file.isFile) {
            toast("安装包不存在，请重新下载")
            return
        }
        if (!app.packageManager.canRequestPackageInstalls()) {
            toast("请允许安装未知应用后重试")
            runCatching {
                app.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }.onFailure { toast("无法打开安装权限设置") }
            return
        }
        val uri = try {
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        } catch (_: Throwable) {
            toast("无法读取安装包")
            return
        }
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(i) }.onFailure { toast("无法启动安装器") }
    }

    /** SAF 回退：把选中的 content:// 文档复制到缓存后作为普通路径发送。返回复制后的文件列表。 */
    suspend fun copyUrisToCache(ctx: Context, uris: List<Uri>): List<PickedPath> = withContextIo {
        val stamp = System.currentTimeMillis()
        val out = mutableListOf<PickedPath>()
        uris.forEachIndexed { idx, uri ->
            val copied = FileOps.copyUriToCache(ctx, uri, File(ctx.cacheDir, "outbox/$stamp/$idx"))
            if (copied != null) out.add(copied)
        }
        out
    }

    suspend fun copyTreeToCache(ctx: Context, treeUri: Uri): PickedPath? = withContextIo {
        val stamp = System.currentTimeMillis()
        FileOps.copyTreeToCache(ctx, treeUri, File(ctx.cacheDir, "outbox/$stamp"))
    }

    private suspend fun <T> withContextIo(block: () -> T): T = kotlinx.coroutines.withContext(Dispatchers.IO) { block() }
}