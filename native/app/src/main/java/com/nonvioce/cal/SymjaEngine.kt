package com.nonvioce.cal

import android.util.Log
import org.matheclipse.core.basic.Config
import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory
import org.matheclipse.core.interfaces.IExpr
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.regex.Matcher

/**
 * Symja 直连层（不再走 MethodChannel）。
 *
 * 两条硬约束沿用 main 的 SymjaBridge：
 *  1. ExprEvaluator / EvalEngine **非线程安全**，所有求值必须在一条专用线程上串行；
 *  2. evaluator 的构造也放在工作线程（`by lazy` 首次访问 == 首次求值 == 在 worker 上）。
 *
 * 批次 0 的已知简化：
 *  · 「近似」直接求 `N[expr, 15]`，而不是 main 的「先精确、仅数值结果再近似」；
 *    符号结果在近似模式下的语义差异记在 docs/ARCHITECTURE.md，批次 1 补齐。
 *  · TeX 只生成字符串、不渲染（渲染在批次 1 的自绘 Canvas）。
 */
object SymjaEngine {

    private const val TAG = "SymjaEngine"
    private const val TIMEOUT_MS = 15_000L
    private const val APPROX_DIGITS = 15

    init {
        Config.FILESYSTEM_ENABLED = true
    }

    private val worker: ExecutorService =
        Executors.newSingleThreadExecutor { r -> Thread(r, "symja-worker") }

    private val evaluator: ExprEvaluator by lazy { ExprEvaluator(false, 100.toShort()) }
    private val texFactory: TeXFormFactory by lazy { TeXFormFactory() }

    /** 上一次「用户可见」的求值结果，供 `%`（ANS）使用。只在 worker 线程读写。 */
    private var lastOutput: String? = null

    private val percent = Regex("(?<![A-Za-z0-9_])%(?![A-Za-z0-9_])")

    data class Result(
        val ok: Boolean,
        val text: String? = null,
        val tex: String? = null,
        val error: String? = null,
        val elapsedMs: Long = 0,
    )

    /**
     * 异步求值；[callback] 在 **worker 线程**回调，调用方自行 post 到主线程。
     * [preview] 为 true 时不更新 `%`（实时预览不该顶掉 ANS）。
     */
    fun evaluateAsync(
        expr: String,
        approximate: Boolean,
        preview: Boolean,
        callback: (Result) -> Unit,
    ) {
        worker.execute {
            val result = try {
                evaluateBlocking(expr, approximate, preview)
            } catch (t: Throwable) {
                failure(t)
            }
            callback(result)
        }
    }

    private fun evaluateBlocking(expr: String, approximate: Boolean, preview: Boolean): Result {
        val prepared = lastOutput?.let {
            percent.replace(expr, Matcher.quoteReplacement("($it)"))
        } ?: expr

        val command = if (approximate) "N[$prepared, $APPROX_DIGITS]" else prepared

        val t0 = System.nanoTime()
        val value: IExpr? = evaluator.evaluateWithTimeout(
            command, TIMEOUT_MS, TimeUnit.MILLISECONDS, true, null,
        )
        val elapsed = (System.nanoTime() - t0) / 1_000_000

        if (value == null) {
            return Result(
                ok = false,
                error = "求值超时或被取消（${TIMEOUT_MS}ms）",
                elapsedMs = elapsed,
            )
        }

        val text = value.toString()
        if (!preview) lastOutput = text
        return Result(ok = true, text = text, tex = toTex(value), elapsedMs = elapsed)
    }

    /** 用 TeXFormFactory 直接转换，零副作用（不要用 evaluate(TeXForm[..])，会覆盖 `%`）。 */
    private fun toTex(expr: IExpr): String? = try {
        val sb = StringBuilder()
        if (texFactory.convert(sb, expr)) sb.toString() else null
    } catch (t: Throwable) {
        Log.w(TAG, "TeX 生成失败，退回纯文本", t)
        null
    }

    private fun failure(t: Throwable): Result {
        Log.e(TAG, "Symja 求值失败", t)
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
        var root: Throwable? = t
        while (root?.cause != null) root = root.cause
        root?.stackTrace?.firstOrNull {
            it.className.startsWith("org.matheclipse") || it.className.startsWith("org.apache")
        }?.let { sb.append("\n   at ").append(it) }
        return Result(ok = false, error = sb.toString())
    }
}
