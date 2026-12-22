package com.nonvioce.cal.tools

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

    /** 直方图柱高（频率密度）表达式（批次 54：显式列表，避开 Part/列表逐项运算）。 */
    fun histogramDensityExpr(aRaw: String, dRaw: String, fList: String): String {
        val items = ExactApproxFormatter.parseTopLevelList(fList)
        return "N[With[{d=$dRaw}, {" +
            items.joinToString(", ") { "($it)/d" } + "}], 8]"
    }

    /** 直方图数值边界表达式（批次 54：显式展开 `a + i*d`）。 */
    fun histogramEdgesExpr(aRaw: String, dRaw: String, fList: String): String {
        val items = ExactApproxFormatter.parseTopLevelList(fList)
        val count = items.size
        val edges = (0..count).joinToString(", ") { i -> "a+($i)*d" }
        return "N[With[{a=$aRaw,d=$dRaw}, {$edges}], 8]"
    }

    /** 回归散点坐标表达式：对齐 `regression.dart` 的 `{N[$x], N[$y]}`。 */
    fun regressionScatterExpr(xList: String, yList: String): String =
        "{N[$xList], N[$yList]}"

    /**
     * 回归直线两端点表达式（批次 54）：由核心数值计算直接拼出
     * `{minX, maxX, lineStartY, lineEndY}` 的已舍入十进制列表。
     * 与旧 `N[Round[With[...], 1/10^digits]]` 同口径（digits 位小数）。
     */
    fun regressionLineExpr(xList: String, yList: String, digits: Int): String {
        val xs = ExactApproxFormatter.parseTopLevelList(xList)
            .map { parseNumber(it, "x值") }
        val ys = ExactApproxFormatter.parseTopLevelList(yList)
            .map { parseNumber(it, "y值") }
        if (xs.size != ys.size) {
            throw ToolInputException(
                "x 和 y 的个数必须一致（现在是 ${xs.size} 和 ${ys.size}）",
            )
        }
        if (xs.isEmpty()) throw ToolInputException("请输入 x 和 y 的数据")
        val reg = computeRegression(xs, ys)
        val values = listOf(reg.minX, reg.maxX, reg.lineStartY, reg.lineEndY)
        return "{" + values.joinToString(", ") { ExactApproxFormatter.decimal(it, digits) } + "}"
    }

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

    // ------------------------------------------------------------------ SymEngine 求值取数

    private fun toDouble(rawText: String): Double? {
        val raw = rawText.trim().substringBefore('`').trim()
        if (raw.contains('I') || raw.contains("Infinity") || raw.contains("NaN")) return null
        val normalized = if (raw.contains("*^")) raw.replace("*^", "E") else raw
        val d = normalized.toDoubleOrNull() ?: return null
        return if (d.isFinite()) d else null
    }

    private fun evaluate(expr: String): String = SymjaEvalPool.evaluate(expr)

    /** 求值一个标量列表为 double 列表；不是 `{...}` 或含非数值项返回 null。 */
    fun numbers(expr: String): List<Double>? = try {
        // 批次 54：已直接拼好的十进制列表（如 regressionLineExpr）不再回炉翻译，
        // 避免 SymEngine 把十进制字面量规范成有理串。
        val trimmed = expr.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            val items = ExactApproxFormatter.parseTopLevelList(trimmed)
            val parsed = items.map { toDouble(it) }
            if (parsed.all { it != null }) return parsed.map { it!! }
        }
        val raw = evaluate(expr).trim()
        if (!raw.startsWith("{") || !raw.endsWith("}")) return null
        val items = ExactApproxFormatter.parseTopLevelList(raw)
        val out = ArrayList<Double>(items.size)
        for (item in items) {
            val d = toDouble(item) ?: return null
            out.add(d)
        }
        out
    } catch (t: Throwable) {
        null
    }

    /** 求值一个嵌套列表（如 `{{1,2},{3,4}}`）；结构不符返回 null。 */
    fun nestedNumbers(expr: String): List<List<Double>>? = try {
        val raw = evaluate(expr).trim()
        if (!raw.startsWith("{") || !raw.endsWith("}")) return null
        val rows = ExactApproxFormatter.parseTopLevelList(raw)
        val out = ArrayList<List<Double>>(rows.size)
        for (rowText in rows) {
            if (!rowText.trim().startsWith("{") || !rowText.trim().endsWith("}")) return null
            val cells = ExactApproxFormatter.parseTopLevelList(rowText)
            val row = ArrayList<Double>(cells.size)
            for (cell in cells) {
                val d = toDouble(cell) ?: return null
                row.add(d)
            }
            out.add(row)
        }
        out
    } catch (t: Throwable) {
        null
    }
}
