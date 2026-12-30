package com.nonvioce.cal.tools

/**
 * 单线程后台任务执行器：排队区只保留最新一条任务（旧的排队任务被覆盖丢弃）。
 *
 * 工具页快速切模式/改参数/重复点计算时会连续提交重算；旧排队任务已没有渲染价值，
 * 合并后只跑最新一次，避免队列堆积。正在执行的任务不打断（Symja 求值超时由共享
 * 求值池兜底），生命周期结束时由 [close] 回收。
 */
class CoalescingTaskRunner(
    private val name: String,
) : AutoCloseable {
    private val lock = Object()
    private var pending: Runnable? = null
    private var running = false
    private var closed = false

    private var thread: Thread = newThread()

    private fun newThread(): Thread = Thread({ loop() }, name).apply {
        isDaemon = true
        start()
    }

    /**
     * 批次 93：close 之后线程已退出，重新 attach 时需要重建线程（否则 submit 会被静默丢弃）。
     * 批次 94：必须等旧线程真正退出再重建——若先把 closed 改回 false，旧线程会回到 wait 而不退出，
     * 与新线程并存（两个 worker + isBusy 撒谎）。
     */
    fun reopen() {
        val old: Thread
        synchronized(lock) {
            if (!closed) return
            old = thread
        }
        old.interrupt()
        runCatching { old.join(1000) }
        synchronized(lock) {
            if (!closed) return
            closed = false
            pending = null
            running = false
            thread = newThread()
        }
    }

    /** 提交新任务；若已有排队未开始的任务，用新任务替换它。 */
    fun submit(task: Runnable) {
        synchronized(lock) {
            if (closed) return
            pending = task
            lock.notifyAll()
        }
    }

    fun isBusy(): Boolean = synchronized(lock) { running || pending != null }

    /** 等当前与排队任务都结束；超时返回 false（测试/诊断用）。 */
    fun awaitIdle(timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        synchronized(lock) {
            while (running || pending != null) {
                val leftNs = deadline - System.nanoTime()
                if (leftNs <= 0L) return false
                try {
                    lock.wait(leftNs / 1_000_000L, (leftNs % 1_000_000L).toInt())
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return !(running || pending != null)
                }
            }
            return true
        }
    }

    private fun loop() {
        while (true) {
            val task: Runnable
            synchronized(lock) {
                while (pending == null && !closed) {
                    try {
                        lock.wait()
                    } catch (_: InterruptedException) {
                        if (closed) return
                    }
                }
                if (closed) return
                task = pending!!
                pending = null
                running = true
            }
            try {
                task.run()
            } catch (_: Throwable) {
                // 任务自身负责失败处理；worker 不因单条任务异常退出。
            } finally {
                synchronized(lock) {
                    running = false
                    lock.notifyAll()
                }
            }
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            pending = null
            lock.notifyAll()
        }
        thread.interrupt()
    }
}
