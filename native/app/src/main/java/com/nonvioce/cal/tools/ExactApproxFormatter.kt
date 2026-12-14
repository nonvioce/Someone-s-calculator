package com.nonvioce.cal.tools

import org.matheclipse.core.eval.ExprEvaluator

/**
 * 精确值 + 近似值双输出（批次 3 回归修复）。
 *
 * Dart 侧工具页用 `exactAndApprox` 向 Symja 要 `Rationalize[expr]` 与
 * `N[Round[Rationalize[expr], 1/10^digits]]` 两条字符串；原生侧直连 Symja，
 * 用同样的两条表达式产出 [ExactApprox]，不把精确表示折成 double。
 */
data class ExactApprox(val exact: String, val approx: String)

object ExactApproxFormatter {
    fun evaluate(expr: String, digits: Int = 15): ExactApprox {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val exact = evaluator.evaluate("Rationalize[$expr]").toString().trim()
        val approx = evaluator
            .evaluate("N[Round[Rationalize[$expr], 1/10^$digits]]")
            .toString()
            .substringBefore('`')
            .trim()
        return ExactApprox(exact, approx)
    }
}
