package com.nonvioce.cal.tools

/**
 * 图表数据：表达式构造器输出 Giac 语法（`seq` / `evalf` / 小写函数名），
 * 图表数值统一由 Giac 求值后解析（批次 66），Kotlin 不再做数值计算。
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

    private fun toDoubles(rawList: List<String>): List<Double> =
        rawList.map { it.trim().replace(" ", "").toDouble() }

    private fun tokenList(raw: String): List<String> {
        val t = raw.trim()
        val inner = when {
            t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
            t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
            else -> t
        }
        return inner.trim().split(TOKEN_SPLIT).filter { it.isNotEmpty() }
    }

    private fun sumTerms(terms: List<String>): String =
        if (terms.isEmpty()) "0" else terms.joinToString("+", "(", ")")

    fun histogramDensityExpr(aRaw: String, dRaw: String, fList: String): String {
        val d = dRaw.trim()
        val tokens = tokenList(fList)
        return "[" + tokens.joinToString(", ") { "($it)/($d)" } + "]"
    }

    fun histogramEdgesExpr(aRaw: String, dRaw: String, fList: String): String {
        val a = aRaw.trim()
        val d = dRaw.trim()
        val n = tokenList(fList).size
        return "[" + (0..n).joinToString(", ") { i -> "(($a)+($i)*($d))" } + "]"
    }

    fun regressionScatterExpr(xList: String, yList: String): String =
        "[${giacVector(xList)}, ${giacVector(yList)}]"

    fun regressionLineExpr(xList: String, yList: String, digits: Int): String {
        val x = giacVector(xList)
        val y = giacVector(yList)
        val xT = tokenList(xList)
        val yT = tokenList(yList)
        val mx = "mean($x)"
        val my = "mean($y)"
        val sxx = sumTerms(xT.map { "(($it)-($mx))^2" })
        val sxy = sumTerms(xT.indices.map { i ->
            "((${xT[i]})-($mx))*(((${yT.getOrElse(i) { "0" }})-($my)))"
        })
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
            val edgesExpr = histogramEdgesExpr(aRaw, dRaw, fList)
            val heightsExpr = histogramDensityExpr(aRaw, dRaw, fList)
            val edges = toDoubles(
                GiacMath.parseList(GiacMath.eval("evalf($edgesExpr, 15)")),
            )
            val heights = toDoubles(
                GiacMath.parseList(GiacMath.eval("evalf($heightsExpr, 15)")),
            )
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
        val xVec = giacVector(xList)
        val yVec = giacVector(yList)
        val xVals = toDoubles(
            GiacMath.parseList(GiacMath.eval("evalf($xVec, ${digits + 10})")),
        )
        val yVals = toDoubles(
            GiacMath.parseList(GiacMath.eval("evalf($yVec, ${digits + 10})")),
        )
        val points = xVals.indices.map { i -> xVals[i] to yVals[i] }

        val xT = tokenList(xList)
        val yT = tokenList(yList)
        val n = xT.size
        val mx = "((${sumTerms(xT)})/($n))"
        val my = "((${sumTerms(yT)})/($n))"
        val sxx = sumTerms(xT.map { "(($it)-($mx))^2" })
        val sxy = sumTerms(xT.indices.map { i ->
            "((${xT[i]})-($mx))*(((${yT.getOrElse(i) { "0" }})-($my)))"
        })
        val b = "(($sxy)/($sxx))"
        val a = "(($my)-($b)*($mx))"
        // 批次 93：端点改用已算好的数值 xVals 定位，不再对 raw token 做 toDoubleOrNull/toDouble
        // （分数 token 如 "1/2" 会抛 NumberFormatException，图表被上层 runCatching 静默吞掉）。
        val minIdx = xVals.indices.minByOrNull { xVals[it] } ?: 0
        val maxIdx = xVals.indices.maxByOrNull { xVals[it] } ?: 0
        val minTok = xT.getOrElse(minIdx) { "0" }
        val maxTok = xT.getOrElse(maxIdx) { "0" }
        val lineRaw = GiacMath.parseList(
            GiacMath.eval("evalf([($a)+($b)*($minTok), ($a)+($b)*($maxTok)], ${digits + 10})"),
        )
        val lineY = toDoubles(lineRaw)
        val minX = xVals.getOrElse(minIdx) { 0.0 }
        val maxX = xVals.getOrElse(maxIdx) { 0.0 }
        val line = listOf(
            minX to lineY[0],
            maxX to lineY[1],
        )
        RegressionChartData(points, line)
    }.getOrNull()

    fun chiSquareProportions(a: String, b: String, c: String, d: String): List<Double>? {
        val result = runCatching {
            toDoubles(
                GiacMath.parseList(
                    GiacMath.eval(chiSquareProportionsExpr(a.trim(), b.trim(), c.trim(), d.trim())),
                ),
            )
        }.getOrNull()
        return result?.takeIf { it.size >= 4 }?.take(4)
    }
}
