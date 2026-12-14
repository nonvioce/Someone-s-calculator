package com.nonvioce.cal.tools

import org.matheclipse.core.eval.ExprEvaluator
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 精确值 + 近似值双输出（批次 3 回归修复）。
 *
 * Dart 侧工具页用 `exactAndApprox` 向 Symja 要 `Rationalize[expr]` 与近似串；
 * 原生侧直连 Symja，用同样的两条语义产出 [ExactApprox]，不把精确表示折成 double。
 *
 * Symja 的文本求值路径（`N[...]` / `1.0*...`）固定只把数值打印成 6 位有效数字
 * （实测 0.333333 / 0.707107），所以近似串不走文本输出：对 `Rationalize[expr]`
 * 的 IExpr 直接 `evalf()` 取双精度，再用 BigDecimal 截到 digits 位小数。
 */
data class ExactApprox(val exact: String, val approx: String)

object ExactApproxFormatter {
    /**
     * 两个显示串是不是同一个数（与 Dart `_sameValue` 同口径）。
     * 都解析得出数字时按 1e-9 相对容差比较；否则退回字符串相等。
     */
    fun sameValue(a: String, b: String): Boolean {
        val x0 = a.trim()
        val y0 = b.trim()
        if (x0 == y0) return true
        val x = x0.toDoubleOrNull() ?: return false
        val y = y0.toDoubleOrNull() ?: return false
        if (!x.isFinite() || !y.isFinite()) return false
        return kotlin.math.abs(x - y) <= 1e-9 * (1 + kotlin.math.abs(x))
    }

    /**
     * 工具结果的行：精确一行；与近似数值不同时再补一行 `标签（近似）`。
     * 对应 Dart `exactAndApprox` 的 ToolText 标签文案与「相等只留一行」的规则。
     */
    fun rowsFor(label: String, expr: String, digits: Int = 15): List<Pair<String, String>> {
        val r = evaluate(expr, digits)
        return if (sameValue(r.exact, r.approx)) {
            listOf(label to r.exact)
        } else {
            listOf(label to r.exact, "$label（近似）" to r.approx)
        }
    }

    fun evaluate(expr: String, digits: Int = 15): ExactApprox {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val exactExpr = evaluator.evaluate("Rationalize[$expr]")
        val exact = exactExpr.toString().trim()

        val approx = runCatching {
            formatDecimal(exactExpr.evalf(), digits)
        }.getOrNull() ?: runCatching {
            // 极少数 evalf 失败的表达式退回文本候选，取位数最长的一条。
            val candidates = listOf(
                "1.0*Rationalize[$expr]",
                "Rationalize[$expr]+0.0",
                "N[Rationalize[$expr], $digits]",
                "N[Round[Rationalize[$expr], 1/10^$digits]]",
            ).mapNotNull { command ->
                runCatching {
                    evaluator.evaluate(command).toString().substringBefore('`').trim()
                }.getOrNull()
            }.toMutableList()
            rationalDecimal(exact, digits)?.let { candidates.add(it) }
            candidates
                .filter { s ->
                    val v = s.toDoubleOrNull()
                    v != null && v.isFinite()
                }
                .maxByOrNull { it.length }
        }.getOrNull()
            ?: throw IllegalStateException("无法对 $expr 求近似值")

        return ExactApprox(exact, approx)
    }

    private fun formatDecimal(value: Double, digits: Int): String {
        require(value.isFinite()) { "数值不是有限实数" }
        val d = BigDecimal.valueOf(value)
            .setScale(digits, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        return if (d.scale() < 0) d.setScale(0).toPlainString() else d.toPlainString()
    }

    /** 精确串是有理数 a/b 时，用 BigDecimal 直接算出足够位数的十进制串。 */
    private fun rationalDecimal(exact: String, digits: Int): String? {
        val m = Regex("^(-?\\d+)/(\\d+)$").matchEntire(exact) ?: return null
        val num = BigDecimal(m.groupValues[1])
        val den = BigDecimal(m.groupValues[2])
        if (den.signum() == 0) return null
        val d = num.divide(den, digits, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (d.scale() < 0) d.setScale(0).toPlainString() else d.toPlainString()
    }
}
