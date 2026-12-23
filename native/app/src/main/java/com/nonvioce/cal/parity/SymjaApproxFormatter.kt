package com.nonvioce.cal.parity

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * 批次 60：Giac 近似结果文本的格式化（纯 Kotlin）。
 *
 * `evalf(expr, digits)` 返回的数值串按 `approxDigits` 位小数整理；整数原样保留；
 * 复数（含 `i`）无法安全折成单实数时返回 null，保留原文本。
 */
object SymjaApproxFormatter {
    private val INTEGER_LITERAL = Regex("^-?\\d+$")
    private val COMPLEX_HINT = Regex("(?<![A-Za-z0-9_])i(?![A-Za-z0-9_])|\\*i|\\+i|-i")

    fun format(raw: String, digits: Int): String? {
        val t = raw.trim()
        if (t.isEmpty()) return null
        if (INTEGER_LITERAL.matches(t)) return t
        if (t.contains("infinity") || t.contains("Infinity") || t.contains("undef") ||
            t.contains("NaN") || COMPLEX_HINT.containsMatchIn(t)
        ) {
            return null
        }
        val cleaned = t.replace(" ", "")
        val d = cleaned.toDoubleOrNull() ?: return null
        if (!d.isFinite()) return null
        val scaled = BigDecimal.valueOf(d)
            .setScale(digits, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        return if (scaled.scale() < 0) scaled.setScale(0).toPlainString() else scaled.toPlainString()
    }
}
