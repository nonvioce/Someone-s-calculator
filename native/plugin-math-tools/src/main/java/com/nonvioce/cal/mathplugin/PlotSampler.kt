package com.nonvioce.cal.mathplugin

import com.nonvioce.cal.tools.PluginEval
import com.nonvioce.cal.tools.ToolInputException
import java.math.BigDecimal

/**
 * 绘图采样（批次 60：走 Giac 求值，工具层细节下一轮再对齐）。
 *
 * 逐点把变量替换成字面量后 `evalf(expr, 15)`；非数值结果一律 NaN，
 * 由 [splitPlotSegments] 抬笔断开。超时由 [PluginEval.evaluateWithTimeout] 兜底。
 */
object PlotSampler {

    private const val timeoutMs = 15_000L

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
            throw ToolInputException("采样失败：${pointError!!.message ?: pointError!!.javaClass.simpleName}")
        }
        return ys
    }

    private fun evaluatePointwise(
        expr: String,
        variable: String,
        xs: List<Double>,
        onError: (Exception) -> Unit = {},
    ): List<Double> {
        val pattern = Regex("(?<![A-Za-z0-9_])" + Regex.escape(variable) + "(?![A-Za-z0-9_])")
        return xs.map { x ->
            try {
                val src = pattern.replace(expr, "(${fmtLiteral(x)})")
                val raw = PluginEval.evaluateWithTimeout("evalf($src, 15)", timeoutMs)
                    ?: throw ToolInputException("采样超时")
                toDoubleOrNaN(raw)
            } catch (e: Exception) {
                onError(e)
                Double.NaN
            }
        }
    }

    /** 判断结果文本是不是含 [elementCount] 个元素的 Giac 列表（`[...]` / `list[...]` / `{...}`）。 */
    internal fun isListResult(result: String?, elementCount: Int): Boolean {
        val t = result?.trim() ?: return false
        val body = when {
            t.startsWith("list[") && t.endsWith("]") -> t.substring(5, t.length - 1)
            t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
            t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
            else -> return false
        }
        if (body.isBlank()) return elementCount == 0
        var depth = 0
        var count = 1
        for (c in body) {
            when (c) {
                '[', '{', '(' -> depth++
                ']', '}', ')' -> depth--
                ',' -> if (depth == 0) count++
            }
        }
        return count == elementCount
    }

    private fun fmtLiteral(x: Double): String =
        BigDecimal.valueOf(x).toPlainString()

    private fun toDoubleOrNaN(raw: String): Double {
        val t = raw.trim()
        if (t.isEmpty() || t.contains('i') || t.contains("infinity") ||
            t.contains("Infinity") || t.contains("NaN") || t.contains("undef")
        ) {
            return Double.NaN
        }
        return t.replace(" ", "").toDoubleOrNull() ?: Double.NaN
    }
}
