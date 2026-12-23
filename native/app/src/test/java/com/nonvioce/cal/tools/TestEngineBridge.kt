package com.nonvioce.cal.tools

/** 宿主 JVM 单测：把插件求值桥接到 app 的 Giac 引擎（生产由 PluginHost 注入）。 */
object TestEngineBridge {
    fun install() {
        PluginEval.testEvaluator = { expr -> SymjaEvalPool.evaluate(expr) }
        PluginEval.testLatex = { expr -> SymjaEvalPool.latex(expr) }
    }
}
