package com.nonvioce.cal.tools

import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.interfaces.IExpr
import java.math.BigDecimal

/**
 * 绘图采样：走 Symja 求值，采样点序列与 [PlotCore.plotXAt] 完全一致。
 *
 *  · 优先用 `Table[N[expr], {变量, {x0, x1, ...}}]` 一次算完（显式点列表，点数
 *    不会因为步长的浮点累计漂移）；
 *  · 若内核不接受列表迭代器，退回逐点代入求值，保证点数与 golden 口径一致；
 *  · 非数值结果（ComplexInfinity / Indeterminate / 复数等）一律转 NaN，
 *    由 [splitPlotSegments] 抬笔断开，绝不画成 0。
 *
 * ExprEvaluator 非线程安全：调用方必须串行（ToolsActivity 用单线程 executor，
 * 这里再加 @Synchronized 兜底）。
 */
object PlotSampler {

    private val evaluator: ExprEvaluator by lazy { ExprEvaluator(false, 100.toShort()) }

    @Synchronized
    fun sampleExplicit(
        expr: String,
        variable: String,
        from: Double,
        to: Double,
        count: Int,
    ): List<Double> {
        val n = count.coerceIn(2, 2000)
        val xs = List(n) { i -> plotXAt(i, n, from, to) }
        return sampleAt(expr.trim(), variable, xs)
    }

    @Synchronized
    fun sampleAt(expr: String, variable: String, xs: List<Double>): List<Double> {
        if (xs.isEmpty()) return emptyList()
        val viaTable = tryTable(expr, variable, xs)
        if (viaTable != null) return viaTable
        return evaluatePointwise(expr, variable, xs)
    }

    private fun tryTable(expr: String, variable: String, xs: List<Double>): List<Double>? = try {
        val list = xs.joinToString(",") { fmtLiteral(it) }
        val result = evaluator.evaluate("Table[N[$expr], {$variable, {$list}}]")
        // IAST.size() 含 head：Table 返回 List[...] 的 size = 元素数 + 1，元素从 get(1) 起。
        // 还必须确认 head 是 List：未求值的 Table[...] 自身也可能凑巧 size == xs.size + 1。
        if (isListResult(result, xs.size)) {
            val ast = result as org.matheclipse.core.interfaces.IAST
            List(xs.size) { i -> toDoubleOrNaN(ast.get(i + 1)) }
        } else {
            null
        }
    } catch (t: Throwable) {
        null
    }

    /** 判断结果是不是含 [elementCount] 个元素的 `List[...]`（排除未求值的 Table/其它 head）。 */
    internal fun isListResult(result: IExpr?, elementCount: Int): Boolean {
        val ast = result as? org.matheclipse.core.interfaces.IAST ?: return false
        return ast.head().toString() == "List" && ast.size() == elementCount + 1
    }

    private fun evaluatePointwise(
        expr: String,
        variable: String,
        xs: List<Double>,
    ): List<Double> {
        val pattern = Regex(
            "(?<![A-Za-z0-9_])" + Regex.escape(variable) + "(?![A-Za-z0-9_])",
        )
        return xs.map { x ->
            val src = pattern.replace(expr, "(${fmtLiteral(x)})")
            try {
                toDoubleOrNaN(evaluator.evaluate("N[$src]"))
            } catch (t: Throwable) {
                Double.NaN
            }
        }
    }

    private fun fmtLiteral(x: Double): String =
        BigDecimal.valueOf(x).toPlainString()

    private fun toDoubleOrNaN(e: IExpr?): Double {
        if (e == null) return Double.NaN
        val raw = e.toString().trim()
        raw.toDoubleOrNull()?.let { return it }
        // Symja 的小实数走 Mathematica 风格科学计数（如 -2.449*^-16），
        // 不是 Java 的 E 记法；直接 toDoubleOrNull 会失败成 NaN。
        if (raw.contains("*^")) {
            raw.replace("*^", "E").toDoubleOrNull()?.let { return it }
        }
        // 兜底：普通实数 INum。复数（含 I）、无穷、Indeterminate 一律保持 NaN。
        if (e is org.matheclipse.core.interfaces.INum &&
            !raw.contains('I') &&
            !raw.contains("Infinity") &&
            !raw.contains("NaN") &&
            !raw.contains("/")
        ) {
            val d = e.doubleValue()
            if (d.isFinite()) return d
        }
        return Double.NaN
    }
}
