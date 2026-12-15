package com.nonvioce.cal.tools

import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.interfaces.IAST
import org.matheclipse.core.interfaces.INum
import org.matheclipse.core.interfaces.IExpr

/**
 * 批次 16：图表专用数据也走 Symja（对齐 Dart 的图表表达式原文）。
 *
 * Dart 工具页里图表虽然最终要 double，但数值来自 `session.compute(...)` 的
 * Symja 表达式，不在 Dart 侧用 double 重算。这里照抄同样的表达式，再由
 * Symja 求值结果取 double —— 只有直方图保留 Kotlin 计算作为解析失败兜底。
 *
 * 纯 JVM 逻辑、无 Android 依赖，[Batch16Test] 直接实测表达式原文与数值。
 */
object ToolChartData {

    /** 直方图柱高（频率密度）表达式：对齐 `histogram.dart`。 */
    fun histogramDensityExpr(aRaw: String, dRaw: String, fList: String): String =
        "With[{a=$aRaw,d=$dRaw,f=$fList}, " +
            "N[Table[f[[i+1]]/d, {i,0,Length[f]-1}], 8]]"

    /** 直方图数值边界表达式：对齐 `histogram.dart`。 */
    fun histogramEdgesExpr(aRaw: String, dRaw: String, fList: String): String =
        "With[{a=$aRaw,d=$dRaw,f=$fList}, " +
            "N[Table[a+i*d, {i,0,Length[f]}], 8]]"

    /** 回归散点坐标表达式：对齐 `regression.dart` 的 `{N[$x], N[$y]}`。 */
    fun regressionScatterExpr(xList: String, yList: String): String =
        "{N[$xList], N[$yList]}"

    /** 回归直线两端点表达式：对齐 `regression.dart` 的 `approxExpr(...)` 原文。 */
    fun regressionLineExpr(xList: String, yList: String, digits: Int): String =
        "N[Round[With[{x=$xList, y=$yList}, " +
            "Module[{xb, yb, sxy, sxx, b, aa}, " +
            "xb=Mean[x]; yb=Mean[y]; sxx=Total[(x-xb)^2]; " +
            "sxy=Total[(x-xb)*(y-yb)]; b=sxy/sxx; aa=yb-b*xb; " +
            "{Min[x], Max[x], aa+b*Min[x], aa+b*Max[x]}]]" +
            ", 1/10^$digits]]"

    /** 卡方各组比例表达式：对齐 `chi_square.dart` 的 `prop` 原文。 */
    fun chiSquareProportionsExpr(a: String, b: String, c: String, d: String): String =
        "With[{a=$a,b=$b,c=$c,d=$d}, " +
            "N[{a/(a+b), b/(a+b), c/(c+d), d/(c+d)}]]"

    data class HistogramChartData(
        val edges: List<Double>,
        val heights: List<Double>,
        /** true = 来自 Dart 同款 Symja 表达式；false = 解析失败退回 Kotlin 兜底。 */
        val fromSymja: Boolean,
    )

    data class RegressionChartData(
        val points: List<Pair<Double, Double>>,
        val line: List<Pair<Double, Double>>,
    )

    /**
     * 直方图图表数据：优先两条 Dart 同款 Symja 表达式；任一条解析失败或长度
     * 对不上（edges 必须为 heights + 1）时退回调用方传入的 Kotlin 计算兜底。
     */
    fun histogramChartData(
        aRaw: String,
        dRaw: String,
        fList: String,
        fallbackEdges: List<Double>,
        fallbackHeights: List<Double>,
    ): HistogramChartData {
        val heights = numbers(histogramDensityExpr(aRaw, dRaw, fList))
        val edges = numbers(histogramEdgesExpr(aRaw, dRaw, fList))
        if (heights != null && edges != null &&
            edges.isNotEmpty() && edges.size == heights.size + 1
        ) {
            return HistogramChartData(edges, heights, fromSymja = true)
        }
        return HistogramChartData(fallbackEdges, fallbackHeights, fromSymja = false)
    }

    /**
     * 线性回归图表数据：散点 `{N[x], N[y]}`、直线端点 `N[Round[..., 1/10^d]]`。
     * 表达式求值/结构解析失败返回 null（调用方不画图，不用 double 冒充）。
     */
    fun regressionChartData(
        xList: String,
        yList: String,
        digits: Int,
    ): RegressionChartData? {
        val nested = nestedNumbers(regressionScatterExpr(xList, yList)) ?: return null
        if (nested.size < 2) return null
        val xs = nested[0]
        val ys = nested[1]
        val points = mutableListOf<Pair<Double, Double>>()
        for (i in 0 until minOf(xs.size, ys.size)) {
            points.add(xs[i] to ys[i])
        }
        val ends = numbers(regressionLineExpr(xList, yList, digits)) ?: return null
        val line = if (ends.size >= 4) {
            listOf(ends[0] to ends[2], ends[1] to ends[3])
        } else {
            emptyList()
        }
        return RegressionChartData(points, line)
    }

    /** 卡方各组比例：Dart 同款 `N[{a/(a+b), ...}]`，结果不足 4 项返回 null。 */
    fun chiSquareProportions(a: String, b: String, c: String, d: String): List<Double>? =
        numbers(chiSquareProportionsExpr(a, b, c, d))?.takeIf { it.size >= 4 }?.take(4)

    // ------------------------------------------------------------------ Symja 求值取数

    private fun toDouble(e: IExpr): Double? {
        if (e is INum) {
            val raw = e.toString().trim()
            // 复数 / 无穷 / NaN 不画进图表。
            if (raw.contains('I') ||
                raw.contains("Infinity") ||
                raw.contains("NaN")
            ) {
                return null
            }
            val d = e.doubleValue()
            return if (d.isFinite()) d else null
        }
        val raw = e.toString().trim().substringBefore('`').trim()
        val normalized = if (raw.contains("*^")) raw.replace("*^", "E") else raw
        val d = normalized.toDoubleOrNull() ?: return null
        return if (d.isFinite()) d else null
    }

    private fun evaluate(expr: String): IExpr =
        ExprEvaluator(false, 100.toShort()).evaluate(expr)

    /** 求值一个 Symja 标量列表为 double 列表；不是 List 或含非数值项返回 null。 */
    fun numbers(expr: String): List<Double>? = try {
        val ast = evaluate(expr) as? IAST ?: return null
        if (ast.head().toString() != "List") return null
        val out = ArrayList<Double>(ast.size() - 1)
        for (i in 1 until ast.size()) {
            val d = toDouble(ast.get(i)) ?: return null
            out.add(d)
        }
        out
    } catch (t: Throwable) {
        null
    }

    /** 求值一个嵌套 Symja 列表（如 `{{1,2},{3,4}}`）；结构不符返回 null。 */
    fun nestedNumbers(expr: String): List<List<Double>>? = try {
        val ast = evaluate(expr) as? IAST ?: return null
        if (ast.head().toString() != "List") return null
        val out = ArrayList<List<Double>>(ast.size() - 1)
        for (i in 1 until ast.size()) {
            val inner = ast.get(i) as? IAST ?: return null
            if (inner.head().toString() != "List") return null
            val row = ArrayList<Double>(inner.size() - 1)
            for (j in 1 until inner.size()) {
                val d = toDouble(inner.get(j)) ?: return null
                row.add(d)
            }
            out.add(row)
        }
        out
    } catch (t: Throwable) {
        null
    }
}
