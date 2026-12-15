package com.nonvioce.cal.parity

import com.nonvioce.cal.tools.ExactApproxFormatter
import org.matheclipse.core.interfaces.INum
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

    fun format(value: IExpr, digits: Int): String? = try {
        val d = when (value) {
            is INum -> value.doubleValue()
            else -> value.toString().trim().toDoubleOrNull()
        }
        if (d == null || !d.isFinite()) null else ExactApproxFormatter.decimal(d, digits)
    } catch (t: Throwable) {
        null
    }
}
