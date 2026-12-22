package com.nonvioce.cal.tools

import com.nonvioce.cal.engine.SymEngineCore
import com.nonvioce.cal.engine.SymEngineException
import com.nonvioce.cal.engine.SymEngineNative
import com.nonvioce.cal.parity.SymjaScientific
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** 共享求值池超时（消息与 SymjaEngine 口径一致）。 */
class SymjaEvalTimeoutException(message: String) : IllegalStateException(message)

/**
 * 批次 52：工具层共享求值池（内部已换成 SymEngine 门面）。
 *
 * 约定：
 *  · 单线程 worker，所有 SymEngine JNI 调用与会话状态串行；
 *  · 每次求值带超时，超时抛 [SymjaEvalTimeoutException]；
 *  · worker 线程设为 daemon，进程/单测 JVM 退出不被拖住；
 *  · 与 SymjaEngine 共享同一 worker 与同一份会话状态（[SymEngineCore]）。
 */
object SymjaEvalPool {
    const val DEFAULT_TIMEOUT_MS = 15_000L

    @Volatile
    private var workerThread: Thread? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "symengine-tools-worker").apply {
            isDaemon = true
            workerThread = this
        }
    }

    internal val kernelExecutor: ExecutorService get() = worker

    private fun onWorker(): Boolean = Thread.currentThread() === workerThread

    private fun <T> runOnWorker(timeoutMs: Long, block: () -> T): T {
        if (onWorker()) return block()
        val future = worker.submit<T> { block() }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(false)
            Thread.interrupted()
            throw SymjaEvalTimeoutException("求值超时（${timeoutMs}ms）")
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    /** 求值一次精确表达式；失败抛 [SymEngineException]，超时抛 [SymjaEvalTimeoutException]。 */
    fun evaluate(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String =
        runOnWorker(timeoutMs) {
            SymEngineCore.evaluateExact(SymjaScientific.normalize(expr))
        }

    /** 超时返回 null（PlotSampler 等调用方自行映射为可读错误）。 */
    fun evaluateWithTimeout(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String? =
        try {
            evaluate(expr, timeoutMs)
        } catch (e: SymjaEvalTimeoutException) {
            null
        }

    /**
     * 近似求值（批次 54）：先走完整翻译/适配层（支持 With/Table/Round 等），
     * 若得到的是精确表达式（如 `1/3`、`sqrt(2)`）再在 SymEngine 侧 evalf。
     */
    fun evaluateApprox(
        expr: String,
        digits: Int,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): String = runOnWorker(timeoutMs) {
        val normalized = SymjaScientific.normalize(expr)
        val evaluated = try {
            SymEngineCore.evaluateExact(normalized)
        } catch (_: Exception) {
            null
        }
        val raw = when {
            evaluated == null -> SymEngineCore.evalfExpression(normalized, digits)
            isPlainNumber(evaluated) -> evaluated
            else -> runCatching { SymEngineCore.evalfExpression(evaluated, digits) }
                .getOrElse { SymEngineCore.evalfExpression(normalized, digits) }
        }
        val cleaned = cleanedNumber(raw)
        val d = cleaned?.toDoubleOrNull()
        if (d != null && d.isFinite()) ExactApproxFormatter.decimal(d, digits) else raw
    }

    private val PLAIN_NUMBER =
        Regex("^[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?$")

    private fun isPlainNumber(text: String): Boolean = PLAIN_NUMBER.matches(text.trim())

    private fun cleanedNumber(raw: String): String? {
        val t = raw.trim()
        if (PLAIN_NUMBER.matches(t)) return t
        if (t.contains("*^")) {
            val fixed = t.replace("*^", "e")
            if (PLAIN_NUMBER.matches(fixed)) return fixed
        }
        val frac = Regex("^([+-]?\\d+)/(\\d+)$").matchEntire(t)
        if (frac != null) {
            val den = frac.groupValues[2].toDoubleOrNull() ?: return null
            val num = frac.groupValues[1].toDoubleOrNull() ?: return null
            if (den == 0.0) return null
            return (num / den).toString()
        }
        return null
    }

    /** 已经是 SymEngine 语法的标量表达式直接求值（工具层展开后的中间结果）。 */
    fun evaluateSymEngine(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String =
        runOnWorker(timeoutMs) {
            SymEngineCore.callNative { SymEngineNative.nativeEval(expr) }
        }

    /** 结果文本的 TeX（SymEngine latex；失败返回 null）。 */
    fun latexOf(resultText: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String? =
        try {
            runOnWorker(timeoutMs) { SymEngineCore.latexOf(resultText) }
        } catch (e: SymjaEvalTimeoutException) {
            null
        }
}
