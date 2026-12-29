package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * 工具页的纯计算层（批次 2；批次 66 改走 Giac）。
 *
 * 保留 Dart parity 的公开 API/返回结构/校验文案；所有数值公式（统计量、概率、
 * 卷积、几何、组合数、二分迭代、方差等）都拼成 Giac 表达式交 Giac 求值，
 * Kotlin 只做输入校验、表达式拼接与结果解析/排版。
 */
const val TOOL_EPS = 1e-9

class ToolInputException(message: String) : Exception(message)

private val FRACTION_NUMBER = Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*/\\s*([+-]?\\d+(?:\\.\\d+)?)$")
private val LIST_SPLIT = Regex("[\\s,，]+")

private fun glit(v: Double): String {
    if (!v.isFinite()) throw ToolInputException("输入必须是有限实数")
    if (v == 0.0) return "0"
    val plain = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()
    val neg = plain.startsWith("-")
    val body = if (neg) plain.substring(1) else plain
    val dot = body.indexOf('.')
    val sign = if (neg) "-" else ""
    if (dot < 0) return "($sign$body)"
    val digits = body.replace(".", "")
    val num = digits.trimStart('0').ifEmpty { "0" }
    if (num == "0") return "0"
    val scale = body.length - dot - 1
    val den = if (scale <= 0) "1" else "1" + "0".repeat(scale)
    return "($sign$num/$den)"
}

private fun gEval(expr: String): String = GiacMath.eval(expr)

private fun parseGiacNumber(raw: String): Double {
    val s = raw.trim().replace(" ", "")
    if (Regex("^-?0\\.-0+$").matches(s)) return 0.0
    return when (s.lowercase()) {
        "infinity", "+infinity", "inf" -> Double.POSITIVE_INFINITY
        "-infinity", "-inf" -> Double.NEGATIVE_INFINITY
        "undef", "nan", "-nan" -> Double.NaN
        else -> s.toDouble()
    }
}

private fun gDouble(expr: String): Double =
    parseGiacNumber(gEval("evalf(($expr), 15)"))

private fun gDoubleList(expr: String): List<Double> =
    GiacMath.parseList(gEval("evalf($expr, 15)")).map { parseGiacNumber(it) }

private fun gBool(expr: String): Boolean {
    val r = gEval(expr).trim()
    return r == "1" || r.equals("true", ignoreCase = true)
}

private fun sumOf(terms: List<String>): String =
    if (terms.isEmpty()) "0" else terms.joinToString("+", "(", ")")

fun parseNumber(raw: String, label: String): Double {
    val t = raw.trim()
    if (t.isEmpty()) throw ToolInputException("请填写「$label」")
    val fraction = FRACTION_NUMBER.find(t)
    if (fraction != null) {
        // 批次 92：引擎错误（内核卡死 / 求值超时）必须原样透传，只有解析不出数值才报「不是有效数字」。
        val v = try {
            gDouble("($t)")
        } catch (e: NumberFormatException) {
            throw ToolInputException("「$label」不是有效数字：$t")
        }
        if (!v.isFinite()) throw ToolInputException("「$label」不是有效数字：$t")
        return v
    }
    val v = t.toDoubleOrNull()
    if (v == null || !v.isFinite()) {
        throw ToolInputException("「$label」不是有效数字：$t")
    }
    return v
}

fun parseNumberList(raw: String, label: String): List<Double> {
    val t = raw.trim()
    if (t.isEmpty()) throw ToolInputException("请填写「$label」")
    val parts = t.split(LIST_SPLIT).filter { it.isNotEmpty() }
    if (parts.isEmpty()) throw ToolInputException("请填写「$label」")
    return parts.map { parseNumber(it, label) }
}

fun parseInteger(raw: String, label: String): Int {
    val t = raw.trim()
    if (t.isEmpty()) throw ToolInputException("请填写「$label」")
    return t.toIntOrNull()
        ?: throw ToolInputException("「$label」必须是整数，现在是「$t」")
}

fun formatNumber(v: Double): String {
    if (v == 0.0) return "0"
    if (v.isNaN()) return "NaN"
    if (v.isInfinite()) return if (v > 0) "Infinity" else "-Infinity"
    val rounded = BigDecimal.valueOf(v)
        .round(MathContext(12, RoundingMode.HALF_EVEN))
        .stripTrailingZeros()
    val exp = rounded.precision() - rounded.scale() - 1
    if (exp < -6 || exp >= 12) {
        val digits = rounded.unscaledValue().abs().toString().padEnd(12, '0').take(12)
        val mantissa = if (digits.length == 1) digits else "${digits[0]}.${digits.substring(1)}"
        val sign = if (rounded.signum() < 0) "-" else ""
        val expText = if (exp >= 0) "+$exp" else "$exp"
        return "$sign${mantissa}e$expText"
    }
    return rounded.toPlainString()
}

// ---------------------------------------------------------------------------
// 直方图
// ---------------------------------------------------------------------------

class HistogramResult(
    val mean: Double,
    val variance: Double,
    val median: Double,
    val percentile: Double?,
    val edges: List<Double>,
    val heights: List<Double>,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("mean", mean)
        put("variance", variance)
        put("median", median)
        percentile?.let { put("percentile", it) }
        put("edges", JSONArray(edges))
        put("heights", JSONArray(heights))
    }
}

fun computeHistogram(
    a: Double,
    d: Double,
    frequencies: List<Double>,
    percentile: Double?,
): HistogramResult {
    if (frequencies.isEmpty()) throw ToolInputException("请至少填一个频率")
    if (!a.isFinite()) throw ToolInputException("起点 a 必须是有限实数")
    if (d == 0.0) throw ToolInputException("组距 d 不能为 0")
    if (!d.isFinite() || d < 0.0) throw ToolInputException("组距 d 必须大于 0")
    if (percentile != null && !(percentile > 0 && percentile < 1)) {
        throw ToolInputException("百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75）")
    }
    for (f in frequencies) {
        if (!f.isFinite() || f < 0) throw ToolInputException("各组频率必须是非负有限实数")
    }
    val fTerms = frequencies.map { glit(it) }
    val sumExpr = sumOf(fTerms)
    val sumDiff = gDouble("abs(($sumExpr)-1)")
    if (sumDiff > TOOL_EPS) {
        throw ToolInputException("各组频率之和必须为 1，当前为 ${formatNumber(gDouble(sumExpr))}")
    }

    val n = frequencies.size
    fun midLit(i: Int): String = "(${glit(a)}+($i)*${glit(d)}+${glit(d)}/2)"
    val meanExpr = sumOf((0 until n).map { i -> "(${midLit(i)})*${glit(frequencies[i])}" })
    val meanRaw = gEval("evalf(($meanExpr), 15)")
    val varianceExpr = sumOf(
        (0 until n).map { i -> "(((${midLit(i)})-($meanRaw))^2)*${glit(frequencies[i])}" },
    )
    val quantileIdx = { p: Double ->
        var idx = n - 1
        var acc = "0"
        for (i in 0 until n) {
            acc = "($acc)+${glit(frequencies[i])}"
            if (gBool("(($acc))>(${glit(p)})")) {
                idx = i
                break
            }
        }
        idx
    }
    val medianIdx = quantileIdx(0.5)
    val pctIdx = percentile?.let { quantileIdx(it) }
    fun quantileExpr(idx: Int, p: Double): String {
        val prev = sumOf((0 until idx).map { i -> glit(frequencies[i]) })
        return "(${glit(a)}+($idx)*${glit(d)}+((${glit(p)})-($prev))/${glit(frequencies[idx])}*${glit(d)})"
    }
    val median = gDouble(quantileExpr(medianIdx, 0.5))
    val pctVal = if (percentile != null && pctIdx != null) {
        gDouble(quantileExpr(pctIdx, percentile))
    } else {
        null
    }
    val edges = gDoubleList(
        "[" + (0..n).joinToString(",") { i -> "(${glit(a)}+($i)*${glit(d)})" } + "]",
    )
    val heights = (0 until n).map { i ->
        gDouble("(${glit(frequencies[i])})/(${glit(d)})")
    }
    return HistogramResult(
        mean = gDouble(meanExpr),
        variance = gDouble(varianceExpr),
        median = median,
        percentile = pctVal,
        edges = edges,
        heights = heights,
    )
}

// ---------------------------------------------------------------------------
// 线性回归
// ---------------------------------------------------------------------------

class DataPoint(val x: Double, val y: Double) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("x", x)
        put("y", y)
    }
}

class RegressionResult(
    val xMean: Double,
    val yMean: Double,
    val sxx: Double,
    val syy: Double,
    val sxy: Double,
    val r: Double,
    val slope: Double,
    val intercept: Double,
    val sse: Double,
    val r2: Double,
    val points: List<DataPoint>,
    val minX: Double,
    val maxX: Double,
    val lineStartY: Double,
    val lineEndY: Double,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("xMean", xMean)
        put("yMean", yMean)
        put("sxx", sxx)
        put("syy", syy)
        put("sxy", sxy)
        put("r", r)
        put("slope", slope)
        put("intercept", intercept)
        put("sse", sse)
        put("r2", r2)
        put("points", JSONArray().apply { for (p in points) put(p.toJson()) })
        put("line", JSONObject().apply {
            put("x0", minX)
            put("y0", lineStartY)
            put("x1", maxX)
            put("y1", lineEndY)
        })
    }
}

fun computeRegression(x: List<Double>, y: List<Double>): RegressionResult {
    if (x.isEmpty() || y.isEmpty()) throw ToolInputException("请输入 x 和 y 的数据")
    if (x.size != y.size) {
        throw ToolInputException("x 和 y 的个数必须一致（现在是 ${x.size} 和 ${y.size}）")
    }
    val n = x.size
    if (n < 2) throw ToolInputException("至少需要两个数据点")
    if (x.all { it == x[0] }) {
        throw ToolInputException("x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）")
    }
    if (y.all { it == y[0] }) {
        throw ToolInputException("y 的取值不能全部相同（Σ(y−ȳ)² = 0，无法计算相关系数）")
    }

    val xs = x.map { glit(it) }
    val ys = y.map { glit(it) }
    val mx = sumOf(xs)
    val my = sumOf(ys)
    val xMeanExpr = "(($mx)/($n))"
    val yMeanExpr = "(($my)/($n))"
    val sxxExpr = sumOf((0 until n).map { i -> "(((${xs[i]})-($xMeanExpr))^2)" })
    val syyExpr = sumOf((0 until n).map { i -> "(((${ys[i]})-($yMeanExpr))^2)" })
    val sxyExpr = sumOf((0 until n).map { i -> "(((${xs[i]})-($xMeanExpr))*(((${ys[i]})-($yMeanExpr))))" })
    val bExpr = "(($sxyExpr)/($sxxExpr))"
    val aExpr = "(($yMeanExpr)-($bExpr)*($xMeanExpr))"
    val sseExpr = sumOf((0 until n).map { i -> "(((${ys[i]})-(($aExpr)+($bExpr)*(${xs[i]})))^2)" })
    val rExpr = "(($sxyExpr)/sqrt(($sxxExpr)*($syyExpr)))"
    val r2Expr = "1-($sseExpr)/($syyExpr)"
    val vals = gDoubleList("[$xMeanExpr, $yMeanExpr, $sxxExpr, $syyExpr, $sxyExpr, $rExpr, $bExpr, $aExpr, $sseExpr, $r2Expr]")
    val lineVals = gDoubleList(
        "[min([${xs.joinToString(",")}]), max([${xs.joinToString(",")}]), " +
            "($aExpr)+($bExpr)*min([${xs.joinToString(",")}]), " +
            "($aExpr)+($bExpr)*max([${xs.joinToString(",")}])]",
    )
    var r = vals[5]
    if (!r.isFinite()) r = 0.0
    if (r < -1.0) r = -1.0
    if (r > 1.0) r = 1.0
    var r2 = vals[9]
    if (!r2.isFinite()) r2 = 0.0
    if (r2 < 0.0) r2 = 0.0
    if (r2 > 1.0) r2 = 1.0
    return RegressionResult(
        xMean = vals[0],
        yMean = vals[1],
        sxx = vals[2],
        syy = vals[3],
        sxy = vals[4],
        r = r,
        slope = vals[6],
        intercept = vals[7],
        sse = vals[8],
        r2 = r2,
        points = List(n) { i -> DataPoint(x[i], y[i]) },
        minX = lineVals[0],
        maxX = lineVals[1],
        lineStartY = lineVals[2],
        lineEndY = lineVals[3],
    )
}

// ---------------------------------------------------------------------------
// 卡方检验
// ---------------------------------------------------------------------------

class ChiSquareResult(val k2: Double, val proportions: List<Double>) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("k2", k2)
        put("proportions", JSONArray(proportions))
    }
}

fun computeChiSquare(a: Double, b: Double, c: Double, d: Double): ChiSquareResult {
    for (v in listOf(a, b, c, d)) {
        if (!v.isFinite()) throw ToolInputException("列联表计数必须是有限实数")
        if (v < 0) throw ToolInputException("列联表计数不能为负数")
    }
    if (gDouble("(${glit(a)}+${glit(b)})") == 0.0) throw ToolInputException("第一行的计数不能全为 0（a+b = 0）")
    if (gDouble("(${glit(c)}+${glit(d)})") == 0.0) throw ToolInputException("第二行的计数不能全为 0（c+d = 0）")
    if (gDouble("(${glit(a)}+${glit(c)})") == 0.0) throw ToolInputException("第一列的计数不能全为 0（a+c = 0）")
    if (gDouble("(${glit(b)}+${glit(d)})") == 0.0) throw ToolInputException("第二列的计数不能全为 0（b+d = 0）")

    val A = glit(a); val B = glit(b); val C = glit(c); val D = glit(d)
    val k2Expr = "(($A+$B+$C+$D)*(($A*$D-$B*$C)^2)/(($A+$B)*($C+$D)*($A+$C)*($B+$D)))"
    val propExpr = "[($A)/(($A)+($B)), ($B)/(($A)+($B)), ($C)/(($C)+($D)), ($D)/(($C)+($D))]"
    val vals = gDoubleList("[$k2Expr]")
    val props = gDoubleList(propExpr)
    return ChiSquareResult(k2 = vals[0], proportions = props)
}

// ---------------------------------------------------------------------------
// 混合方差
// ---------------------------------------------------------------------------

class MixedVarianceResult(val mean: Double, val variance: Double) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("mean", mean)
        put("variance", variance)
    }
}

fun computeMixedVariance(
    sizes: List<Double>,
    means: List<Double>,
    variances: List<Double>,
): MixedVarianceResult {
    if (sizes.isEmpty()) {
        throw ToolInputException("请至少填写一组数据（各层样本量、均值、方差都要填）")
    }
    if (sizes.size != means.size || sizes.size != variances.size) {
        throw ToolInputException(
            "三组数据的个数必须一致（现在是 ${sizes.size}、${means.size}、${variances.size}）",
        )
    }
    for (n in sizes) {
        if (!n.isFinite() || n < 0) throw ToolInputException("各层样本量必须是非负实数")
    }
    for (m in means) {
        if (!m.isFinite()) throw ToolInputException("各层均值必须是有限实数")
    }
    for (v in variances) {
        if (!v.isFinite() || v < 0) throw ToolInputException("各层方差必须是非负实数")
    }
    val ns = sizes.map { glit(it) }
    val ms = means.map { glit(it) }
    val vs = variances.map { glit(it) }
    val totalExpr = sumOf(ns)
    if (gDouble(totalExpr) == 0.0) throw ToolInputException("各层样本量之和不能为 0")
    val weightedExpr = sumOf(ns.indices.map { i -> "(${ns[i]})*(${ms[i]})" })
    val meanExpr = "(($weightedExpr)/($totalExpr))"
    val varianceExpr = "(${sumOf(ns.indices.map { i ->
        "(${ns[i]})*(${vs[i]}+((${ms[i]})-($meanExpr))^2)"
    })})/($totalExpr)"
    val vals = gDoubleList("[$meanExpr, $varianceExpr]")
    return MixedVarianceResult(vals[0], vals[1])
}

// ---------------------------------------------------------------------------
// 统计图表
// ---------------------------------------------------------------------------

class StatisticalChartsResult(
    val type: String,
    val labels: List<String>,
    val values: List<Double>,
    val minY: Double,
    val maxY: Double,
    val percentages: List<Double>?,
    val radarSupported: Boolean,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type)
        put("labels", JSONArray(labels))
        put("values", JSONArray(values))
        put("minY", minY)
        put("maxY", maxY)
        percentages?.let { put("percentages", JSONArray(it)) }
        put("radarSupported", radarSupported)
    }
}

val statisticalChartTypes = listOf("bar", "line", "pie", "radar")

fun computeStatisticalCharts(
    type: String,
    rows: List<List<String>>,
): StatisticalChartsResult {
    if (type !in statisticalChartTypes) throw ToolInputException("未知图表类型：$type")

    val labels = mutableListOf<String>()
    val values = mutableListOf<Double>()
    for (i in rows.indices) {
        val row = rows[i]
        val label = row.getOrNull(0)?.trim() ?: ""
        val raw = row.getOrNull(1)?.trim() ?: ""
        if (label.isEmpty() && raw.isEmpty()) continue
        if (raw.isEmpty()) throw ToolInputException("第 ${i + 1} 行的数值不能为空")
        // 批次 91：与其它工具一致支持分数（1/2、3/4），原先只认纯小数。
        // 批次 92：引擎错误原样透传（不再被 runCatching 吞成「不是有效数字」），语法错误仍按行号报错。
        val v = try {
            parseNumber(raw, "数值")
        } catch (e: ToolInputException) {
            throw if (e.message?.startsWith("「数值」") == true) {
                ToolInputException("第 ${i + 1} 行的「$raw」不是有效数字")
            } else {
                e
            }
        }
        if (!v.isFinite()) {
            throw ToolInputException("第 ${i + 1} 行的「$raw」不是有效数字")
        }
        if (type == "pie" && v < 0.0) {
            throw ToolInputException("饼图的数值不能为负数（第 ${i + 1} 行：$raw）")
        }
        values.add(v)
        labels.add(if (label.isEmpty()) "第${i + 1}项" else label)
    }
    if (values.isEmpty()) throw ToolInputException("请至少填写一行有效数据")

    val vec = "[" + values.joinToString(",") { glit(it) } + "]"
    val minExpr = "min($vec)"
    val maxExpr = "max($vec)"
    val minVal = gDouble(minExpr)
    val maxVal = gDouble(maxExpr)
    val minY = if (minVal >= 0) 0.0 else gDouble("($minExpr)*1.2")
    val maxY = if (maxVal <= 0) 1.0 else gDouble("($maxExpr)*1.2")
    val percentages = if (type == "pie") {
        val totalExpr = sumOf(values.map { glit(it) })
        val total = gDouble("($totalExpr)")
        if (!total.isFinite()) throw ToolInputException("饼图数值之和过大")
        if (total == 0.0) {
            emptyList()
        } else {
            gDoubleList("[${values.joinToString(",") { "(${glit(it)})/($totalExpr)*100" }}]")
        }
    } else {
        null
    }
    return StatisticalChartsResult(
        type = type,
        labels = labels,
        values = values,
        minY = minY,
        maxY = maxY,
        percentages = percentages,
        radarSupported = values.size >= 3,
    )
}

// ---------------------------------------------------------------------------
// 二项 / 超几何
// ---------------------------------------------------------------------------

class DiscreteDistributionResult(
    val mean: Double,
    val variance: Double,
    val start: Int,
    val probabilities: List<Double>,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("mean", mean)
        put("variance", variance)
        put("start", start)
        put("probabilities", JSONArray(probabilities))
    }
}

fun computeBinomial(n: Int, p: Double): DiscreteDistributionResult {
    if (n < 0) throw ToolInputException("试验次数 n 必须是非负整数，现在是「$n」")
    if (n > 100000) throw ToolInputException("试验次数 n 过大（上限 100000）")
    if (!(p >= 0 && p <= 1)) {
        throw ToolInputException("成功概率 p 必须在 0 到 1 之间，现在是「$p」")
    }
    val pL = glit(p)
    val probabilities = when {
        p == 0.0 -> List(n + 1) { i -> if (i == 0) 1.0 else 0.0 }
        p == 1.0 -> List(n + 1) { i -> if (i == n) 1.0 else 0.0 }
        else -> gDoubleList(
            "[" + (0..n).joinToString(",") { i ->
                "binomial($n,$i)*($pL)^($i)*(1-($pL))^($n-($i))"
            } + "]",
        ).map { if (!it.isFinite() || it < 0.0) 0.0 else if (it > 1.0) 1.0 else it }
    }
    val mv = gDoubleList("[$n*$pL, $n*$pL*(1-$pL)]")
    return DiscreteDistributionResult(
        mean = mv[0],
        variance = mv[1],
        start = 0,
        probabilities = probabilities,
    )
}

fun computeHypergeometric(
    total: Int,
    good: Int,
    draw: Int,
): DiscreteDistributionResult {
    if (total <= 1) {
        throw ToolInputException("总数 N 必须大于 1（方差公式要除以 N-1）")
    }
    if (total > 100000) {
        throw ToolInputException("总数 N 过大（上限 100000）")
    }
    if (good < 0 || good > total) {
        throw ToolInputException("满足条件数 M 必须在 0 到 N 之间（现在是 $good，N = $total）")
    }
    if (draw < 0 || draw > total) {
        throw ToolInputException("抽取数 n 必须在 0 到 N 之间（现在是 $draw，N = $total）")
    }
    val bounds = gDoubleList(
        "[max(0,($draw)-(($total)-($good))), min(($draw),($good))]",
    )
    val start = bounds[0].toInt()
    val end = bounds[1].toInt()
    val probabilities = (start..end).map { k ->
        gDouble(
            "(binomial($good,$k)*binomial($total-$good,$draw-$k))/binomial($total,$draw)",
        )
    }.map { if (!it.isFinite() || it < 0.0) 0.0 else if (it > 1.0) 1.0 else it }
    val mv = gDoubleList(
        "[(($draw)*($good))/($total), " +
            "(($draw)*($good)*(($total)-($good))*(($total)-($draw)))/(($total)*($total)*(($total)-1))]",
    )
    return DiscreteDistributionResult(
        mean = mv[0],
        variance = mv[1],
        start = start,
        probabilities = probabilities,
    )
}

fun logGamma(x0: Double): Double {
    if (!x0.isFinite() || x0 <= 0.0) {
        throw IllegalArgumentException("logGamma 只定义在正实数上：$x0")
    }
    return gDouble("log(gamma(${glit(x0)}))")
}

fun logChoose(n: Int, k: Int): Double {
    if (k < 0 || k > n) return Double.NEGATIVE_INFINITY
    return gDouble("log(gamma(${n + 1})/(gamma(${k + 1})*gamma(${n - k + 1})))")
}

// ---------------------------------------------------------------------------
// 数值与几何
// ---------------------------------------------------------------------------

/** 拼幂和：常数项不写 `x^0`（Giac 中 `0^0` 为 undef，x=0 时整式会变 undef）。 */
private fun polyPowerTerms(coefficients: List<Double>, xExpr: String): List<String> =
    coefficients.mapIndexed { i, c ->
        if (i == 0) "(${glit(c)})" else "(${glit(c)})*($xExpr)^($i)"
    }

fun evalPolynomial(coefficients: List<Double>, x: Double): Double {
    if (coefficients.isEmpty()) throw ToolInputException("请至少填一个多项式系数")
    val terms = polyPowerTerms(coefficients, glit(x))
    return gDouble(sumOf(terms))
}

class BisectionRow(
    val iteration: Int,
    val a: Double,
    val b: Double,
    val c: Double,
    val fc: Double,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("iteration", iteration)
        put("a", a)
        put("b", b)
        put("c", c)
        put("fc", fc)
    }
}

class BisectionResult(
    val root: Double,
    val iterations: Int,
    val error: Double,
    val rows: List<BisectionRow>,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("root", root)
        put("iterations", iterations)
        put("error", error)
        put("rows", JSONArray().apply { for (r in rows) put(r.toJson()) })
    }
}

/** 多项式系数版二分法（表达式由 Giac 执行；替代旧 Kotlin lambda 迭代）。 */
fun computeBisectionPolynomial(
    coefficients: List<Double>,
    a: Double,
    b: Double,
    tolerance: Double,
    maxIterations: Int,
): BisectionResult {
    if (tolerance <= 0.0 || !tolerance.isFinite()) {
        throw ToolInputException("精度 tolerance 必须大于 0")
    }
    if (maxIterations <= 0) throw ToolInputException("最大迭代次数必须是正整数")
    if (maxIterations > 100000) throw ToolInputException("最大迭代次数过大（上限 100000）")
    if (!a.isFinite() || !b.isFinite() || a >= b) {
        throw ToolInputException("区间左端点必须小于右端点")
    }
    // 批次 70：全程精确有理数（Giac 整数/分数），不做 evalf 近似；宽端点不会溢出。
    val terms = polyPowerTerms(coefficients, "x")
    val fExpr = if (terms.isEmpty()) "0" else sumOf(terms)
    // 内部辅助函数只在本工具求值期间存在：定义前先清残留，结束（含异常路径）统一 purge，
    // 避免 pua_legacy_* 进入用户会话变量、会话 defs 与 session.json。
    purgeLegacyBisection()
    val raw = try {
        defineLegacyBisection(fExpr)
        gEval("$LEGACY_BIS_RUN((${glit(a)}),(${glit(b)}),(${glit(tolerance)}),$maxIterations)")
    } finally {
        purgeLegacyBisection()
    }
    val parsed = GiacMath.parseResultList(raw)
    val rootToken = (parsed.getOrNull(0) as? String)
        ?.trim()?.removeSurrounding("\"") ?: ""
    if (rootToken == "undef") {
        throw ToolInputException("函数在区间端点处无定义或不是实数")
    }
    if (rootToken == "sign") {
        throw ToolInputException("函数在区间两端点必须异号")
    }
    val root = parseGiacNumber(rootToken)
    if (!root.isFinite()) throw ToolInputException("函数在区间端点处无定义或不是实数")
    val iterations = (parsed.getOrNull(1) as? String)?.trim()?.toIntOrNull() ?: 0
    val error = (parsed.getOrNull(2) as? String)?.let { parseGiacNumber(it) }
        ?: Double.POSITIVE_INFINITY
    val rowItems = parsed.getOrNull(3) as? List<*> ?: emptyList<Any>()
    val rows = rowItems.mapNotNull { item ->
        val r = item as? List<*> ?: return@mapNotNull null
        BisectionRow(
            iteration = r[0].toString().trim().toInt(),
            a = parseGiacNumber(r[1].toString()),
            b = parseGiacNumber(r[2].toString()),
            c = parseGiacNumber(r[3].toString()),
            fc = parseGiacNumber(r[4].toString()),
        )
    }
    return BisectionResult(root, iterations, error, rows)
}

private const val LEGACY_BIS_FN = "pua_legacy_bis_f_66"
private const val LEGACY_BIS_RUN = "pua_legacy_bis_66"

private fun defineLegacyBisection(fExpr: String) {
    gEval("$LEGACY_BIS_FN(x) := ($fExpr)")
    val body = "{" +
        "local lo,hi,fa,fb,c,fc,i,rows;" +
        "lo:=a;hi:=b;" +
        "fa:=$LEGACY_BIS_FN(lo);" +
        "fb:=$LEGACY_BIS_FN(hi);" +
        "if (fa<=0 && fa>=0) { return [evalf(lo,15),0,0,[]]; }" +
        "if (fb<=0 && fb>=0) { return [evalf(hi,15),0,0,[]]; }" +
        "if ((fa>0 && fb>0) || (fa<0 && fb<0)) { return [\"sign\",-1,0,[]]; }" +
        "rows:=[];i:=0;c:=(lo+hi)/2;" +
        "while (abs(hi-lo)>tol && i<maxi) {" +
        "c:=(lo+hi)/2;" +
        "if (c<=lo || c>=hi) { break; }" +
        "fc:=$LEGACY_BIS_FN(c);" +
        "i:=i+1;" +
        "rows:=append(rows,[i,evalf(lo,15),evalf(hi,15),evalf(c,15),evalf(fc,15)]);" +
        "if (fc<=0 && fc>=0) { lo:=c; hi:=c; break; }" +
        "if ((fa<0 && fc>0) || (fa>0 && fc<0)) { hi:=c; } else { lo:=c; fa:=fc; }" +
        "};" +
        "return [evalf(c,15),i,evalf(abs(hi-lo),15),rows];" +
        "}"
    gEval("$LEGACY_BIS_RUN(a,b,tol,maxi) := $body")
}

/** 清理二分法内部辅助函数；清理失败不掩盖主流程结果或异常。 */
private fun purgeLegacyBisection() {
    try { gEval("purge($LEGACY_BIS_FN)") } catch (_: Exception) {}
    try { gEval("purge($LEGACY_BIS_RUN)") } catch (_: Exception) {}
}

// ---------------------------------------------------------------------------
// 法向量 / 卷积 / 圆 / 对称 / 组合
// ---------------------------------------------------------------------------

class VectorNormalResult(val x: Double, val y: Double, val z: Double) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("x", x); put("y", y); put("z", z)
    }
}

fun computeVectorNormal(
    ax: Double, ay: Double, az: Double,
    bx: Double, by: Double, bz: Double,
    cx: Double, cy: Double, cz: Double,
): VectorNormalResult {
    for (v in listOf(ax, ay, az, bx, by, bz, cx, cy, cz)) {
        if (!v.isFinite()) throw ToolInputException("坐标必须是有限实数")
    }
    if (ax == bx && ay == by && az == bz) {
        throw ToolInputException("A 与 B 不能是同一个点（AB 为零向量）")
    }
    if (ax == cx && ay == cy && az == cz) {
        throw ToolInputException("A 与 C 不能是同一个点（AC 为零向量）")
    }
    if (bx == cx && by == cy && bz == cz) {
        throw ToolInputException("B 与 C 不能是同一个点（BC 为零向量）")
    }
    val A = listOf(ax, ay, az).map { glit(it) }
    val B = listOf(bx, by, bz).map { glit(it) }
    val C = listOf(cx, cy, cz).map { glit(it) }
    val ab = (0..2).map { i -> "((${B[i]})-(${A[i]}))" }
    val ac = (0..2).map { i -> "((${C[i]})-(${A[i]}))" }
    val nx = "((${ab[1]})*(${ac[2]})-(${ab[2]})*(${ac[1]}))"
    val ny = "((${ab[2]})*(${ac[0]})-(${ab[0]})*(${ac[2]}))"
    val nz = "((${ab[0]})*(${ac[1]})-(${ab[1]})*(${ac[0]}))"
    val normRatio = "sqrt(($nx)^2+($ny)^2+($nz)^2)/sqrt((${ab[0]})^2+(${ab[1]})^2+(${ab[2]})^2)/" +
        "sqrt((${ac[0]})^2+(${ac[1]})^2+(${ac[2]})^2)"
    val normalized = gDouble(normRatio)
    if (!normalized.isFinite() || normalized <= 1e-12) {
        throw ToolInputException("三点共线（AB × AC 为零向量）")
    }
    val n = gDoubleList("[$nx,$ny,$nz]")
    return VectorNormalResult(n[0], n[1], n[2])
}

class ConvolutionResult(
    val values: List<Double>,
    val probabilities: List<Double>,
    val total: Double,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("values", JSONArray(values))
        put("probabilities", JSONArray(probabilities))
        put("total", total)
    }
}

fun computeConvolution(
    xValues: List<Double>,
    xProbabilities: List<Double>,
    yValues: List<Double>,
    yProbabilities: List<Double>,
): ConvolutionResult {
    if (xValues.isEmpty() || yValues.isEmpty()) {
        throw ToolInputException("请至少填写一行分布数据")
    }
    if (xValues.size != xProbabilities.size) {
        throw ToolInputException("X 的取值与概率个数必须一致")
    }
    if (yValues.size != yProbabilities.size) {
        throw ToolInputException("Y 的取值与概率个数必须一致")
    }
    for (v in xValues + xProbabilities + yValues + yProbabilities) {
        if (!v.isFinite()) throw ToolInputException("取值与概率必须是有限实数")
    }
    for (p in xProbabilities + yProbabilities) {
        if (p < 0.0) throw ToolInputException("概率不能为负数")
    }
    val sumXExpr = sumOf(xProbabilities.map { glit(it) })
    if (gBool("abs(($sumXExpr)-1)>${glit(TOOL_EPS)}")) {
        throw ToolInputException("X 的概率之和必须为 1")
    }
    val sumYExpr = sumOf(yProbabilities.map { glit(it) })
    if (gBool("abs(($sumYExpr)-1)>${glit(TOOL_EPS)}")) {
        throw ToolInputException("Y 的概率之和必须为 1")
    }

    val sums = mutableListOf<Double>()
    val probs = mutableListOf<Double>()
    for (i in xValues.indices) {
        for (j in yValues.indices) {
            sums.add(gDouble("(${glit(xValues[i])})+(${glit(yValues[j])})"))
            probs.add(gDouble("(${glit(xProbabilities[i])})*(${glit(yProbabilities[j])})"))
        }
    }
    val order = sums.indices.sortedWith(compareBy<Int> { sums[it] }.thenBy { it })
    val values = mutableListOf<Double>()
    val outProbs = mutableListOf<Double>()
    for (k in order) {
        val s = sums[k]
        if (values.isNotEmpty() &&
            gBool("abs((${glit(s)})-(${glit(values.last())}))<=1e-15*(1+abs(${glit(values.last())}))")
        ) {
            val idx = outProbs.size - 1
            outProbs[idx] = gDouble("(${glit(outProbs[idx])})+(${glit(probs[k])})")
        } else {
            values.add(s)
            outProbs.add(probs[k])
        }
    }
    val total = gDouble(sumOf(outProbs.map { glit(it) }))
    return ConvolutionResult(values, outProbs, total)
}

class CircleEquationResult(
    val d: Double,
    val e: Double,
    val f: Double,
    val centerX: Double,
    val centerY: Double,
    val radius: Double,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("d", d); put("e", e); put("f", f)
        put("centerX", centerX); put("centerY", centerY); put("radius", radius)
    }
}

fun computeCircleEquation(
    x1: Double, y1: Double,
    x2: Double, y2: Double,
    x3: Double, y3: Double,
): CircleEquationResult {
    for (v in listOf(x1, y1, x2, y2, x3, y3)) {
        if (!v.isFinite()) throw ToolInputException("坐标必须是有限实数")
    }
    val X1 = glit(x1); val Y1 = glit(y1)
    val X2 = glit(x2); val Y2 = glit(y2)
    val X3 = glit(x3); val Y3 = glit(y3)
    val x2r = "(($X2)-($X1))"; val y2r = "(($Y2)-($Y1))"
    val x3r = "(($X3)-($X1))"; val y3r = "(($Y3)-($Y1))"
    val detExpr = "(($x2r)*($y3r)-($x3r)*($y2r))"
    val det = gDouble(detExpr)
    val spanList = listOf(
        "abs($x2r)", "abs($x3r)", "abs(($x2r)-($x3r))",
        "abs($y2r)", "abs($y3r)", "abs(($y2r)-($y3r))",
    )
    val span = gDouble("max([${spanList.joinToString(",")}])")
    if (!det.isFinite() || gBool("abs($detExpr)<=1e-12*(${glit(span)})*(${glit(span)})")) {
        throw ToolInputException("三点共线（没有外接圆）")
    }
    val r2 = "-((($x2r)^2)+(($y2r)^2))"
    val r3 = "-((($x3r)^2)+(($y3r)^2))"
    val relD = "((($r2)*($y3r)-($y2r)*($r3))/($detExpr))"
    val relE = "((($x2r)*($r3)-($r2)*($x3r))/($detExpr))"
    val dExpr = "(($relD)-2*($X1))"
    val eExpr = "(($relE)-2*($Y1))"
    val fExpr = "(($X1)*($X1)+($Y1)*($Y1)-($relD)*($X1)-($relE)*($Y1))"
    val radiusExpr = "sqrt(($relD)^2+($relE)^2)/2"
    val vals = gDoubleList("[$dExpr, $eExpr, $fExpr, -($dExpr)/2, -($eExpr)/2, $radiusExpr]")
    if (vals.any { !it.isFinite() }) throw ToolInputException("圆的半径不是实数")
    return CircleEquationResult(vals[0], vals[1], vals[2], vals[3], vals[4], vals[5])
}

class SymmetryPointResult(val x: Double, val y: Double) {
    fun toJson(): JSONObject = JSONObject().apply { put("x", x); put("y", y) }
}

class SymmetryLineResult(val a: Double, val b: Double, val c: Double) {
    fun toJson(): JSONObject = JSONObject().apply { put("a", a); put("b", b); put("c", c) }
}

private fun requireFinite(values: List<Double>) {
    for (v in values) if (!v.isFinite()) throw ToolInputException("输入必须是有限实数")
}

private fun requireLine(a: Double, b: Double) {
    if (a == 0.0 && b == 0.0) {
        throw ToolInputException("A 和 B 不能同时为 0（那不是一条直线）")
    }
}

fun computePointAboutLine(
    x: Double,
    y: Double,
    lineA: Double,
    lineB: Double,
    lineC: Double,
): SymmetryPointResult {
    requireFinite(listOf(x, y, lineA, lineB, lineC))
    requireLine(lineA, lineB)
    val A = glit(lineA); val B = glit(lineB); val C = glit(lineC)
    val X = glit(x); val Y = glit(y)
    val denomExpr = "(($A)^2+($B)^2)"
    val denom = gDouble(denomExpr)
    if (!denom.isFinite()) throw ToolInputException("直线系数的绝对值过大（A²+B² 溢出）")
    val tExpr = "((($A)*($X)+($B)*($Y)+($C))/($denomExpr))"
    val rxExpr = "(($X)-2*($A)*($tExpr))"
    val ryExpr = "(($Y)-2*($B)*($tExpr))"
    val vals = gDoubleList("[$rxExpr,$ryExpr]")
    if (vals.any { !it.isFinite() }) throw ToolInputException("对称点坐标溢出")
    return SymmetryPointResult(vals[0], vals[1])
}

fun computeLineAboutPoint(
    lineA: Double,
    lineB: Double,
    lineC: Double,
    x: Double,
    y: Double,
): SymmetryLineResult {
    requireFinite(listOf(lineA, lineB, lineC, x, y))
    requireLine(lineA, lineB)
    val cExpr = "-2*(${glit(lineA)})*(${glit(x)})-2*(${glit(lineB)})*(${glit(y)})-(${glit(lineC)})"
    val c = gDouble(cExpr)
    if (!c.isFinite()) throw ToolInputException("对称直线系数溢出")
    return SymmetryLineResult(lineA, lineB, c)
}

fun computeLineAboutLine(
    p: Double,
    q: Double,
    r: Double,
    axisA: Double,
    axisB: Double,
    axisC: Double,
): SymmetryLineResult {
    requireFinite(listOf(p, q, r, axisA, axisB, axisC))
    requireLine(axisA, axisB)
    requireLine(p, q)
    val P = glit(p); val Q = glit(q); val R = glit(r)
    val A = glit(axisA); val B = glit(axisB); val C = glit(axisC)
    val denomExpr = "(($A)^2+($B)^2)"
    val denom = gDouble(denomExpr)
    if (!denom.isFinite()) throw ToolInputException("直线系数的绝对值过大（A²+B² 溢出）")
    val kExpr = "(2*(($P)*($A)+($Q)*($B))/($denomExpr))"
    val k = gDouble(kExpr)
    if (!k.isFinite()) throw ToolInputException("对称轴系数溢出")
    val vals = gDoubleList(
        "[($P)-($A)*($kExpr), ($Q)-($B)*($kExpr), ($R)-($C)*($kExpr)]",
    )
    if (vals.any { !it.isFinite() }) throw ToolInputException("对称直线系数溢出")
    return SymmetryLineResult(vals[0], vals[1], vals[2])
}

class CycleColoringResult(val count: Long) {
    fun toJson(): JSONObject = JSONObject().apply { put("count", count) }
}

fun computeCycleColoring(n: Int, k: Int): CycleColoringResult {
    if (n < 3) throw ToolInputException("n 要填一个不小于 3 的整数")
    if (k < 1) throw ToolInputException("k 要填一个正整数")
    val even = n.toString().last() in "02468"
    if (k <= 2) {
        val count = if (k == 1) 0L else if (even) 2L else 0L
        return CycleColoringResult(count)
    }
    if (n > 63) throw ToolInputException("n 过大（上限 63）")
    val countExpr = if (even) {
        "((($k)-1)^($n)+(($k)-1))"
    } else {
        "((($k)-1)^($n)-(($k)-1))"
    }
    val countText = gEval(countExpr).trim()
    val count = countText.replace(" ", "").toLongOrNull()
        ?: throw ToolInputException("结果超出 64 位整数范围，请减小 n 或 k")
    return CycleColoringResult(count)
}

class GroupAllocationResult(val stirling: Long, val ways: Long) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("stirling", stirling); put("ways", ways)
    }
}

fun computeGroupAllocation(n: Int, k: Int): GroupAllocationResult {
    if (n < 1) throw ToolInputException("n 要填一个正整数")
    if (n > 20) throw ToolInputException("n 过大（上限 20）")
    if (k < 1) throw ToolInputException("k 要填一个正整数")
    if (k > 20) throw ToolInputException("k 过大（上限 20）")
    if (k > n) return GroupAllocationResult(0L, 0L)
    val waysExpr = (0..k).joinToString("+", "(", ")") { j ->
        "((-1)^($k-($j))*binomial($k,$j)*($j)^($n))"
    }
    val waysText = gEval(waysExpr).trim()
    val ways = waysText.replace(" ", "").toLongOrNull()
        ?: throw ToolInputException("方案数超出 64 位整数范围")
    val sText = gEval("($waysText)/factorial($k)").trim()
    val s = sText.replace(" ", "").toLongOrNull()
        ?: throw ToolInputException("方案数超出 64 位整数范围")
    return GroupAllocationResult(s, ways)
}

class CuoWeiXiangJianResult(val a: Double, val b: Double, val q: Double) {
    fun toJson(): JSONObject = JSONObject().apply { put("a", a); put("b", b); put("q", q) }
}

fun computeCuoWeiXiangJian(a: Double, b: Double, q: Double, m: Int): CuoWeiXiangJianResult {
    for (v in listOf(a, b, q)) {
        if (!v.isFinite()) throw ToolInputException("输入必须是有限实数")
    }
    if (gBool("abs((${glit(q)})-1)<=1e-12")) {
        throw ToolInputException("公比 q 不能等于 1（公式要除以 q−1）")
    }
    if (a == 0.0 && b == 0.0) {
        return CuoWeiXiangJianResult(0.0, 0.0, q)
    }
    if (m < -1025 || m > 1023) {
        throw ToolInputException("指数偏移 m 过大（|m+1| 不能超过 1024）")
    }
    val exp = m + 1
    if (q == 0.0 && exp < 0) throw ToolInputException("公比 q = 0 且指数为负时无定义")
    val qL = glit(q)
    val aL = glit(a)
    val bL = glit(b)
    val avExpr = "(($aL)*(($qL)^($exp))/(($qL)-1))"
    val bvExpr = "((($bL)*(($qL)^($exp))-($avExpr))/(($qL)-1))"
    val vals = gDoubleList("[$avExpr, $bvExpr]")
    if (vals.any { !it.isFinite() }) {
        throw ToolInputException("公比和指数导致结果不是有限实数")
    }
    return CuoWeiXiangJianResult(vals[0], vals[1], q)
}
