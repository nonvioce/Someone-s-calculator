package com.nonvioce.cal.tools

import com.nonvioce.cal.engine.GiacCore
import com.nonvioce.cal.engine.GiacNative
import com.nonvioce.cal.parity.SymjaScientific
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** 共享求值池超时（消息与 SymjaEngine 口径一致）。 */
class SymjaEvalTimeoutException(message: String) : IllegalStateException(message)

/**
 * 批次 60：单一 worker 线程串行调用 Giac（giac::context 非线程安全）。
 * 门面名保留 [SymjaEvalPool]，SymjaEngine 与工具层共用这一条线程。
 */
object SymjaEvalPool {
    const val DEFAULT_TIMEOUT_MS = 15_000L

    @Volatile
    private var workerThread: Thread? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "giac-worker").apply {
            isDaemon = true
            workerThread = this
        }
    }

    internal val kernelExecutor: ExecutorService get() = worker

    private fun onWorker(): Boolean = Thread.currentThread() === workerThread

    internal fun resetKernelEvaluator() {
        if (onWorker()) {
            GiacNative.nativeReset()
        } else {
            worker.submit { GiacNative.nativeReset() }.get()
        }
    }

    /** 在共享 worker 上执行 [block]（已在 worker 上直接执行），带超时。 */
    fun <T> onKernel(timeoutMs: Long = DEFAULT_TIMEOUT_MS, block: () -> T): T {
        if (onWorker()) return block()
        val future = worker.submit<T> { block() }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            future.cancel(true)
            throw SymjaEvalTimeoutException("求值超时（${timeoutMs}ms）")
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    /** 求值并返回 Giac 的文本结果；失败/超时抛异常。 */
    fun evaluate(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String =
        onKernel(timeoutMs) {
            GiacCore.evaluateExact(SymjaScientific.normalize(expr))
        }

    /** 超时返回 null（PlotSampler 等调用方自行映射为可读错误）。 */
    fun evaluateWithTimeout(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String? =
        try {
            evaluate(expr, timeoutMs)
        } catch (e: SymjaEvalTimeoutException) {
            null
        }

    /** 结果文本转 TeX（失败 null）。 */
    fun latex(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String? =
        try {
            onKernel(timeoutMs) { GiacCore.latexOf(expr) }
        } catch (t: Throwable) {
            null
        }
}
