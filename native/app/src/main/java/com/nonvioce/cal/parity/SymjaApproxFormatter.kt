package com.nonvioce.cal.parity

import com.nonvioce.cal.tools.ExactApproxFormatter
import org.matheclipse.core.interfaces.IComplex
import org.matheclipse.core.interfaces.IComplexNum
import org.matheclipse.core.interfaces.INum
import org.matheclipse.core.interfaces.INumber
import org.matheclipse.core.interfaces.IExpr

/**
 * 近似第二段的数值格式化（批次 11b）。
 *
 * Symja 的 `IExpr.toString()` 只给约 6 位有效数字（实测 `N[Round[Log[9], …]]` 显示
 * `2.19722`），直接展示会吞掉设置里的 `approxDigits`。这里把数值取成 double，
 * 再用与工具页相同的 `ExactApproxFormatter.decimal` 按小数位格式化。
 *
 * 放在 parity 纯 Kotlin 层，生产代码与真实 Symja 单测共用同一条格式化路径。
 */
object SymjaApproxFormatter {

    private val INTEGER_LITERAL = Regex("^-?\\d+$")

    fun format(value: IExpr, digits: Int): String? = try {
        val raw = value.toString().trim()
        // 整数文本已经是精确值：再折成 double 会把 2^60 这类大整数的低位抹掉。
        if (INTEGER_LITERAL.matches(raw)) return raw
        // 复数：虚部为 0 时按实部走实数格式化（`N[I^I]` 得到实值复数）；
        // 虚部非 0 交回精确结果（null），避免把复数截断成实部。
        if (value is IComplex || value is IComplexNum) {
            val number = value as INumber
            if (number.imDoubleValue() == 0.0) {
                val re = number.reDoubleValue()
                if (re.isFinite()) ExactApproxFormatter.decimal(re, digits) else null
            } else {
                null
            }
        } else {
            val d = when (value) {
                is INum -> value.doubleValue()
                else -> raw.toDoubleOrNull()
            }
            if (d == null || !d.isFinite()) null else ExactApproxFormatter.decimal(d, digits)
        }
    } catch (t: Throwable) {
        null
    }
}
