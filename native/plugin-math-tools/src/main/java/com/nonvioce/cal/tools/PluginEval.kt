package com.nonvioce.cal.tools

import com.nonvioce.cal.plugin.PluginHost

/** 插件求值超时（消息口径与宿主一致）。 */
class PluginEvalTimeoutException(message: String) : IllegalStateException(message)

/**
 * 插件求值桥：线上走 [PluginHost.evaluate]（宿主注入）；
 * JVM 单测可注入 testEvaluator / testLatex（宿主引擎适配）。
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

    fun evaluate(expr: String, timeoutMs: Long): String = evaluate(expr)

    fun evaluateWithTimeout(expr: String, timeoutMs: Long): String? =
        try {
            evaluate(expr, timeoutMs)
        } catch (e: PluginEvalTimeoutException) {
            null
        }

    fun latex(expr: String, timeoutMs: Long = 15_000L): String? =
        testLatex?.invoke(expr)
}
