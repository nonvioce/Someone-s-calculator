package com.nonvioce.cal.tools

import com.nonvioce.cal.engine.GiacCore
import com.nonvioce.cal.engine.GiacNative
import com.nonvioce.cal.parity.SymjaScientific
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** 共享求值池超时（消息与 SymjaEngine 口径一致）。 */
class SymjaEvalTimeoutException(message: String) : IllegalStateException(message)

/**
 * 批次 60：单一 worker 线程串行调用 Giac（giac::context 非线程安全）。
 * 门面名保留 [SymjaEvalPool]，SymjaEngine 与工具层共用这一条线程。
 *
 * 批次 89：加「中毒」标记。某次求值超时后 JNI 调用仍在 native 里跑（native 线程不可安全
 * kill，中途 nativeReset 有 use-after-free 风险），此时继续往唯一 worker 塞任务只会无限堆积。
 * 标记期间新求值直接失败；等卡住的那次调用自己返回后，任务 finally 自动清标记恢复可用。
 *
 * 批次 90（review 第 1 轮）：
 *  · 置位改走 [markStuckIfRunning]：只有任务**真进了 native 且尚未结束**才标记，
 *    与任务 finally 用同一把锁，消除「任务刚好跑完却被永久误判为卡死」的竞态；
 *  · [KernelTask] 记录开始时刻与开始信号，让调用方能把**排队等待**与**实际执行**分开计时；
 *  · 清标记的唯一入口仍是任务 finally；控制台 reset / 清变量 / 读变量都走 [submitKernel]，
 *    因此这些恢复动作执行完就会自动解除卡死状态。
 */
object SymjaEvalPool {
    const val DEFAULT_TIMEOUT_MS = 15_000L

    /** 内核仍卡在上一次超时求值里时的统一提示。 */
    const val STUCK_MESSAGE = "求值内核仍在执行上一次超时的表达式；它返回后会自动恢复，期间无法求值或重置"

    @Volatile
    private var workerThread: Thread? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "giac-worker").apply {
            isDaemon = true
            workerThread = this
        }
    }

    internal val kernelExecutor: ExecutorService get() = worker

    /** 内核是否卡在上一次超时求值里（只读；由 [markStuck] / [markStuckIfRunning] / 任务 finally 维护）。 */
    @Volatile
    var kernelStuck = false
        private set

    internal fun markStuck() {
        kernelStuck = true
    }

    /**
     * 已提交到内核线程的任务句柄。
     * [started] / [startedAtNanos] / [startedLatch] 让调用方区分「还在排队」与「真在执行」；
     * [finished] 与 [markStuckIfRunning] 一起消除误判竞态。
     */
    internal class KernelTask<T> {
        lateinit var future: Future<T>
        val started = AtomicBoolean(false)
        val startedAtNanos = AtomicLong(0L)
        val startedLatch = CountDownLatch(1)
        val finished = AtomicBoolean(false)
    }

    /** 提交到内核线程；任务结束（无论成败）即视为内核已空闲，清掉中毒标记。 */
    internal fun <T> submitKernel(block: () -> T): KernelTask<T> {
        val task = KernelTask<T>()
        task.future = worker.submit<T> {
            task.started.set(true)
            task.startedAtNanos.set(System.nanoTime())
            task.startedLatch.countDown()
            try {
                block()
            } finally {
                synchronized(task) { task.finished.set(true) }
                if (kernelStuck) kernelStuck = false
            }
        }
        return task
    }

    /** 只有任务真进了 native 且尚未结束时才标记内核卡死（与任务 finally 共用同一把锁）。 */
    internal fun markStuckIfRunning(task: KernelTask<*>) {
        synchronized(task) {
            if (task.started.get() && !task.finished.get()) kernelStuck = true
        }
    }

    private fun onWorker(): Boolean = Thread.currentThread() === workerThread

    internal fun resetKernelEvaluator() {
        if (onWorker()) {
            GiacNative.nativeReset()
            return
        }
        // 批次 94：原先是无超时 get()，内核卡死时调用线程会永久阻塞（主线程调用即 ANR）。
        val task = submitKernel { GiacNative.nativeReset() }
        try {
            task.future.get(DEFAULT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            task.future.cancel(true)
            markStuckIfRunning(task)
            throw SymjaEvalTimeoutException("重置内核超时（${DEFAULT_TIMEOUT_MS}ms）")
        } catch (e: ExecutionException) {
            throw e.cause ?: e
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
            markStuckIfRunning(task)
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
