package com.nonvioce.cal.tools

import java.util.concurrent.Semaphore

/** MCP 求值并发闸门（批次 27）：限制同时进入协议求值的请求数，避免无界线程/队列拖垮共享 worker。 */
class McpConcurrencyGate(maxConcurrent: Int = MAX_CONCURRENT_REQUESTS) {
    private val permits = Semaphore(maxConcurrent.coerceAtLeast(1))

    fun tryEnter(): Boolean = permits.tryAcquire()

    fun exit() {
        permits.release()
    }

    val availablePermits: Int get() = permits.availablePermits()

    companion object {
        const val MAX_CONCURRENT_REQUESTS = 3
    }
}
