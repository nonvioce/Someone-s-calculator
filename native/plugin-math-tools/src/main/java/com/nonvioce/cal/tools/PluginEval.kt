package com.nonvioce.cal.tools

import com.nonvioce.cal.plugin.PluginHost

/**
 * 插件求值桥：线上走 [PluginHost.evaluate]（宿主注入）；
 * JVM 单测可注入 testEvaluator / testLatex（宿主引擎适配）。
 *
 * 超时口径：宿主 [PluginHost.evaluate] 是同步阻塞调用，插件侧无法中断正在执行的
 * Giac 求值；真正的超时由宿主求值线程（evaluateSync / SymjaEvalPool 的
 * future.get(timeout)）承担。这里的 timeoutMs 仅保留调用契约，不再伪造插件侧超时。
 */
object PluginEval {
    @Volatile
    var host: PluginHost? = null

    @Volatile
    var testEvaluator: ((String) -> String)? = null

    @Volatile
    var testLatex: ((String) -> String?)? = null

    fun evaluate(expr: String): String =
        host?.evaluate(expr) ?: testEvaluator?.invoke(expr)
            ?: throw IllegalStateException("插件求值引擎未就绪")

    /** 与 [evaluate] 等价；timeoutMs 由宿主求值线程的超时兜底，插件侧不做假超时。 */
    @Suppress("UNUSED_PARAMETER")
    fun evaluate(expr: String, timeoutMs: Long): String = evaluate(expr)

    /**
     * 批量/采样求值入口：直接委托 [evaluate]，异常原样上抛；
     * 不再捕获永远不会抛出的超时异常，也不再返回 null 冒充超时。
     */
    @Suppress("UNUSED_PARAMETER")
    fun evaluateWithTimeout(expr: String, timeoutMs: Long): String = evaluate(expr)

    fun latex(expr: String, timeoutMs: Long = 15_000L): String? =
        testLatex?.invoke(expr)
}
