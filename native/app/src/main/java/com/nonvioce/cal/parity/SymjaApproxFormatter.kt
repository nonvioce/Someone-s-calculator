package com.nonvioce.cal.parity

import com.nonvioce.cal.tools.ExactApproxFormatter

/**
 * 近似结果的数值格式化（批次 52 改为字符串输入，SymEngine 后端）。
 *
 * SymEngine `str()` 给出精确符号串；近似路径返回数字串，这里统一按设置位数
 * 用 BigDecimal 截位。整数文本原样返回（避免把大整数低位抹掉）；复数/非有限值
 * 交回精确结果（返回 null）。
 */
object SymjaApproxFormatter {

    private val INTEGER_LITERAL = Regex("^-?\\d+$")
    private val DECIMAL_LITERAL = Regex("^-?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?$")

    fun format(rawText: String, digits: Int): String? = try {
        val raw = rawText.trim()
        if (INTEGER_LITERAL.matches(raw)) {
            raw
        } else if (!DECIMAL_LITERAL.matches(raw)) {
            null
        } else {
            val d = raw.toDoubleOrNull()
            if (d == null || !d.isFinite()) null else ExactApproxFormatter.decimal(d, digits)
        }
    } catch (t: Throwable) {
        null
    }
}
