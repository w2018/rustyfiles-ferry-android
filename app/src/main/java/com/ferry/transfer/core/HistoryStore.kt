package com.ferry.transfer.core

import android.content.Context
import com.ferry.transfer.data.TransferRecord
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 传输历史持久化：filesDir/ferry_history.json，最新在前，最多保留 [MAX] 条。 */
object HistoryStore {
    const val MAX = 200
    private const val FILE_NAME = "ferry_history.json"

    fun load(ctx: Context): List<TransferRecord> {
        val f = File(ctx.filesDir, FILE_NAME)
        if (!f.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            (0 until arr.length()).mapNotNull { i -> runCatching { parse(arr.getJSONObject(i)) }.getOrNull() }
        }.getOrDefault(emptyList()).take(MAX)
    }

    fun save(ctx: Context, list: List<TransferRecord>) {
        val arr = JSONArray()
        list.take(MAX).forEach { arr.put(toJson(it)) }
        val f = File(ctx.filesDir, FILE_NAME)
        val tmp = File(ctx.filesDir, "$FILE_NAME.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    private fun toJson(r: TransferRecord): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("ts", r.ts)
        put("outgoing", r.outgoing)
        put("peer_id", r.peerId)
        put("peer_name", r.peerName)
        put("items", r.itemsText)
        put("total", r.totalBytes)
        put("status", r.status)
        put("error", r.error ?: JSONObject.NULL)
        put("paths", JSONArray(r.paths))
        put("saved_to", r.savedTo)
    }

    private fun parse(o: JSONObject): TransferRecord {
        val paths = mutableListOf<String>()
        o.optJSONArray("paths")?.let { a -> for (i in 0 until a.length()) paths.add(a.optString(i)) }
        return TransferRecord(
            id = o.optString("id"),
            ts = o.optLong("ts"),
            outgoing = o.optBoolean("outgoing"),
            peerId = o.optString("peer_id"),
            peerName = o.optString("peer_name"),
            itemsText = o.optString("items", "文件"),
            totalBytes = o.optLong("total"),
            status = o.optString("status", "ok"),
            error = if (o.isNull("error")) null else o.optString("error"),
            paths = paths,
            savedTo = o.optString("saved_to"),
        )
    }
}