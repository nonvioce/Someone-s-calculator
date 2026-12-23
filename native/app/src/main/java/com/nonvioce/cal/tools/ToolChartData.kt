package com.nonvioce.cal.tools

/**
 * 图表数据（批次 60：去掉 Symja 类型依赖，改用 Giac 文本结果解析；工具表达式下一轮再迁）。
 */
object ToolChartData {

    fun histogramDensityExpr(aRaw: String, dRaw: String, fList: String): String =
        "With[{a=$aRaw,d=$dRaw,f=$fList}, " +
            "N[Table[f[[i+1]]/d, {i,0,Length[f]-1}], 8]]"

    fun histogramEdgesExpr(aRaw: String, dRaw: String, fList: String): String =
        "With[{a=$aRaw,d=$dRaw,f=$fList}, " +
            "N[Table[a+i*d, {i,0,Length[f]}], 8]]"

    fun regressionScatterExpr(xList: String, yList: String): String =
        "{N[$xList], N[$yList]}"

    fun regressionLineExpr(xList: String, yList: String, digits: Int): String =
        "N[Round[With[{x=$xList, y=$yList}, " +
            "Module[{xb, yb, sxy, sxx, b, aa}, " +
            "xb=Mean[x]; yb=Mean[y]; sxx=Total[(x-xb)^2]; " +
            "sxy=Total[(x-xb)*(y-yb)]; b=sxy/sxx; aa=yb-b*xb; " +
            "{Min[x], Max[x], aa+b*Min[x], aa+b*Max[x]}]]" +
            ", 1/10^$digits]]"

    fun chiSquareProportionsExpr(a: String, b: String, c: String, d: String): String =
        "With[{a=$a,b=$b,c=$c,d=$d}, " +
            "N[{a/(a+b), b/(a+b), c/(c+d), d/(c+d)}]]"

    data class HistogramChartData(
        val edges: List<Double>,
        val heights: List<Double>,
        val fromSymja: Boolean,
    )

    data class RegressionChartData(
        val points: List<Pair<Double, Double>>,
        val line: List<Pair<Double, Double>>,
    )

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

    fun chiSquareProportions(a: String, b: String, c: String, d: String): List<Double>? =
        numbers(chiSquareProportionsExpr(a, b, c, d))?.takeIf { it.size >= 4 }?.take(4)

    private fun evaluate(expr: String): String = SymjaEvalPool.evaluate(expr)

    private fun toDouble(raw: String): Double? {
        val t = raw.trim()
        if (t.isEmpty() || t.contains('i') || t.contains("infinity") ||
            t.contains("Infinity") || t.contains("NaN") || t.contains("undef")
        ) {
            return null
        }
        val d = t.replace(" ", "").toDoubleOrNull() ?: return null
        return if (d.isFinite()) d else null
    }

    private fun splitList(body: String): List<String> {
        val out = ArrayList<String>()
        val buf = StringBuilder()
        var depth = 0
        for (c in body) {
            when (c) {
                '[', '{', '(' -> depth++
                ']', '}', ')' -> depth--
            }
            if (c == ',' && depth == 0) {
                out.add(buf.toString().trim())
                buf.setLength(0)
                continue
            }
            buf.append(c)
        }
        if (buf.isNotEmpty() || out.isNotEmpty()) out.add(buf.toString().trim())
        return out
    }

    private fun flattenList(expr: String): List<String>? {
        val t = expr.trim()
        val body = when {
            t.startsWith("list[") && t.endsWith("]") -> t.substring(5, t.length - 1)
            t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
            t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
            else -> return null
        }
        return if (body.isBlank()) emptyList() else splitList(body)
    }

    fun numbers(expr: String): List<Double>? = try {
        val items = flattenList(evaluate(expr)) ?: return null
        val out = ArrayList<Double>(items.size)
        for (item in items) {
            val d = toDouble(item) ?: return null
            out.add(d)
        }
        out
    } catch (t: Throwable) {
        null
    }

    fun nestedNumbers(expr: String): List<List<Double>>? = try {
        val items = flattenList(evaluate(expr)) ?: return null
        val out = ArrayList<List<Double>>(items.size)
        for (item in items) {
            val inner = flattenList(item) ?: return null
            val row = ArrayList<Double>(inner.size)
            for (v in inner) {
                val d = toDouble(v) ?: return null
                row.add(d)
            }
            out.add(row)
        }
        out
    } catch (t: Throwable) {
        null
    }
}
