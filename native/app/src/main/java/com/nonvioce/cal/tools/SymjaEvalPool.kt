package com.nonvioce.cal.tools

import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.interfaces.IExpr
import com.nonvioce.cal.parity.SymjaScientific
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 共享求值池超时（消息与 SymjaEngine 口径一致）。 */
class SymjaEvalTimeoutException(message: String) : IllegalStateException(message)

/**
 * 批次 29：工具层共享的 Symja 求值池。
 *
 * 背景：工具页面（SymjaToolEval / ExactApproxFormatter / PlotSampler / ToolChartData）
 * 之前每个方法都 `ExprEvaluator(...)` 新建一个内核，既贵又容易在后台线程里留下
 * 互不可见的状态；超时也没有统一接上。
 *
 * 约定：
 *  · 单线程 worker + 单个 ExprEvaluator（ExprEvaluator 非线程安全），所有工具求值串行；
 *  · 每次求值都走 `evaluateWithTimeout`，超时重置求值器并抛出
 *    [SymjaEvalTimeoutException]（继承 IllegalStateException，保持旧文案）；
 *  · worker 线程设为 daemon，进程/单测 JVM 退出不被拖住；
 *  · 同一个 worker 线程内重入调用直接复用当前求值器，避免自锁。
 */
object SymjaEvalPool {
    const val DEFAULT_TIMEOUT_MS = 15_000L

    @Volatile
    private var workerThread: Thread? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "symja-tools-worker").apply {
            isDaemon = true
            workerThread = this
        }
    }

    /** 批次 32：SymjaEngine 与工具层共用这唯一一条求值线程与唯一一个 ExprEvaluator。 */
    internal val kernelExecutor: ExecutorService get() = worker

    private fun onWorker(): Boolean = Thread.currentThread() === workerThread

    @Volatile
    private var evaluatorRef: ExprEvaluator? = null

    private fun evaluator(): ExprEvaluator =
        evaluatorRef ?: ExprEvaluator(false, 100.toShort()).also { evaluatorRef = it }

    /** 超时后旧求值可能仍在变异共享状态：丢弃当前求值器，下次重建。 */
    private fun resetEvaluator() {
        evaluatorRef = null
        Thread.interrupted()
    }

    /** 仅允许在共享 worker 线程上调用；SymjaEngine 经此复用同一个 evaluator。 */
    internal fun kernelEvaluator(): ExprEvaluator = evaluator()

    internal fun resetKernelEvaluator() = resetEvaluator()

    /** 在共享 worker 上执行 [block]；已在 worker 上（含 SymjaEngine 任务/重入）直接执行。 */
    fun <T> withEvaluator(block: (ExprEvaluator) -> T): T {
        if (onWorker()) return block(evaluator())
        try {
            return worker.submit<T> { block(evaluator()) }.get()
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    /** 在当前 worker 上跑一次带超时求值；超时重置求值器并抛 [SymjaEvalTimeoutException]。 */
    fun evaluateOn(
        evaluator: ExprEvaluator,
        expr: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): IExpr {
        val value = evaluator.evaluateWithTimeout(
            SymjaScientific.normalize(expr), timeoutMs, TimeUnit.MILLISECONDS, true, null,
        )
        // Symja 3.2.0 的真实超时返回的是 S.$Aborted（不是 null）；null 仅代表解析失败/空输入。
        if (value == null || value.toString() == "\$Aborted") {
            resetEvaluator()
            throw SymjaEvalTimeoutException("求值超时（${timeoutMs}ms）")
        }
        return value
    }

    fun evaluate(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): IExpr =
        withEvaluator { ev -> evaluateOn(ev, expr, timeoutMs) }

    /** 超时返回 null（PlotSampler 等调用方自行映射为可读错误）。 */
    fun evaluateWithTimeout(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): IExpr? =
        try {
            evaluate(expr, timeoutMs)
        } catch (e: SymjaEvalTimeoutException) {
            null
        }
}
