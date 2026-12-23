package com.nonvioce.cal.tools

/**
 * 图表数据：表达式构造器输出 Giac 语法（`seq` / `evalf` / 小写函数名），
 * 图表数值由 Kotlin 直接算（与页面精确行同口径，不再依赖 Mathematica 表达式求值）。
 */
object ToolChartData {

    private val TOKEN_SPLIT = Regex("[\\s,，]+")

    private fun giacVector(raw: String): String {
        val t = raw.trim()
        val inner = when {
            t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
            t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
            else -> t
        }
        val parts = inner.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }
        return parts.joinToString(", ", "[", "]")
    }

    private fun parseNumberTokens(raw: String): List<Double> {
        val t = raw.trim()
        val inner = when {
            t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
            t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
            else -> t
        }
        return inner.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }
            .map { parseNumber(it, "数值") }
    }

    fun histogramDensityExpr(aRaw: String, dRaw: String, fList: String): String {
        val vec = giacVector(fList)
        val d = dRaw.trim()
        return "seq($vec[i]/($d), i=0..size($vec)-1)"
    }

    fun histogramEdgesExpr(aRaw: String, dRaw: String, fList: String): String {
        val vec = giacVector(fList)
        val a = aRaw.trim()
        val d = dRaw.trim()
        return "seq(($a)+i*($d), i=0..size($vec))"
    }

    fun regressionScatterExpr(xList: String, yList: String): String =
        "[${giacVector(xList)}, ${giacVector(yList)}]"

    fun regressionLineExpr(xList: String, yList: String, digits: Int): String {
        val x = giacVector(xList)
        val y = giacVector(yList)
        val mx = "mean($x)"
        val my = "mean($y)"
        val sxx = "sum(($x-($mx))^2)"
        val sxy = "sum(($x-($mx))*($y-($my)))"
        val b = "($sxy)/($sxx)"
        val a = "($my)-($b)*($mx)"
        return "evalf([min($x), max($x), ($a)+($b)*min($x), ($a)+($b)*max($x)], $digits)"
    }

    fun chiSquareProportionsExpr(a: String, b: String, c: String, d: String): String =
        "evalf([($a)/(($a)+($b)), ($b)/(($a)+($b)), " +
            "($c)/(($c)+($d)), ($d)/(($c)+($d))])"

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
        val computed = runCatching {
            val a = parseNumber(aRaw, "左端点 a")
            val d = parseNumber(dRaw, "组距 d")
            val f = parseNumberTokens(fList)
            val heights = f.map { it / d }
            val edges = List(f.size + 1) { i -> a + i * d }
            HistogramChartData(edges, heights, fromSymja = true)
        }.getOrNull()
        if (computed != null &&
            computed.edges.isNotEmpty() && computed.edges.size == computed.heights.size + 1
        ) {
            return computed
        }
        return HistogramChartData(fallbackEdges, fallbackHeights, fromSymja = false)
    }

    fun regressionChartData(
        xList: String,
        yList: String,
        digits: Int,
    ): RegressionChartData? = runCatching {
        val xs = parseNumberTokens(xList)
        val ys = parseNumberTokens(yList)
        val r = computeRegression(xs, ys)
        val points = xs.indices.map { i -> xs[i] to ys[i] }
        val line = listOf(
            r.minX to r.lineStartY,
            r.maxX to r.lineEndY,
        )
        RegressionChartData(points, line)
    }.getOrNull()

    fun chiSquareProportions(a: String, b: String, c: String, d: String): List<Double>? {
        val result = runCatching {
            val av = parseNumber(a, "a")
            val bv = parseNumber(b, "b")
            val cv = parseNumber(c, "c")
            val dv = parseNumber(d, "d")
            if (av + bv == 0.0 || cv + dv == 0.0) {
                emptyList()
            } else {
                listOf(av / (av + bv), bv / (av + bv), cv / (cv + dv), dv / (cv + dv))
            }
        }.getOrNull()
        return result?.takeIf { it.size >= 4 }?.take(4)
    }
}
