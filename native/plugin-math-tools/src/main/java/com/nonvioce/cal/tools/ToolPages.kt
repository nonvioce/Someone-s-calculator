package com.nonvioce.cal.tools

import java.math.BigInteger
import kotlin.math.max
import kotlin.math.min

/**
 * 批次 13：统计/分布 7 个工具的页面层纯逻辑（无 Android 依赖，JVM 单测直接跑）。
 *
 * 批次 64：页面统计量改为 Kotlin 精确有理数计算（精确行 + 近似行 + 本地 TeX），
 * 对外表达式构造器返回 Giac 语法（小写函数名、`()`、`*`、`^`、`seq`），不再生成 Mathematica 表达式。
 */
private val PAGE_TOKEN_SPLIT = Regex("[\\s,，]+")

private fun pageTokens(raw: String): List<String> =
    raw.trim().split(PAGE_TOKEN_SPLIT).filter { it.isNotEmpty() }

private fun giacListLiteral(raw: String): String {
    val t = raw.trim()
    val inner = when {
        t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
        t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
        else -> t
    }
    val parts = pageTokens(inner)
    return parts.joinToString(", ", "[", "]")
}

// ---------------------------------------------------------------------------
// 8. 直方图统计
// ---------------------------------------------------------------------------

data class HistogramPageResult(
    val rows: List<ToolRow>,
    /** 图表横轴边界标签（精确分数原文，如 1/2）；解析失败为空，由调用方回退数值轴。 */
    val edgeLabels: List<String>,
)

fun computeHistogramRows(inputs: List<String>, digits: Int): HistogramPageResult {
    val aRaw = inputs.getOrElse(0) { "" }.trim()
    val dRaw = inputs.getOrElse(1) { "" }.trim()
    val fRawField = inputs.getOrElse(2) { "" }
    val pctRaw = inputs.getOrElse(3) { "" }.trim()

    if (aRaw.isEmpty() || dRaw.isEmpty()) {
        throw ToolInputException("请填写左端点 a 和组距 d")
    }
    val fTokens = pageTokens(fRawField)
    if (fTokens.isEmpty()) throw ToolInputException("请至少填一个频率")
    val pct = if (pctRaw.isNotEmpty()) {
        val p = Rat.parse(pctRaw)
        if (p == null || !(p > Rat.ZERO && p < Rat.ONE)) {
            throw ToolInputException(
                "百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75），现在是「$pctRaw」",
            )
        }
        p
    } else {
        null
    }
    val a = parseRatInput(aRaw, "左端点 a")
    val d = parseRatInput(dRaw, "组距 d")
    val f = fTokens.map { tok ->
        Rat.parse(tok) ?: throw ToolInputException("各组频率不是有效数字：$tok")
    }
    var sum = Rat.ZERO
    for (v in f) sum += v
    if (sum != Rat.ONE) {
        throw ToolInputException("各组频率之和必须为 1，当前为 $sum")
    }

    val mids = f.indices.map { i -> a + d * i + d / 2 }
    var mean = Rat.ZERO
    for (i in f.indices) mean += mids[i] * f[i]
    var variance = Rat.ZERO
    for (i in f.indices) {
        val delta = mids[i] - mean
        variance += delta * delta * f[i]
    }

    fun quantile(p: Rat): Rat {
        var cum = Rat.ZERO
        for (i in f.indices) {
            cum += f[i]
            if (cum > p) {
                val prev = if (i == 0) Rat.ZERO else cum - f[i]
                return a + d * i + (p - prev) / f[i] * d
            }
        }
        return a + d * f.size
    }

    val rows = mutableListOf<ToolRow>()
    val meanExact = mean.toString()
    rows += exactApproxRows("均值", meanExact, mean.approx(digits))
    val varianceExact = variance.toString()
    rows += exactApproxRows("方差", varianceExact, variance.approx(digits))
    val median = quantile(Rat.of(1L, 2L))
    rows += exactApproxRows("中位数", median.toString(), median.approx(digits))
    if (pct != null) {
        val q = quantile(pct)
        rows += exactApproxRows("$pctRaw 百分位数", q.toString(), q.approx(digits))
    }

    val edgeLabels = (0..f.size).map { i -> (a + d * i).toString() }
    return HistogramPageResult(rows, edgeLabels)
}

// ---------------------------------------------------------------------------
// 6. 线性回归
// ---------------------------------------------------------------------------

val REGRESSION_LABELS = listOf(
    "x 均值 x̄",
    "y 均值 ȳ",
    "Σ(x−x̄)²",
    "Σ(y−ȳ)²",
    "Σ(x−x̄)(y−ȳ)",
    "相关系数 r",
    "斜率 b",
    "截距 a",
    "残差平方和",
    "决定系数 R²",
)

/** Giac 写法的回归统计表达式（小写函数名 + `()` + `^`）。 */
fun computeRegressionStatsExpr(xList: String, yList: String, digits: Int): String {
    val x = giacListLiteral(xList)
    val y = giacListLiteral(yList)
    val mx = "mean($x)"
    val my = "mean($y)"
    val sxx = "sum(($x-($mx))^2)"
    val syy = "sum(($y-($my))^2)"
    val sxy = "sum(($x-($mx))*($y-($my)))"
    val b = "($sxy)/($sxx)"
    val a = "($my)-($b)*($mx)"
    val sse = "sum(($y-(($a)+($b)*($x)))^2)"
    return "evalf([$mx, $my, $sxx, $syy, $sxy, ($sxy)/sqrt(($sxx)*($syy)), " +
        "$b, $a, $sse, 1-($sse)/($syy)], $digits)"
}

/** Dart `regression.dart` 的 compute：10 行按设置位数取数值，不出 TeX。 */
fun computeRegressionRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val xTokens = pageTokens(inputs.getOrElse(0) { "" })
    val yTokens = pageTokens(inputs.getOrElse(1) { "" })
    if (xTokens.isEmpty() || yTokens.isEmpty()) {
        throw ToolInputException("请输入 x 和 y 的数据")
    }
    if (xTokens.size != yTokens.size) {
        throw ToolInputException(
            "x 和 y 的个数必须一致（现在是 ${xTokens.size} 和 ${yTokens.size}）",
        )
    }
    val xs = xTokens.map { parseNumber(it, "x 值") }
    val ys = yTokens.map { parseNumber(it, "y 值") }
    val r = computeRegression(xs, ys)
    val values = listOf(
        r.xMean, r.yMean, r.sxx, r.syy, r.sxy, r.r, r.slope, r.intercept, r.sse, r.r2,
    )
    return REGRESSION_LABELS.mapIndexed { i, label ->
        ToolRow(label, ExactApproxFormatter.decimal(values[i], digits))
    }
}

// ---------------------------------------------------------------------------
// 5. 卡方检验
// ---------------------------------------------------------------------------

fun computeChiSquareK2Expr(a: String, b: String, c: String, d: String): String =
    "($a+$b+$c+$d)*($a*$d-$b*$c)^2/(($a+$b)*($c+$d)*($a+$c)*($b+$d))"

fun computeChiSquareRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val labels = listOf("a", "b", "c", "d")
    val raw = labels.mapIndexed { i, label ->
        needScalar(label, inputs.getOrElse(i) { "" })
    }
    val v = labels.mapIndexed { i, label -> parseRatInput(raw[i], label) }
    if (v.any { it < Rat.ZERO }) throw ToolInputException("列联表计数不能为负数")
    val (a, b, c, d) = v
    if (a + b == Rat.ZERO || c + d == Rat.ZERO ||
        a + c == Rat.ZERO || b + d == Rat.ZERO
    ) {
        throw ToolInputException("列联表的行和与列和都不能为 0（无法计算卡方检验）")
    }
    val n = a + b + c + d
    val diff = a * d - b * c
    val k2 = n * diff * diff / ((a + b) * (c + d) * (a + c) * (b + d))
    return exactApproxRows("K²", k2.toString(), k2.approx(digits))
}

// ---------------------------------------------------------------------------
// 7. 混合方差
// ---------------------------------------------------------------------------

fun computeMixedVarianceRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val nTokens = pageTokens(inputs.getOrElse(0) { "" })
    val mTokens = pageTokens(inputs.getOrElse(1) { "" })
    val vTokens = pageTokens(inputs.getOrElse(2) { "" })
    if (nTokens.isEmpty()) {
        throw ToolInputException("请至少填写一组数据（各层样本量、均值、方差都要填）")
    }
    if (nTokens.size != mTokens.size || nTokens.size != vTokens.size) {
        throw ToolInputException(
            "三组数据的个数必须一致（现在是 ${nTokens.size}、${mTokens.size}、${vTokens.size}）",
        )
    }
    val n = nTokens.map { parseRatInput(it, "各层样本量") }
    val m = mTokens.map { parseRatInput(it, "各层均值") }
    val v = vTokens.map { parseRatInput(it, "各层方差") }
    if (n.any { it < Rat.ZERO }) throw ToolInputException("各层样本量必须是非负实数")
    var total = Rat.ZERO
    for (x in n) total += x
    if (total == Rat.ZERO) throw ToolInputException("各层样本量之和不能为 0")
    if (v.any { it < Rat.ZERO }) throw ToolInputException("各层方差必须是非负实数")

    var weighted = Rat.ZERO
    for (i in n.indices) weighted += n[i] * m[i]
    val mu = weighted / total
    var mixed = Rat.ZERO
    for (i in n.indices) {
        val delta = m[i] - mu
        mixed += n[i] * (v[i] + delta * delta)
    }
    mixed /= total
    val rows = mutableListOf<ToolRow>()
    rows += exactApproxRows("总均值 μ", mu.toString(), mu.approx(digits))
    rows += exactApproxRows("混合方差", mixed.toString(), mixed.approx(digits))
    return rows
}

// ---------------------------------------------------------------------------
// 2 / 3. 二项分布 / 超几何分布
// ---------------------------------------------------------------------------

data class DistributionPageResult(
    val rows: List<ToolRow>,
    val start: Int,
    val total: Int,
    val shown: Int,
    /** 图表用 double（来自精确/数值概率的近似格式化，不是精确行来源）。 */
    val chartProbabilities: List<Double>,
)

/** 与 Dart `kDistributionDisplayLimit` 一致：分布明细/表格最多 200 项。 */
const val DISTRIBUTION_DISPLAY_LIMIT = 200

/** 与 Dart `kBinomialExactMaxN` 一致：超过后跳过精确分数列，只保留数值列。 */
const val BINOMIAL_EXACT_MAX_N = 2000

/** 与 Dart `kHypergeometricExactMaxN` 一致：超过后跳过精确分数列。 */
const val HYPERGEOMETRIC_EXACT_MAX_N = 2000

fun binomialExactTableExpr(nRaw: String, pRaw: String, shown: Int): String {
    val n = nRaw.trim()
    val p = pRaw.trim()
    return "seq(binomial($n, i)*($p)^i*(1-($p))^($n-i), i=0..${shown - 1})"
}

fun binomialNumericTableExpr(nRaw: String, pRaw: String, shown: Int, digits: Int): String =
    "evalf(${binomialExactTableExpr(nRaw, pRaw, shown)}, $digits)"

private fun bigChoose(n: Int, k: Int): BigInteger {
    if (k < 0 || k > n) return BigInteger.ZERO
    val kk = min(k, n - k)
    var result = BigInteger.ONE
    for (i in 1..kk) {
        result = result.multiply(BigInteger.valueOf((n - kk + i).toLong()))
            .divide(BigInteger.valueOf(i.toLong()))
    }
    return result
}

private fun binomialExactProbabilities(n: Int, p: Rat, shown: Int): List<Rat> {
    if (p.isZero) return List(shown) { i -> if (i == 0) Rat.ONE else Rat.ZERO }
    if (p == Rat.ONE) return List(shown) { i -> if (i == n) Rat.ONE else Rat.ZERO }
    val q = Rat.ONE - p
    var cur = q.pow(n)
    val out = ArrayList<Rat>(shown)
    for (i in 0 until shown) {
        out.add(cur)
        if (i + 1 < shown) {
            cur = cur * Rat.of((n - i).toLong()) / Rat.of((i + 1).toLong()) * p / q
        }
    }
    return out
}

private fun binomialNumericProbabilities(n: Int, p: Rat, shown: Int, digits: Int): List<String> {
    if (p.isZero) return List(shown) { i -> if (i == 0) "1" else "0" }
    if (p == Rat.ONE) return List(shown) { i -> if (i == n) "1" else "0" }
    val pd = p.toDouble()
    val qd = 1.0 - pd
    val lp = kotlin.math.ln(pd)
    val lq = kotlin.math.ln(qd)
    return List(shown) { i ->
        val logP = logChoose(n, i) + i * lp + (n - i) * lq
        val v = kotlin.math.exp(logP).coerceIn(0.0, 1.0)
        ExactApproxFormatter.decimal(v, digits)
    }
}

/**
 * `binomial_distribution` 的 compute：
 *  · p 原样解析为精确有理数（允许 1/3，不先转 double）；
 *  · EX/DX 精确 + 近似；
 *  · 每项概率「精确 ≈ 近似」；n > 2000 时只给数值列。
 */
fun computeBinomialRows(inputs: List<String>, digits: Int): DistributionPageResult {
    val nRaw = inputs.getOrElse(0) { "" }.trim()
    val n = nRaw.toIntOrNull()
    if (n == null || n < 0) {
        throw ToolInputException("试验次数 n 必须是非负整数，现在是「$nRaw」")
    }
    if (n > 100000) throw ToolInputException("试验次数 n 过大（上限 100000）")
    val pRaw = inputs.getOrElse(1) { "" }.trim()
    if (pRaw.isEmpty()) throw ToolInputException("请填写成功概率 p")
    val p = Rat.parse(pRaw)
    if (p == null || p < Rat.ZERO || p > Rat.ONE) {
        throw ToolInputException("成功概率 p 必须在 0 到 1 之间，现在是「$pRaw」")
    }

    val rows = mutableListOf<ToolRow>()
    val ex = p * n
    val dx = p * (Rat.ONE - p) * n
    rows += exactApproxRows("期望 EX", ex.toString(), ex.approx(digits))
    rows += exactApproxRows("方差 DX", dx.toString(), dx.approx(digits))

    val totalCount = n + 1
    val shown = min(totalCount, DISTRIBUTION_DISPLAY_LIMIT)
    val exactAvailable = n <= BINOMIAL_EXACT_MAX_N
    val probsExact = if (exactAvailable) binomialExactProbabilities(n, p, shown) else null
    val nums = if (probsExact != null) {
        probsExact.map { it.approx(digits) }
    } else {
        binomialNumericProbabilities(n, p, shown, digits)
    }
    for (i in 0 until shown) {
        val text = if (probsExact != null) {
            ExactApproxFormatter.withApprox(probsExact[i].toString(), nums[i])
        } else {
            nums[i]
        }
        rows += ToolRow("P(X = $i)", text)
    }
    if (totalCount > shown) {
        rows += ToolRow(
            "概率明细",
            "共 $totalCount 项，仅显示前 $shown 项" +
                "（P(X = 0) … P(X = ${shown - 1})）",
        )
    }
    return DistributionPageResult(
        rows = rows,
        start = 0,
        total = totalCount,
        shown = shown,
        chartProbabilities = nums.take(shown).mapNotNull { it.toDoubleOrNull() },
    )
}

fun hypergeometricExactTableExpr(
    totalRaw: String,
    goodRaw: String,
    drawRaw: String,
    start: Int,
    shown: Int,
): String {
    val total = totalRaw.trim()
    val good = goodRaw.trim()
    val draw = drawRaw.trim()
    return "seq(binomial($good, j)*binomial($total-$good, $draw-j)/" +
        "binomial($total, $draw), j=$start..${start + shown - 1})"
}

fun hypergeometricNumericTableExpr(
    totalRaw: String,
    goodRaw: String,
    drawRaw: String,
    start: Int,
    shown: Int,
    digits: Int,
): String =
    "evalf(${hypergeometricExactTableExpr(totalRaw, goodRaw, drawRaw, start, shown)}, $digits)"

/** `hypergeometric_distribution` 的 compute（精确分数 + 近似；N > 2000 只给数值）。 */
fun computeHypergeometricRows(inputs: List<String>, digits: Int): DistributionPageResult {
    val totalRaw = inputs.getOrElse(0) { "" }.trim()
    val goodRaw = inputs.getOrElse(1) { "" }.trim()
    val drawRaw = inputs.getOrElse(2) { "" }.trim()
    val total = totalRaw.toIntOrNull()
    val good = goodRaw.toIntOrNull()
    val draw = drawRaw.toIntOrNull()
    if (total == null || good == null || draw == null) {
        throw ToolInputException("总数 N、满足条件数 M、抽取数 n 都必须是整数")
    }
    if (total <= 1) throw ToolInputException("总数 N 必须大于 1（方差公式要除以 N-1）")
    if (total > 100000) throw ToolInputException("总数 N 过大（上限 100000）")
    if (good < 0 || good > total) {
        throw ToolInputException("满足条件数 M 必须在 0 到 N 之间（现在是 $good，N = $total）")
    }
    if (draw < 0 || draw > total) {
        throw ToolInputException("抽取数 n 必须在 0 到 N 之间（现在是 $draw，N = $total）")
    }

    val rows = mutableListOf<ToolRow>()
    val ex = Rat.of((draw.toLong() * good.toLong()), total.toLong())
    val dx = Rat.of(
        draw.toLong() * good.toLong() * (total - good).toLong() * (total - draw).toLong(),
        total.toLong() * total.toLong() * (total - 1).toLong(),
    )
    rows += exactApproxRows("期望 EX", ex.toString(), ex.approx(digits))
    rows += exactApproxRows("方差 DX", dx.toString(), dx.approx(digits))

    val start = max(0, draw - (total - good))
    val supportEnd = min(draw, good)
    val supportCount = supportEnd - start + 1
    val shown = min(supportCount, DISTRIBUTION_DISPLAY_LIMIT)
    val exactAvailable = total <= HYPERGEOMETRIC_EXACT_MAX_N
    val denominator = bigChoose(total, draw)
    val probsExact = if (exactAvailable) {
        List(shown) { i ->
            val k = start + i
            Rat.of(bigChoose(good, k).multiply(bigChoose(total - good, draw - k)), denominator)
        }
    } else {
        null
    }
    val nums = if (probsExact != null) {
        probsExact.map { it.approx(digits) }
    } else {
        val denomLog = logChoose(total, draw)
        List(shown) { i ->
            val k = start + i
            val v = kotlin.math.exp(
                (logChoose(good, k) + logChoose(total - good, draw - k) - denomLog)
                    .coerceAtMost(0.0),
            ).coerceIn(0.0, 1.0)
            ExactApproxFormatter.decimal(v, digits)
        }
    }
    for (i in 0 until shown) {
        val text = if (probsExact != null) {
            ExactApproxFormatter.withApprox(probsExact[i].toString(), nums[i])
        } else {
            nums[i]
        }
        rows += ToolRow("P(X = ${start + i})", text)
    }
    if (supportCount > shown) {
        rows += ToolRow(
            "概率明细",
            "共 $supportCount 项，仅显示前 $shown 项" +
                "（P(X = $start) … P(X = ${start + shown - 1})）",
        )
    }
    return DistributionPageResult(
        rows = rows,
        start = start,
        total = supportCount,
        shown = shown,
        chartProbabilities = nums.take(shown).mapNotNull { it.toDoubleOrNull() },
    )
}
