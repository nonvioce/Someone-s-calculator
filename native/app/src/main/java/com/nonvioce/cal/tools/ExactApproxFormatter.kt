package com.nonvioce.cal.tools

import org.matheclipse.core.eval.ExprEvaluator

/**
 * 精确值 + 近似值双输出（批次 3 回归修复）。
 *
 * Dart 侧工具页用 `exactAndApprox` 向 Symja 要 `Rationalize[expr]` 与近似串；
 * 原生侧直连 Symja，用同样的两条语义产出 [ExactApprox]，不把精确表示折成 double。
 * 近似值直接对 `Rationalize[expr]` 调 `N[...]`（Symja 的两参 Round 在有理数上
 * 会退化到低位/整数，回归测试会钉住小数精度）。
 */
data class ExactApprox(val exact: String, val approx: String)

object ExactApproxFormatter {
    fun evaluate(expr: String, digits: Int = 15): ExactApprox {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val exact = evaluator.evaluate("Rationalize[$expr]").toString().trim()
        val approxRaw = evaluator
            .evaluate("N[Rationalize[$expr], $digits]")
            .toString()
            .substringBefore('`')
            .trim()
        return ExactApprox(exact, approxRaw)
    }
}
