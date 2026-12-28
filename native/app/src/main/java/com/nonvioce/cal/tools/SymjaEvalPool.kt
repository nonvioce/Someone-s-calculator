package com.nonvioce.cal.tools

import com.nonvioce.cal.engine.GiacCore
import com.nonvioce.cal.engine.GiacNative
import com.nonvioce.cal.parity.SymjaScientific
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** 共享求值池超时（消息与 SymjaEngine 口径一致）。 */
class SymjaEvalTimeoutException(message: String) : IllegalStateException(message)

/**
 * 批次 60：单一 worker 线程串行调用 Giac（giac::context 非线程安全）。
 * 门面名保留 [SymjaEvalPool]，SymjaEngine 与工具层共用这一条线程。
 *
 * 批次 89：加「中毒」标记。某次求值超时后 JNI 调用仍在 native 里跑（native 线程不可安全
 * kill，中途 nativeReset 有 use-after-free 风险），此时继续往唯一 worker 塞任务只会无限堆积。
 * 标记期间新任务直接失败；等卡住的那次调用自己返回后，任务 finally 自动清标记恢复可用。
 */
object SymjaEvalPool {
    const val DEFAULT_TIMEOUT_MS = 15_000L

    /** 内核仍卡在上一次超时求值里时的统一提示。 */
    const val STUCK_MESSAGE = "求值内核仍在执行上一次超时的表达式，请稍后重试或在控制台执行 reset"

    @Volatile
    private var workerThread: Thread? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "giac-worker").apply {
            isDaemon = true
            workerThread = this
        }
    }

    internal val kernelExecutor: ExecutorService get() = worker

    /** 内核是否卡在上一次超时求值里（只读；由 [markStuck] / 任务 finally 维护）。 */
    @Volatile
    var kernelStuck = false
        private set

    internal fun markStuck() {
        kernelStuck = true
    }

    /** 已提交到内核线程的任务句柄：[started] 用来区分「排队中就被取消」与「真进了 native」。 */
    internal class KernelTask<T>(val future: Future<T>, val started: AtomicBoolean)

    /** 提交到内核线程；任务结束（无论成败）即视为内核已空闲，清掉中毒标记。 */
    internal fun <T> submitKernel(block: () -> T): KernelTask<T> {
        val started = AtomicBoolean(false)
        val future = worker.submit<T> {
            started.set(true)
            try {
                block()
            } finally {
                if (kernelStuck) kernelStuck = false
            }
        }
        return KernelTask(future, started)
    }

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
        if (kernelStuck) throw SymjaEvalTimeoutException(STUCK_MESSAGE)
        val task = submitKernel(block)
        return try {
            task.future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            task.future.cancel(true)
            // 只有真进了 native 才算内核被占住；排队中就被取消的任务不会留下残留调用。
            if (task.started.get()) markStuck()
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

    /** 结果文本转 TeX（失败 null）。 */
    fun latex(expr: String, timeoutMs: Long = DEFAULT_TIMEOUT_MS): String? =
        try {
            onKernel(timeoutMs) { GiacCore.latexOf(expr) }
        } catch (t: Throwable) {
            null
        }
}
