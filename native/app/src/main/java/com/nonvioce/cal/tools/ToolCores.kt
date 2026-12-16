package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 工具页的纯计算层（批次 2）。
 *
 * 与 Dart 侧 `lib/tools/xxx_core.dart` 逐函数对应：同样的校验文案、同样的求和
 * 顺序、同样的 log 空间组合数。golden 由 Dart 生成，本文件在 JVM 单测里重放，
 * 不依赖 Android 框架。
 *
 * 浮点比较统一用 [TOOL_EPS] = 1e-9（**绝对**容差，不是相对容差）。double 机器精度约 2.2e-16，
 * 两端只是求和/连乘顺序不同，误差远小于 1e-9；再放宽会掩盖真实算错。
 * 与 Dart `toolEps` 数值和口径一致（频率/概率和校验用绝对差 `> TOOL_EPS`）。
 */
const val TOOL_EPS = 1e-9

class ToolInputException(message: String) : Exception(message)

private val FRACTION_NUMBER = Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*/\\s*([+-]?\\d+(?:\\.\\d+)?)$")
private val LIST_SPLIT = Regex("[\\s,，]+")

fun parseNumber(raw: String, label: String): Double {
    val t = raw.trim()
    if (t.isEmpty()) throw ToolInputException("请填写「$label」")
    val fraction = FRACTION_NUMBER.find(t)
    if (fraction != null) {
        val numerator = fraction.groupValues[1].toDouble()
        val denominator = fraction.groupValues[2].toDouble()
        if (denominator == 0.0) {
            throw ToolInputException("「$label」的分母不能为 0：$t")
        }
        val v = numerator / denominator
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
    // 与 Dart `v.toStringAsPrecision(12)` 对齐：12 位有效数字，十进制指数
    // < -6 或 >= 12 时走 e±N 指数形式（尾数保留 12 位），其余用普通小数并去尾零。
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

    var sum = 0.0
    for (f in frequencies) {
        if (!f.isFinite() || f < 0) throw ToolInputException("各组频率必须是非负有限实数")
        sum += f
    }
    if (abs(sum - 1) > TOOL_EPS) {
        throw ToolInputException("各组频率之和必须为 1，当前为 ${formatNumber(sum)}")
    }

    val n = frequencies.size
    val mids = List(n) { i -> a + i * d + d / 2 }

    var mean = 0.0
    for (i in 0 until n) mean += mids[i] * frequencies[i]

    var variance = 0.0
    for (i in 0 until n) {
        val delta = mids[i] - mean
        variance += delta * delta * frequencies[i]
    }

    fun quantile(p: Double): Double {
        var cum = 0.0
        for (i in 0 until n) {
            cum += frequencies[i]
            if (cum > p) {
                val prev = if (i == 0) 0.0 else cum - frequencies[i]
                return a + i * d + (p - prev) / frequencies[i] * d
            }
        }
        return a + n * d
    }

    return HistogramResult(
        mean = mean,
        variance = variance,
        median = quantile(0.5),
        percentile = percentile?.let { quantile(it) },
        edges = List(n + 1) { i -> a + i * d },
        heights = frequencies.map { it / d },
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
        put("points", JSONArray().apply {
            for (p in points) put(p.toJson())
        })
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
    var xMean = 0.0
    var yMean = 0.0
    for (i in 0 until n) {
        xMean += x[i]
        yMean += y[i]
    }
    xMean /= n
    yMean /= n

    var sxx = 0.0
    var syy = 0.0
    var sxy = 0.0
    for (i in 0 until n) {
        val dx = x[i] - xMean
        val dy = y[i] - yMean
        sxx += dx * dx
        syy += dy * dy
        sxy += dx * dy
    }

    // 退化判据看输入是否全相等，而不是方差精确为 0（0.1 求和误差会让 sxx 非 0）。
    if (x.all { it == x[0] }) {
        throw ToolInputException("x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）")
    }
    if (y.all { it == y[0] }) {
        throw ToolInputException("y 的取值不能全部相同（Σ(y−ȳ)² = 0，无法计算相关系数）")
    }

    val slope = sxy / sxx
    val intercept = yMean - slope * xMean
    // 分开开方避免 sxx·syy 溢出；再 clamp 到 [-1, 1] 抵消舍入误差。
    var r = sxy / sqrt(sxx) / sqrt(syy)
    if (!r.isFinite()) r = 0.0
    if (r < -1.0) r = -1.0
    if (r > 1.0) r = 1.0

    var sse = 0.0
    for (i in 0 until n) {
        val e = y[i] - (intercept + slope * x[i])
        sse += e * e
    }
    var r2 = 1.0 - sse / syy
    if (!r2.isFinite()) r2 = 0.0
    if (r2 < 0.0) r2 = 0.0
    if (r2 > 1.0) r2 = 1.0

    var minX = x[0]
    var maxX = x[0]
    for (v in x) {
        if (v < minX) minX = v
        if (v > maxX) maxX = v
    }

    return RegressionResult(
        xMean = xMean,
        yMean = yMean,
        sxx = sxx,
        syy = syy,
        sxy = sxy,
        r = r,
        slope = slope,
        intercept = intercept,
        sse = sse,
        r2 = r2,
        points = List(n) { i -> DataPoint(x[i], y[i]) },
        minX = minX,
        maxX = maxX,
        lineStartY = intercept + slope * minX,
        lineEndY = intercept + slope * maxX,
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
    if (a + b == 0.0) throw ToolInputException("第一行的计数不能全为 0（a+b = 0）")
    if (c + d == 0.0) throw ToolInputException("第二行的计数不能全为 0（c+d = 0）")
    if (a + c == 0.0) throw ToolInputException("第一列的计数不能全为 0（a+c = 0）")
    if (b + d == 0.0) throw ToolInputException("第二列的计数不能全为 0（b+d = 0）")

    val n = a + b + c + d
    val k2 = n * (a * d - b * c) * (a * d - b * c) /
        ((a + b) * (c + d) * (a + c) * (b + d))

    return ChiSquareResult(
        k2 = k2,
        proportions = listOf(a / (a + b), b / (a + b), c / (c + d), d / (c + d)),
    )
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

    var total = 0.0
    for (n in sizes) {
        if (!n.isFinite() || n < 0) throw ToolInputException("各层样本量必须是非负实数")
        total += n
    }
    for (m in means) {
        if (!m.isFinite()) throw ToolInputException("各层均值必须是有限实数")
    }
    for (v in variances) {
        if (!v.isFinite() || v < 0) throw ToolInputException("各层方差必须是非负实数")
    }
    if (total == 0.0) throw ToolInputException("各层样本量之和不能为 0")

    var weighted = 0.0
    for (i in sizes.indices) weighted += sizes[i] * means[i]
    val mean = weighted / total

    var variance = 0.0
    for (i in sizes.indices) {
        val delta = means[i] - mean
        variance += sizes[i] * (variances[i] + delta * delta)
    }
    variance /= total

    return MixedVarianceResult(mean = mean, variance = variance)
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
        val v = raw.toDoubleOrNull()
        if (v == null || !v.isFinite()) {
            throw ToolInputException("第 ${i + 1} 行的「$raw」不是有效数字")
        }
        if (type == "pie" && v < 0.0) {
            throw ToolInputException("饼图的数值不能为负数（第 ${i + 1} 行：$raw）")
        }
        values.add(v)
        labels.add(if (label.isEmpty()) "第${i + 1}项" else label)
    }
    if (values.isEmpty()) throw ToolInputException("请至少填写一行有效数据")

    var maxV = values.first()
    var minV = values.first()
    for (v in values) {
        if (v > maxV) maxV = v
        if (v < minV) minV = v
    }

    val percentages = if (type == "pie") {
        var total = 0.0
        for (v in values) total += v
        if (!total.isFinite()) throw ToolInputException("饼图数值之和过大")
        if (total == 0.0) emptyList() else values.map { it / total * 100 }
    } else {
        null
    }

    return StatisticalChartsResult(
        type = type,
        labels = labels,
        values = values,
        minY = if (minV >= 0) 0.0 else minV * 1.2,
        maxY = if (maxV <= 0) 1.0 else maxV * 1.2,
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

    val probabilities = when {
        p == 0.0 -> List(n + 1) { i -> if (i == 0) 1.0 else 0.0 }
        p == 1.0 -> List(n + 1) { i -> if (i == n) 1.0 else 0.0 }
        else -> {
            val logP = ln(p)
            val logQ = ln(1 - p)
            List(n + 1) { i ->
                unitClamp(exp(logChoose(n, i) + i * logP + (n - i) * logQ))
            }
        }
    }

    return DiscreteDistributionResult(
        mean = n * p,
        variance = n * p * (1 - p),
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

    val start = max(0, draw - (total - good))
    val end = min(draw, good)
    val denominator = logChoose(total, draw)
    val probabilities = (start..end).map { k ->
        unitClamp(exp(logChoose(good, k) + logChoose(total - good, draw - k) - denominator))
    }

    return DiscreteDistributionResult(
        mean = draw.toDouble() * good / total,
        variance = draw.toDouble() * good * (total - good) * (total - draw) /
            (total.toDouble() * total * (total - 1)),
        start = start,
        probabilities = probabilities,
    )
}

private val LANCZOS = doubleArrayOf(
    0.99999999999980993,
    676.5203681218851,
    -1259.1392167224028,
    771.32342877765313,
    -176.61502916214059,
    12.507343278686905,
    -0.13857109526572012,
    9.9843695780195716e-6,
    1.5056327351493116e-7,
)

/** 概率必须落在 [0, 1]：大 n 的浮点误差可能让值略超界或成 NaN。 */
private fun unitClamp(v: Double): Double {
    if (!v.isFinite() || v < 0.0) return 0.0
    if (v > 1.0) return 1.0
    return v
}

fun logGamma(x0: Double): Double {
    if (!x0.isFinite() || x0 <= 0.0) {
        throw IllegalArgumentException("logGamma 只定义在正实数上：$x0")
    }
    if (x0 < 0.5) {
        return ln(Math.PI / sin(Math.PI * x0)) - logGamma(1 - x0)
    }
    val x = x0 - 1
    var a = LANCZOS[0]
    val t = x + 7.5
    for (i in 1 until LANCZOS.size) a += LANCZOS[i] / (x + i)
    return 0.5 * ln(2 * Math.PI) + (x + 0.5) * ln(t) - t + ln(a)
}

fun logChoose(n: Int, k: Int): Double {
    if (k < 0 || k > n) return Double.NEGATIVE_INFINITY
    return logGamma(n + 1.0) - logGamma(k + 1.0) - logGamma(n - k + 1.0)
}

// ---------------------------------------------------------------------------
// 批次 3：数值与几何 8 个工具
// ---------------------------------------------------------------------------

fun evalPolynomial(coefficients: List<Double>, x: Double): Double {
    if (coefficients.isEmpty()) throw ToolInputException("请至少填一个多项式系数")
    var acc = 0.0
    for (i in coefficients.indices.reversed()) {
        acc = acc * x + coefficients[i]
    }
    return acc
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

fun computeBisection(
    a: Double,
    b: Double,
    tolerance: Double,
    maxIterations: Int,
    f: (Double) -> Double,
): BisectionResult {
    if (tolerance <= 0.0 || !tolerance.isFinite()) {
        throw ToolInputException("精度 tolerance 必须大于 0")
    }
    if (maxIterations <= 0) {
        throw ToolInputException("最大迭代次数必须是正整数")
    }
    if (maxIterations > 100000) {
        throw ToolInputException("最大迭代次数过大（上限 100000）")
    }
    if (!a.isFinite() || !b.isFinite() || a >= b) {
        throw ToolInputException("区间左端点必须小于右端点")
    }

    val fa = f(a)
    val fb = f(b)
    if (!fa.isFinite() || !fb.isFinite()) {
        throw ToolInputException("函数在区间端点处无定义或不是实数")
    }
    if (fa == 0.0) {
        return BisectionResult(a, 0, 0.0, emptyList())
    }
    if (fb == 0.0) {
        return BisectionResult(b, 0, 0.0, emptyList())
    }
    if ((fa > 0.0 && fb > 0.0) || (fa < 0.0 && fb < 0.0)) {
        throw ToolInputException("函数在区间两端点必须异号")
    }

    var lo = a
    var hi = b
    var flo = fa
    var c = safeMidpoint(lo, hi)
    var iterations = 0
    val rows = mutableListOf<BisectionRow>()

    while ((!((hi - lo).isFinite()) || abs(hi - lo) > tolerance) &&
        iterations < maxIterations
    ) {
        c = safeMidpoint(lo, hi)
        if (c == lo || c == hi) break
        val fc = f(c)
        if (!fc.isFinite()) {
            throw ToolInputException("函数在区间端点处无定义或不是实数")
        }
        iterations++
        rows.add(BisectionRow(iterations, lo, hi, c, fc))
        if (fc == 0.0) {
            lo = c
            hi = c
            break
        }
        if ((flo < 0.0) != (fc < 0.0)) {
            hi = c
        } else {
            lo = c
            flo = fc
        }
    }

    val finalWidth = hi - lo
    return BisectionResult(
        c,
        iterations,
        if (finalWidth.isFinite()) abs(finalWidth) else Double.POSITIVE_INFINITY,
        rows,
    )
}

/** 宽区间两端异号（如 ±1e308）时 `hi - lo` 溢出为 Infinity，改用两端半值求和。 */
private fun safeMidpoint(lo: Double, hi: Double): Double {
    val w = hi - lo
    return if (w.isFinite()) lo + w / 2.0 else lo / 2.0 + hi / 2.0
}

class VectorNormalResult(val x: Double, val y: Double, val z: Double) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("x", x)
        put("y", y)
        put("z", z)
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
    val abx = bx - ax
    val aby = by - ay
    val abz = bz - az
    val acx = cx - ax
    val acy = cy - ay
    val acz = cz - az
    val nx = aby * acz - abz * acy
    val ny = abz * acx - abx * acz
    val nz = abx * acy - aby * acx
    val normAb = sqrt(abx * abx + aby * aby + abz * abz)
    val normAc = sqrt(acx * acx + acy * acy + acz * acz)
    val normCross = sqrt(nx * nx + ny * ny + nz * nz)
    if (!normCross.isFinite() || normCross / normAb / normAc <= 1e-12) {
        throw ToolInputException("三点共线（AB × AC 为零向量）")
    }
    return VectorNormalResult(nx, ny, nz)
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

private data class ConvPair(val index: Int, val sum: Double, val prob: Double)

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

    var sumX = 0.0
    for (p in xProbabilities) sumX += p
    if (abs(sumX - 1.0) > TOOL_EPS) throw ToolInputException("X 的概率之和必须为 1")
    var sumY = 0.0
    for (p in yProbabilities) sumY += p
    if (abs(sumY - 1.0) > TOOL_EPS) throw ToolInputException("Y 的概率之和必须为 1")

    val pairs = mutableListOf<ConvPair>()
    var index = 0
    for (i in xValues.indices) {
        for (j in yValues.indices) {
            pairs.add(
                ConvPair(
                    index++,
                    xValues[i] + yValues[j],
                    xProbabilities[i] * yProbabilities[j],
                ),
            )
        }
    }
    pairs.sortWith(compareBy<ConvPair> { it.sum }.thenBy { it.index })

    val values = mutableListOf<Double>()
    val probs = mutableListOf<Double>()
    for (p in pairs) {
        if (values.isNotEmpty() &&
            abs(p.sum - values.last()) <= 1e-15 * (1.0 + abs(values.last()))
        ) {
            probs[probs.size - 1] = probs[probs.size - 1] + p.prob
        } else {
            values.add(p.sum)
            probs.add(p.prob)
        }
    }
    var total = 0.0
    for (p in probs) total += p
    return ConvolutionResult(values, probs, total)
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
        put("d", d)
        put("e", e)
        put("f", f)
        put("centerX", centerX)
        put("centerY", centerY)
        put("radius", radius)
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
    // 平移到点1为原点再解圆：远离原点时避免大数相减的灾难性抵消。
    val x2r = x2 - x1
    val y2r = y2 - y1
    val x3r = x3 - x1
    val y3r = y3 - y1
    val det = x2r * y3r - x3r * y2r
    // 共线判据按三点边跨度缩放，而不是绝对坐标。
    var span = 0.0
    for (v in listOf(
        abs(x2r), abs(x3r), abs(x2r - x3r),
        abs(y2r), abs(y3r), abs(y2r - y3r),
    )) {
        if (v > span) span = v
    }
    if (!det.isFinite() || abs(det) <= 1e-12 * span * span) {
        throw ToolInputException("三点共线（没有外接圆）")
    }
    val r2 = -(x2r * x2r + y2r * y2r)
    val r3 = -(x3r * x3r + y3r * y3r)
    val relD = (r2 * y3r - y2r * r3) / det
    val relE = (x2r * r3 - r2 * x3r) / det
    val d = relD - 2 * x1
    val e = relE - 2 * y1
    val f = x1 * x1 + y1 * y1 - relD * x1 - relE * y1
    val radius = sqrt(relD * relD + relE * relE) / 2.0
    if (!d.isFinite() || !e.isFinite() || !f.isFinite() || !radius.isFinite()) {
        throw ToolInputException("圆的半径不是实数")
    }
    return CircleEquationResult(
        d = d,
        e = e,
        f = f,
        centerX = -d / 2.0,
        centerY = -e / 2.0,
        radius = radius,
    )
}

class SymmetryPointResult(val x: Double, val y: Double) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("x", x)
        put("y", y)
    }
}

class SymmetryLineResult(val a: Double, val b: Double, val c: Double) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("a", a)
        put("b", b)
        put("c", c)
    }
}

private fun requireFinite(values: List<Double>) {
    for (v in values) if (!v.isFinite()) throw ToolInputException("输入必须是有限实数")
}

private fun requireLine(a: Double, b: Double) {
    // 直线系数只定到比例常数：只拒绝真正的零系数，极小系数仍是一条合法直线。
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
    val denom = lineA * lineA + lineB * lineB
    if (!denom.isFinite()) throw ToolInputException("直线系数的绝对值过大（A²+B² 溢出）")
    val t = (lineA * x + lineB * y + lineC) / denom
    val rx = x - 2 * lineA * t
    val ry = y - 2 * lineB * t
    if (!rx.isFinite() || !ry.isFinite()) throw ToolInputException("对称点坐标溢出")
    return SymmetryPointResult(rx, ry)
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
    val c = -2 * lineA * x - 2 * lineB * y - lineC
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
    val denom = axisA * axisA + axisB * axisB
    if (!denom.isFinite()) throw ToolInputException("直线系数的绝对值过大（A²+B² 溢出）")
    val k = 2 * (p * axisA + q * axisB) / denom
    if (!k.isFinite()) throw ToolInputException("对称轴系数溢出")
    val ra = p - axisA * k
    val rb = q - axisB * k
    val rc = r - axisC * k
    if (!ra.isFinite() || !rb.isFinite() || !rc.isFinite()) throw ToolInputException("对称直线系数溢出")
    return SymmetryLineResult(ra, rb, rc)
}

class CycleColoringResult(val count: Long) {
    fun toJson(): JSONObject = JSONObject().apply { put("count", count) }
}

fun computeCycleColoring(n: Int, k: Int): CycleColoringResult {
    if (n < 3) throw ToolInputException("n 要填一个不小于 3 的整数")
    if (k < 1) throw ToolInputException("k 要填一个正整数")
    if (k <= 2) {
        val count = if (k == 1) 0L else if (n % 2 == 0) 2L else 0L
        return CycleColoringResult(count)
    }
    if (n > 63) throw ToolInputException("n 过大（上限 63）")
    val base = BigInteger.valueOf((k - 1).toLong())
    val term = base.pow(n)
    val count = if (n % 2 == 0) term.add(base) else term.subtract(base)
    if (count > BIG_LONG_MAX) {
        throw ToolInputException("结果超出 64 位整数范围，请减小 n 或 k")
    }
    return CycleColoringResult(count.longValueExact())
}

private val BIG_LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE)

class GroupAllocationResult(val stirling: Long, val ways: Long) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("stirling", stirling)
        put("ways", ways)
    }
}

fun computeGroupAllocation(n: Int, k: Int): GroupAllocationResult {
    if (n < 1) throw ToolInputException("n 要填一个正整数")
    if (n > 20) throw ToolInputException("n 过大（上限 20）")
    if (k < 1) throw ToolInputException("k 要填一个正整数")
    if (k > 20) throw ToolInputException("k 过大（上限 20）")
    if (k > n) return GroupAllocationResult(0L, 0L)
    val dp = Array(n + 1) { LongArray(k + 1) }
    dp[0][0] = 1L
    for (i in 1..n) {
        for (j in 1..min(k, i)) {
            dp[i][j] = dp[i - 1][j - 1] + j * dp[i - 1][j]
        }
    }
    val s = dp[n][k]
    var factorial = 1L
    for (i in 2..k) factorial *= i
    if (s != 0L && factorial > Long.MAX_VALUE / s) {
        throw ToolInputException("方案数超出 64 位整数范围")
    }
    return GroupAllocationResult(s, factorial * s)
}

class CuoWeiXiangJianResult(val a: Double, val b: Double, val q: Double) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("a", a)
        put("b", b)
        put("q", q)
    }
}

fun computeCuoWeiXiangJian(a: Double, b: Double, q: Double, m: Int): CuoWeiXiangJianResult {
    for (v in listOf(a, b, q)) {
        if (!v.isFinite()) throw ToolInputException("输入必须是有限实数")
    }
    if (abs(q - 1) <= 1e-12) {
        throw ToolInputException("公比 q 不能等于 1（公式要除以 q−1）")
    }
    if (a == 0.0 && b == 0.0) {
        return CuoWeiXiangJianResult(0.0, 0.0, q)
    }
    if (m < -1025 || m > 1023) {
        throw ToolInputException("指数偏移 m 过大（|m+1| 不能超过 1024）")
    }
    var qPow = 1.0
    val exp = m.toLong() + 1L
    if (exp >= 0) {
        repeat(exp.toInt()) { qPow *= q }
    } else {
        if (q == 0.0) throw ToolInputException("公比 q = 0 且指数为负时无定义")
        val inv = 1.0 / q
        repeat((-exp).toInt()) { qPow *= inv }
    }
    val av = a * qPow / (q - 1)
    val bv = (b * qPow - av) / (q - 1)
    if (!av.isFinite() || !bv.isFinite()) {
        throw ToolInputException("公比和指数导致结果不是有限实数")
    }
    return CuoWeiXiangJianResult(av, bv, q)
}
