package com.nonvioce.cal.parity

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 一条会话历史：成功有 [text]（近似/精确结果），失败条目 [text] 为 null；[tex] 可选（批次 13 历史 LaTeX）。 */
data class SessionHistoryEntry(
    val input: String,
    val text: String?,
    val ms: Long = 0,
    val tex: String? = null,
) {
    val ok: Boolean get() = text != null
}

/**
 * 会话历史存档（批次 5 接线）。
 *
 * 口径照 Dart 版：
 *  · 存档文件仍是 `session.json`（[SessionStore] 原子临时文件 + 改名）；
 *  · 历史最多 [maxHistory] 条，超出从最旧开始淘汰（SymjaSession.maxHistory = 200）；
 *  · 落盘只写有结果的条目，字段 `input / text / ms`，外加 `defs` 列表
 *    （对应 console_page.dart `_persist`）；
 *  · 启动恢复时把存档历史读回，并再次按上限裁剪；损坏/版本不符的文件按空存档处理。
 */
class SessionHistoryStore(
    private val store: SessionStore,
    val maxHistory: Int = MAX_HISTORY,
) {
    private val entries = mutableListOf<SessionHistoryEntry>()
    private val defs = mutableListOf<String>()
    private var defsLoaded = false
    private val writeLock = Any()

    @Synchronized
    fun history(): List<SessionHistoryEntry> = entries.toList()

    /** 存档里保存的会话定义（批次 32：供后台回灌 SymjaEngine.importDefsSync）。 */
    @Synchronized
    fun savedDefs(): List<String> {
        if (!defsLoaded) loadDefsLocked()
        return defs.toList()
    }

    private fun loadDefsLocked() {
        defs.clear()
        val arr = store.load()?.optJSONArray("defs")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val d = arr.optString(i, "")
                if (d.isNotEmpty()) defs.add(d)
            }
        }
        defsLoaded = true
    }

    private fun readDefsFromLocked(data: JSONObject?) {
        defs.clear()
        val arr = data?.optJSONArray("defs")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val d = arr.optString(i, "")
                if (d.isNotEmpty()) defs.add(d)
            }
        }
        defsLoaded = true
    }

    /** 读存档恢复历史。任何损坏都当作空历史，不抛异常。 */
    @Synchronized
    fun load(): List<SessionHistoryEntry> {
        entries.clear()
        val data = store.load()
        readDefsFromLocked(data)
        if (data != null) {
            val arr = data.optJSONArray("history") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (!o.has("input") || o.isNull("input")) continue
                val text = if (o.has("text") && !o.isNull("text")) {
                    o.optString("text")
                } else {
                    null
                }
                if (text == null) continue
                val input = o.optString("input")
                if (input.isEmpty()) continue
                val tex = if (o.has("tex") && !o.isNull("tex")) {
                    o.optString("tex").takeIf { it.isNotEmpty() }
                } else {
                    null
                }
                entries.add(SessionHistoryEntry(input, text, o.optLong("ms", 0L), tex))
            }
        }
        trim()
        return history()
    }

    /** 追加一条历史（不立即落盘；由调用方在命令结束后统一 [save]）。 */
    @Synchronized
    fun record(input: String, text: String?, ms: Long = 0, tex: String? = null) {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return
        entries.add(SessionHistoryEntry(trimmed, text, ms, tex))
        trim()
    }

    @Synchronized
    fun clearHistory() {
        entries.clear()
    }

    /**
     * 按 Dart `_persist` 的 schema 落盘：{version(由 SessionStore 补), defs, history}。
     * [defs] 为 null 时保留内存/磁盘上已有的 defs，避免调用方未传时把定义清空。
     */
    fun save(defs: List<String>? = null) {
        // writeLock 覆盖「构建快照 + 写盘」整段，保证并发 save 时旧快照不会后写覆盖新快照。
        synchronized(writeLock) {
            val payload = synchronized(this) {
                trim()
                val history = JSONArray()
                for (e in entries) {
                    if (e.text == null) continue
                    val obj = JSONObject()
                        .put("input", e.input)
                        .put("text", e.text)
                        .put("ms", e.ms)
                    // 旧存档保持 {input,text,ms} 三键；有 TeX 时追加可选 tex 字段。
                    e.tex?.takeIf { it.isNotEmpty() }?.let { obj.put("tex", it) }
                    history.put(obj)
                }
                val defsArray = when {
                    defs != null -> {
                        this.defs.clear()
                        this.defs.addAll(defs)
                        defsLoaded = true
                        JSONArray(defs)
                    }
                    else -> {
                        if (!defsLoaded) loadDefsLocked()
                        JSONArray(this.defs)
                    }
                }
                JSONObject()
                    .put("defs", defsArray)
                    .put("history", history)
            }
            store.save(payload)
        }
    }

    @Synchronized
    private fun trim() {
        while (entries.size > maxHistory) entries.removeAt(0)
    }

    companion object {
        const val MAX_HISTORY = 200

        @Volatile
        private var sharedInstance: SessionHistoryStore? = null

        /**
         * 进程级共享实例：主计算页与控制台写同一个 session.json，各自持有独立实例会
         * 用旧内存快照互相覆盖（丢控制台条目 / 清掉历史）。首次创建时从磁盘恢复。
         */
        fun shared(filesDir: File, fileName: String = "session.json"): SessionHistoryStore =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: SessionHistoryStore(SessionStore(filesDir, fileName))
                    .also {
                        it.load()
                        sharedInstance = it
                    }
            }
    }
}
