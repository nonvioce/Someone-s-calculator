package com.nonvioce.cal.tools

import java.math.BigDecimal

/**
 * 绘图采样（批次 52：SymEngine 后端）。
 *
 * 逐点代入变量后用 SymEngine evalf 求值；非数值结果（复数/无穷/未定义）转 NaN，
 * 由 [splitPlotSegments] 抬笔断开。保留共享求值池与超时语义。
 */
object PlotSampler {

    private const val timeoutMs = 15_000L
    private val pointPatterns = HashMap<String, Regex>()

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
        if (!xs.all { it.isFinite() }) {
            throw ToolInputException("采样点必须是有限数")
        }
        var pointError: Exception? = null
        val ys = evaluatePointwise(expr, variable, xs) { pointError = it }
        if (ys.all { it.isNaN() } && pointError != null) {
            val err = pointError!!
            if (err is SymjaEvalTimeoutException) throw ToolInputException("采样超时")
            throw ToolInputException("采样失败：${err.message ?: err.javaClass.simpleName}")
        }
        return ys
    }

    private fun evaluatePointwise(
        expr: String,
        variable: String,
        xs: List<Double>,
        onError: (Exception) -> Unit = {},
    ): List<Double> {
        val pattern = pointPatterns.getOrPut(variable) {
            Regex("(?<![A-Za-z0-9_])" + Regex.escape(variable) + "(?![A-Za-z0-9_])")
        }
        return xs.map { x ->
            try {
                val src = pattern.replace(expr, "(${fmtLiteral(x)})")
                val value = SymjaEvalPool.evaluateWithTimeout("N[$src]", timeoutMs)
                if (value == null) {
                    onError(SymjaEvalTimeoutException("采样超时"))
                    Double.NaN
                } else {
                    toDoubleOrNaN(value)
                }
            } catch (e: SymjaEvalTimeoutException) {
                onError(e)
                Double.NaN
            } catch (e: Exception) {
                onError(e)
                Double.NaN
            }
        }
    }

    private fun fmtLiteral(x: Double): String =
        BigDecimal.valueOf(x).toPlainString()

    private fun toDoubleOrNaN(raw: String?): Double {
        if (raw == null) return Double.NaN
        val text = raw.trim()
        text.toDoubleOrNull()?.let { return it }
        if (text.contains("*^")) {
            text.replace("*^", "E").toDoubleOrNull()?.let { return it }
        }
        return Double.NaN
    }
}
