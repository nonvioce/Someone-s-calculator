package com.nonvioce.cal

import android.util.Log
import com.nonvioce.cal.engine.GiacCore
import com.nonvioce.cal.engine.GiacException
import com.nonvioce.cal.parity.SymjaApproxFormatter
import com.nonvioce.cal.parity.SymjaMode
import com.nonvioce.cal.parity.SymjaScientific
import com.nonvioce.cal.parity.preserveImaginaryPowerInTex
import com.nonvioce.cal.parity.preserveNegativeSignInTex
import com.nonvioce.cal.tools.SymjaEvalPool
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.regex.Matcher

/**
 * 引擎门面（批次 60：内部换成 Giac，类名保留以免工具/UI 大改）。
 *
 * 所有求值在 [SymjaEvalPool] 的唯一 worker 线程串行执行；会话变量/函数定义
 * 由 Giac JNI 侧持久上下文维护。
 */
object SymjaEngine {

    private const val TAG = "SymjaEngine"
    private const val TIMEOUT_MS = 15_000L
    private const val PREVIEW_TIMEOUT_MS = 3_000L
    private const val IMPORT_TIMEOUT_MS = 5_000L
    private const val MAX_SESSION_CHARS = 1_000_000
    private const val TEX_MAX_TEXT = 2000
    private const val APPROX_DIGITS = AppSettings.DEFAULT_APPROX_DIGITS

    private val worker: ExecutorService get() = SymjaEvalPool.kernelExecutor
    private val integerLiteral = Regex("^-?\\d+$")
    private var lastOutput: String? = null
    private val previewToken = AtomicLong(0L)
    private val percent = Regex("(?<![A-Za-z0-9_])%(?![A-Za-z0-9_])")

    data class Result(
        val ok: Boolean,
        val text: String? = null,
        val tex: String? = null,
        val error: String? = null,
        val elapsedMs: Long = 0,
    )

    fun evaluateAsync(
        expr: String,
        approximate: Boolean,
        preview: Boolean,
        approxDigits: Int = APPROX_DIGITS,
        callback: (Result) -> Unit,
    ) {
        val token = previewToken.incrementAndGet()
        worker.execute {
            if (preview && token != previewToken.get()) return@execute
            Thread.interrupted()
            val timeoutMs = if (preview) PREVIEW_TIMEOUT_MS else TIMEOUT_MS
            val result = try {
                evaluateBlocking(expr, approximate, preview, approxDigits, timeoutMs)
            } catch (t: Throwable) {
                failure(t)
            }
            if (preview && token != previewToken.get()) return@execute
            invokeCallback(callback, result)
        }
    }

    private inline fun <T> invokeCallback(callback: (T) -> Unit, value: T) {
        try {
            callback(value)
        } catch (t: Throwable) {
            Log.e(TAG, "回调失败", t)
        }
    }

    private fun evaluateBlocking(
        expr: String,
        approximate: Boolean,
        preview: Boolean,
        approxDigits: Int = APPROX_DIGITS,
        timeoutMs: Long = TIMEOUT_MS,
    ): Result {
        val prepared = SymjaScientific.normalize(
            lastOutput?.let {
                percent.replace(expr, Matcher.quoteReplacement("($it)"))
            } ?: expr,
        )
        val t0 = System.nanoTime()
        val exact = evalOnce(prepared)
        val result = if (exact.ok && !integerLiteral.matches(exact.text.orEmpty().trim())) {
            SymjaMode.twoStage(
                expr = prepared,
                approximate = approximate,
                digits = approxDigits,
                evalExact = { exact },
                evalApprox = { command -> evalApproxOnce(command, approxDigits) },
                textOf = { it.text.orEmpty() },
            )
        } else {
            exact
        }
        if (!preview && result.text != null) lastOutput = result.text
        val elapsed = (System.nanoTime() - t0) / 1_000_000
        return result.copy(elapsedMs = elapsed)
    }

    private fun evalOnce(command: String): Result {
        return try {
            val text = GiacCore.evaluateExact(command)
            val tex = if (text.length > TEX_MAX_TEXT) {
                null
            } else {
                GiacCore.latexOf(text)?.let {
                    preserveImaginaryPowerInTex(text, preserveNegativeSignInTex(text, it))
                }
            }
            Result(ok = true, text = text, tex = tex)
        } catch (e: GiacException) {
            Result(ok = false, error = e.message ?: "求值失败")
        } catch (t: Throwable) {
            failure(t)
        }
    }

    private fun evalApproxOnce(command: String, digits: Int): Result {
        return try {
            val text = GiacCore.evaluateExact(command)
            val formatted = SymjaApproxFormatter.format(text, digits) ?: text
            Result(ok = true, text = formatted, tex = null)
        } catch (e: GiacException) {
            Result(ok = false, error = e.message ?: "近似失败")
        }
    }

    private fun failure(t: Throwable): Result {
        Log.e(TAG, "Giac 求值失败", t)
        val sb = StringBuilder()
        var c: Throwable? = t
        var depth = 0
        while (c != null && depth < 6) {
            if (depth > 0) sb.append("\n   ⟵ ")
            sb.append(c.javaClass.simpleName)
            c.message?.let { sb.append(": ").append(it) }
            c = c.cause
            depth++
        }
        return Result(ok = false, error = sb.toString())
    }

    // ------------------------------------------------------------------ 控制台支持

    fun clearVariableAsync(name: String, callback: (Result) -> Unit) {
        previewToken.incrementAndGet()
        worker.execute {
            Thread.interrupted()
            val result = try {
                GiacCore.clearVariable(name)
                Result(ok = true)
            } catch (t: Throwable) {
                failure(t)
            }
            invokeCallback(callback, result)
        }
    }

    fun clearAllAsync(callback: (Result) -> Unit) {
        previewToken.incrementAndGet()
        worker.execute {
            Thread.interrupted()
            val result = try {
                GiacCore.clearAll()
                Result(ok = true)
            } catch (t: Throwable) {
                failure(t)
            }
            if (result.ok) lastOutput = null
            invokeCallback(callback, result)
        }
    }

    fun variablesAsync(callback: (List<Pair<String, String>>) -> Unit) {
        worker.execute {
            Thread.interrupted()
            val out = try {
                GiacCore.variables()
            } catch (t: Throwable) {
                Log.w(TAG, "读取变量列表失败，按空处理", t)
                emptyList()
            }
            invokeCallback(callback, out)
        }
    }

    // ------------------------------------------------------------------ 同步入口（工具层共用）

    fun evaluateSync(expr: String, timeoutMs: Long = TIMEOUT_MS): String {
        val f = worker.submit<String> {
            Thread.interrupted()
            try {
                GiacCore.evaluateExact(SymjaScientific.normalize(expr))
            } catch (e: GiacException) {
                "Error: " + (e.message ?: "求值失败")
            } catch (t: Throwable) {
                "Error: " + (failure(t).error ?: t.toString())
            }
        }
        return try {
            f.get(timeoutMs + 5_000, TimeUnit.MILLISECONDS)
        } catch (t: Throwable) {
            "Error: " + t.javaClass.simpleName
        }
    }

    fun plotSync(expr: String, timeoutMs: Long = TIMEOUT_MS): String = evaluateSync(expr, timeoutMs)

    fun variablesSync(): String {
        val f = worker.submit<String> {
            Thread.interrupted()
            try {
                GiacCore.variables().joinToString("\n") { (n, v) -> "$n = $v" }
            } catch (t: Throwable) {
                "Error: " + (failure(t).error ?: t.toString())
            }
        }
        return try {
            f.get(10, TimeUnit.SECONDS)
        } catch (t: Throwable) {
            "Error: " + t.javaClass.simpleName
        }
    }

    // ------------------------------------------------------------------ 会话 defs 导出 / 恢复

    fun exportDefsSync(): List<String> {
        val future = try {
            worker.submit<List<String>> {
                Thread.interrupted()
                GiacCore.exportDefs()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "导出会话定义失败", t)
            return emptyList()
        }
        return try {
            val defs = future.get(10, TimeUnit.SECONDS)
            var total = 0
            val out = ArrayList<String>()
            for (d in defs) {
                if (total + d.length > MAX_SESSION_CHARS) continue
                total += d.length
                out.add(d)
            }
            out
        } catch (t: Throwable) {
            future.cancel(false)
            Log.w(TAG, "等待会话定义导出超时", t)
            emptyList()
        }
    }

    fun importDefsSync(defs: List<String>): Pair<Int, List<String>> {
        if (defs.isEmpty()) return 0 to emptyList()
        val future = try {
            worker.submit<Pair<Int, List<String>>> {
                Thread.interrupted()
                GiacCore.importDefs(defs)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "提交会话定义恢复失败", t)
            return 0 to defs.map { "$it  ⟵ ${t.javaClass.simpleName}" }
        }
        return try {
            future.get()
        } catch (t: Throwable) {
            future.cancel(false)
            Log.w(TAG, "等待会话定义恢复失败", t)
            0 to defs.map { "$it  ⟵ ${t.javaClass.simpleName}" }
        }
    }
}
