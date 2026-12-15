package com.nonvioce.cal.parity

import org.json.JSONObject
import java.io.File

/**
 * `lib/session_store.dart` 的 Kotlin 对照实现：会话存档（定义 + 历史）。
 *
 * 写入走「临时文件 + 改名」，保证原子性：写到一半被杀不会留下半个坏存档。
 * 同一实例上的 `save()` 用锁串行化 —— 工具页/控制台会连着触发多次保存，
 * 并发写同一个临时文件会互相覆盖，改名那一步还可能失败。
 *
 * 构造时传目录而不是 Context：JVM 单测可以直接用临时目录，生产侧用
 * `SessionStore(context.filesDir)`（Dart 版用的是 ApplicationDocumentsDirectory）。
 */
class SessionStore(
    private val dir: File,
    val fileName: String = "session.json",
) {

    private val lock = Any()
    private var tmpSeq = 0

    /** 读存档。任何异常都当成「没有存档」返回 null —— 存档问题绝不能挡住启动。 */
    fun load(): JSONObject? {
        return try {
            val f = File(dir, fileName)
            if (!f.isFile) return null
            val decoded = JSONObject(f.readText(Charsets.UTF_8))
            if (decoded.optInt("version", -1) != VERSION) return null
            decoded
        } catch (e: Exception) {
            null
        }
    }

    /** 写存档。并发调用会排队（锁），后一次等前一次真正写完再开始。 */
    fun save(data: JSONObject) {
        synchronized(lock) {
            try {
                if (!dir.isDirectory && !dir.mkdirs()) return
                val target = File(dir, fileName)
                val tmp = File(
                    dir,
                    "$fileName.${System.nanoTime()}.${tmpSeq++}.tmp",
                )
                val out = JSONObject(data.toString())
                out.put("version", VERSION)
                val bytes = out.toString().toByteArray(Charsets.UTF_8)
                java.io.FileOutputStream(tmp).use { fos ->
                    fos.write(bytes)
                    fos.fd.sync()
                }
                // Android/Linux 上 rename 原子替换已存在的目标；失败时保留旧存档并清理临时文件。
                if (!tmp.renameTo(target)) tmp.delete()
            } catch (e: Exception) {
                // 与 Dart 版一致：写失败只记日志，不把异常抛给调用方。
                e.printStackTrace()
            }
        }
    }

    companion object {
        const val VERSION = 1
    }
}
