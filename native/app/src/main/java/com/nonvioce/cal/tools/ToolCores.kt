package com.nonvioce.cal.tools

import org.json.JSONArray
import org.json.JSONObject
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
 * 浮点比较统一用 [TOOL_EPS] = 1e-9（绝对 + 相对）。double 机器精度约 2.2e-16，
 * 两端只是求和/连乘顺序不同，误差远小于 1e-9；再放宽会掩盖真实算错。
 */
const val TOOL_EPS = 1e-9

class ToolInputException(message: String) : Exception(message)

fun parseNumber(raw: String, label: String): Double {
    val t = raw.trim()
    if (t.isEmpty()) throw ToolInputException("请填写「$label」")
    val fraction = Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*/\\s*([+-]?\\d+(?:\\.\\d+)?)$")
        .find(t)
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
    val parts = t.split(Regex("[\\s,，]+")).filter { it.isNotEmpty() }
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
    // 仅用于界面文字。golden 存 double，不拿这个字符串做断言。
    return v.toString()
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
    if (d == 0.0) throw ToolInputException("组距 d 不能为 0")
    if (percentile != null && !(percentile > 0 && percentile < 1)) {
        throw ToolInputException("百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75）")
    }

    var sum = 0.0
    for (f in frequencies) {
        if (f < 0) throw ToolInputException("各组频率不能为负数")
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

    if (sxx == 0.0) {
        throw ToolInputException("x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）")
    }
    if (syy == 0.0) {
        throw ToolInputException("y 的取值不能全部相同（Σ(y−ȳ)² = 0，无法计算相关系数）")
    }

    val slope = sxy / sxx
    val intercept = yMean - slope * xMean
    val r = sxy / sqrt(sxx * syy)

    var sse = 0.0
    for (i in 0 until n) {
        val e = y[i] - (intercept + slope * x[i])
        sse += e * e
    }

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
        r2 = 1 - sse / syy,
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
    for (n in sizes) total += n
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
                exp(logChoose(n, i) + i * logP + (n - i) * logQ)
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
        exp(logChoose(good, k) + logChoose(total - good, draw - k) - denominator)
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

fun logGamma(x0: Double): Double {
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
