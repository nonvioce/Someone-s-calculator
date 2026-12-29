package com.nonvioce.cal.tools

import com.nonvioce.cal.mathplugin.SymjaApproxFormatter

/**
 * 批次 13/66：统计/分布 7 个工具的页面层纯逻辑（无 Android 依赖，JVM 单测直接跑）。
 *
 * 批次 66：所有数值计算（求和、均值、方差、分位数、卡方、回归、二项/超几何概率）
 * 都构造 Giac 表达式交宿主/测试 Giac 求值；Kotlin 只做输入语法校验、拼表达式、
 * 解析 Giac 返回串与排版（精确/近似/TeX）。
 */
private val PAGE_TOKEN_SPLIT = Regex("[\\s,，]+")

private fun pageTokens(raw: String): List<String> =
    raw.trim().split(PAGE_TOKEN_SPLIT).filter { it.isNotEmpty() }

private fun giacListLiteralOfTokens(tokens: List<String>): String =
    "[" + tokens.joinToString(", ") + "]"

private fun giacVector(raw: String): String {
    val t = raw.trim()
    val inner = when {
        t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
        t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
        else -> t
    }
    val parts = pageTokens(inner)
    return parts.joinToString(", ", "[", "]")
}

private fun giacBool(expr: String): Boolean {
    val r = GiacMath.exactOf(expr).trim()
    return r == "1" || r.equals("true", ignoreCase = true)
}

private fun approxOf(exact: String, digits: Int): String =
    GiacMath.approxOf(exact, digits)

/** 对一组精确有理字面量列表求 evalf 近似列表。 */
private fun approxListOfExact(exacts: List<String>, digits: Int): List<String> {
    if (exacts.isEmpty()) return emptyList()
    val literal = "[" + exacts.joinToString(", ") + "]"
    return GiacMath.approxList(literal, digits)
}

// ---------------------------------------------------------------------------
// 8. 直方图统计
// ---------------------------------------------------------------------------

data class HistogramPageResult(
    val rows: List<ToolRow>,
    /** 图表横轴边界标签（Giac 精确结果原文，如 1/2）；解析失败为空，由调用方回退数值轴。 */
    val edgeLabels: List<String>,
)

private fun sumExpr(terms: List<String>): String =
    if (terms.isEmpty()) "0" else terms.joinToString("+", "(", ")")

private fun quantileExact(
    aExpr: String,
    dExpr: String,
    fExprs: List<String>,
    pExpr: String,
): String {
    val n = fExprs.size
    val cums = (0 until n).map { i ->
        val terms = (0..i).map { j -> "(${fExprs[j]})" }
        GiacMath.exactOf(sumExpr(terms))
    }
    var idx = n - 1
    for (i in 0 until n) {
        if (giacBool("(${cums[i]})>($pExpr)")) {
            idx = i
            break
        }
    }
    val prev = if (idx == 0) "0" else cums[idx - 1]
    val expr = "(($aExpr)+($idx)*($dExpr)+(($pExpr)-($prev))/(${fExprs[idx]})*($dExpr))"
    return GiacMath.exactOf(expr)
}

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

    val pctExpr = if (pctRaw.isNotEmpty()) {
        val p = runCatching { GiacMath.requireFraction(pctRaw, "百分位数") }.getOrNull()
        if (p == null) {
            throw ToolInputException(
                "百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75），现在是「$pctRaw」",
            )
        }
        val pE = GiacMath.exactOf(GiacMath.exactLit(p))
        if (!giacBool("($pE)>0") || !giacBool("($pE)<1")) {
            throw ToolInputException(
                "百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75），现在是「$pctRaw」",
            )
        }
        pE
    } else {
        null
    }

    val a = GiacMath.requireFraction(aRaw, "左端点 a")
    val d = GiacMath.requireFraction(dRaw, "组距 d")
    val dExpr = GiacMath.exactOf(GiacMath.exactLit(d))
    // 批次 91：页面层补齐核心层已有的不变量——组距必须 > 0，否则 edges 反向、柱子零宽、统计量无意义。
    if (!giacBool("($dExpr)>0")) {
        throw ToolInputException("组距 d 必须大于 0，现在是「$dRaw」")
    }
    val f = fTokens.map { tok ->
        val t = tok.trim()
        if (!Regex("^[+-]?\\s*(?:\\d+(?:\\.\\d+)?|\\.\\d+)(?:\\s*/\\s*[+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+))?$").matches(t)) {
            throw ToolInputException("各组频率不是有效数字：$tok")
        }
        val exact = GiacMath.exactOf(GiacMath.exactLit(t))
        // 批次 91：频率必须非负（负频率会得到负概率与反向柱）。
        if (giacBool("($exact)<0")) {
            throw ToolInputException("各组频率必须是非负数：$tok")
        }
        exact
    }
    val aExpr = GiacMath.exactOf(GiacMath.exactLit(a))

    val sum = GiacMath.exactOf(sumExpr(f))
    if (sum != "1") {
        throw ToolInputException("各组频率之和必须为 1，当前为 $sum")
    }

    val n = f.size
    val midTerms = (0 until n).map { i -> "((($aExpr)+($i)*($dExpr)+($dExpr)/2))" }
    val meanExpr = sumExpr((0 until n).map { i -> "(${midTerms[i]})*(${f[i]})" })
    val mean = GiacMath.exactOf(meanExpr)
    val varExpr = sumExpr(
        (0 until n).map { i -> "(((${midTerms[i]})-($mean))^2)*(${f[i]})" },
    )
    val variance = GiacMath.exactOf(varExpr)
    val median = quantileExact(aExpr, dExpr, f, "1/2")

    val rows = mutableListOf<ToolRow>()
    rows += exactApproxRows("均值", mean, approxOf(mean, digits))
    rows += exactApproxRows("方差", variance, approxOf(variance, digits))
    rows += exactApproxRows("中位数", median, approxOf(median, digits))
    if (pctExpr != null) {
        val q = quantileExact(aExpr, dExpr, f, pctExpr)
        rows += exactApproxRows("$pctRaw 百分位数", q, approxOf(q, digits))
    }

    val edges = GiacMath.evalList(
        "[" + (0..n).joinToString(", ") { i -> "(($aExpr)+($i)*($dExpr))" } + "]",
    )
    return HistogramPageResult(rows, edges)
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
    val xT = pageTokens(xList.trim().trim('[', ']', '{', '}'))
    val yT = pageTokens(yList.trim().trim('[', ']', '{', '}'))
    val x = giacListLiteralOfTokens(xT)
    val y = giacListLiteralOfTokens(yT)
    val mx = "mean($x)"
    val my = "mean($y)"
    val sxx = sumExpr(xT.map { "(($it)-($mx))^2" })
    val syy = sumExpr(yT.map { "(($it)-($my))^2" })
    val sxy = sumExpr(xT.indices.map { i ->
        "((${xT[i]})-($mx))*(((${yT.getOrElse(i) { "0" }})-($my)))"
    })
    val b = "($sxy)/($sxx)"
    val a = "($my)-($b)*($mx)"
    val sse = sumExpr(xT.indices.map { i ->
        "(((${yT.getOrElse(i) { "0" }})-(($a)+($b)*(${xT[i]})))^2)"
    })
    return "evalf([$mx, $my, $sxx, $syy, $sxy, ($sxy)/sqrt(($sxx)*($syy)), " +
        "$b, $a, $sse, 1-($sse)/($syy)], $digits)"
}

/** Dart regression.dart 的 compute：10 行按设置位数取数值，不出 TeX（数值由 Giac evalf）。 */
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
    val xs = xTokens.map { GiacMath.requireNum(it, "x 值") }
    val ys = yTokens.map { GiacMath.requireNum(it, "y 值") }
    if (xs.size < 2) throw ToolInputException("至少需要两个数据点")

    val xExact = xs.map { GiacMath.exactOf(GiacMath.exactLit(it)) }
    val yExact = ys.map { GiacMath.exactOf(GiacMath.exactLit(it)) }
    if (xExact.all { it == xExact[0] }) {
        throw ToolInputException("x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）")
    }
    if (yExact.all { it == yExact[0] }) {
        throw ToolInputException("y 的取值不能全部相同（Σ(y−ȳ)² = 0，无法计算相关系数）")
    }

    val n = xs.size
    val xSum = sumExpr(xs.map { "($it)" })
    val ySum = sumExpr(ys.map { "($it)" })
    val mx = "(($xSum)/($n))"
    val my = "(($ySum)/($n))"
    val sxx = sumExpr((0 until n).map { i -> "(((${xs[i]})-($mx))^2)" })
    val syy = sumExpr((0 until n).map { i -> "(((${ys[i]})-($my))^2)" })
    val sxy = sumExpr((0 until n).map { i -> "(((${xs[i]})-($mx))*(((${ys[i]})-($my))))" })
    val b = "(($sxy)/($sxx))"
    val a = "(($my)-($b)*($mx))"
    val sse = sumExpr(
        (0 until n).map { i -> "(((${ys[i]})-(($a)+($b)*(${xs[i]})))^2)" },
    )
    val expr = "[$mx, $my, $sxx, $syy, $sxy, (($sxy)/sqrt(($sxx)*($syy))), $b, $a, $sse, 1-($sse)/($syy)]"
    val raw = GiacMath.evalList("evalf($expr, ${digits + 10})")
    return REGRESSION_LABELS.mapIndexed { i, label ->
        val value = raw.getOrElse(i) { "" }
        ToolRow(label, SymjaApproxFormatter.format(value, digits) ?: value.trim())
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
    val v = labels.mapIndexed { i, label ->
        val t = GiacMath.requireFraction(raw[i], label)
        GiacMath.exactOf(GiacMath.exactLit(t))
    }
    if (v.any { it.startsWith("-") && !GiacMath.isZeroText(it) }) {
        throw ToolInputException("列联表计数不能为负数")
    }
    val (a, b, c, d) = v
    val row1 = GiacMath.exactOf("(($a)+($b))")
    val row2 = GiacMath.exactOf("(($c)+($d))")
    val col1 = GiacMath.exactOf("(($a)+($c))")
    val col2 = GiacMath.exactOf("(($b)+($d))")
    if (GiacMath.isZeroText(row1) || GiacMath.isZeroText(row2) ||
        GiacMath.isZeroText(col1) || GiacMath.isZeroText(col2)
    ) {
        throw ToolInputException("列联表的行和与列和都不能为 0（无法计算卡方检验）")
    }
    val expr = "((($a)+($b)+($c)+($d))*((($a)*($d)-($b)*($c))^2)/" +
        "((($a)+($b))*(($c)+($d))*(($a)+($c))*(($b)+($d))))"
    val k2 = GiacMath.exactOf(expr)
    return exactApproxRows("K²", k2, approxOf(k2, digits))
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
    val nRaw = nTokens.map { GiacMath.requireFraction(it, "各层样本量") }
    val mRaw = mTokens.map { GiacMath.requireFraction(it, "各层均值") }
    val vRaw = vTokens.map { GiacMath.requireFraction(it, "各层方差") }
    val nExact = nRaw.map { GiacMath.exactOf(GiacMath.exactLit(it)) }
    val mExact = mRaw.map { GiacMath.exactOf(GiacMath.exactLit(it)) }
    val vExact = vRaw.map { GiacMath.exactOf(GiacMath.exactLit(it)) }
    if (nExact.any { it.startsWith("-") && !GiacMath.isZeroText(it) }) {
        throw ToolInputException("各层样本量必须是非负实数")
    }
    val total = GiacMath.exactOf(sumExpr(nExact))
    if (GiacMath.isZeroText(total)) throw ToolInputException("各层样本量之和不能为 0")
    if (vExact.any { it.startsWith("-") && !GiacMath.isZeroText(it) }) {
        throw ToolInputException("各层方差必须是非负实数")
    }

    val weighted = GiacMath.exactOf(sumExpr((nExact.indices).map { i -> "(${nExact[i]})*(${mExact[i]})" }))
    val mu = GiacMath.exactOf("(($weighted)/($total))")
    val mixedTerms = nExact.indices.map { i ->
        "((${nExact[i]})*((${vExact[i]})+(((${mExact[i]})-($mu))^2)))"
    }
    val mixed = GiacMath.exactOf("(${sumExpr(mixedTerms)})/($total)")
    val rows = mutableListOf<ToolRow>()
    rows += exactApproxRows("总均值 μ", mu, approxOf(mu, digits))
    rows += exactApproxRows("混合方差", mixed, approxOf(mixed, digits))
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
    /** 图表用 double（解析 Giac 近似串，不是精确行来源）。 */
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
    return "[" + (0 until shown).joinToString(", ") { i ->
        "binomial($n, $i)*(($p)^$i)*(1-($p))^($n-($i))"
    } + "]"
}

fun binomialNumericTableExpr(nRaw: String, pRaw: String, shown: Int, digits: Int): String =
    "evalf(${binomialExactTableExpr(nRaw, pRaw, shown)}, $digits)"

private fun binomialExactProbabilitiesDirect(
    n: Int,
    pExact: String,
    shown: Int,
): List<String> {
    if (pExact == "0") return List(shown) { i -> if (i == 0) "1" else "0" }
    if (pExact == "1") return List(shown) { i -> if (i == n) "1" else "0" }
    return emptyList()
}

/**
 * `binomial_distribution` 的 compute：
 *  · p 由 Giac `exact(...)` 转精确有理数（0.3 → 3/10）；
 *  · EX/DX 精确 + 近似；每项概率「精确 ≈ 近似」；n > 2000 只给数值列。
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
    val pToken = runCatching { GiacMath.requireFraction(pRaw, "成功概率 p") }.getOrNull()
    val pExact = pToken?.let { GiacMath.exactOf(GiacMath.exactLit(it)) }
    if (pExact == null || !giacBool("($pExact)>=0") || !giacBool("($pExact)<=1")) {
        throw ToolInputException("成功概率 p 必须在 0 到 1 之间，现在是「$pRaw」")
    }

    val exExpr = "($n)*($pExact)"
    val dxExpr = "($n)*($pExact)*(1-($pExact))"
    val exactPair = GiacMath.exactList("[$exExpr, $dxExpr]")
    val approxPair = approxListOfExact(exactPair, digits)

    val rows = mutableListOf<ToolRow>()
    rows += exactApproxRows("期望 EX", exactPair[0], approxPair[0])
    rows += exactApproxRows("方差 DX", exactPair[1], approxPair[1])

    val totalCount = n + 1
    val shown = minOf(totalCount, DISTRIBUTION_DISPLAY_LIMIT)
    val exactAvailable = n <= BINOMIAL_EXACT_MAX_N
    val direct = binomialExactProbabilitiesDirect(n, pExact, shown)
    val probsExact: List<String>? = when {
        !exactAvailable -> null
        direct.isNotEmpty() -> direct
        else -> GiacMath.exactList(binomialExactTableExpr(n.toString(), pExact, shown))
    }
    val nums: List<String> = when {
        probsExact != null -> approxListOfExact(probsExact, digits)
        else -> GiacMath.parseList(
            GiacMath.eval(
                "evalf(" + binomialExactTableExpr(n.toString(), pExact, shown) + ", ${digits + 10})",
            ),
        ).map { SymjaApproxFormatter.format(it, digits) ?: it.trim() }
    }
    for (i in 0 until shown) {
        val text = if (probsExact != null) {
            ExactApproxFormatter.withApprox(probsExact[i], nums[i])
        } else {
            nums[i]
        }
        val tex = if (probsExact != null) {
            ExactApproxFormatter.withApproxTex(probsExact[i], nums[i])
        } else {
            null
        }
        rows += ToolRow("P(X = $i)", text, tex)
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
    return "[" + (start until start + shown).joinToString(", ") { j ->
        "binomial($good, $j)*binomial($total-$good, $draw-($j))/binomial($total, $draw)"
    } + "]"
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

    val exExpr = "($draw)*($good)/($total)"
    val dxExpr = "($draw)*($good)*(($total)-($good))*(($total)-($draw))/" +
        "(($total)*($total)*(($total)-1))"
    val exactPair = GiacMath.exactList("[$exExpr, $dxExpr]")
    val approxPair = approxListOfExact(exactPair, digits)
    val rows = mutableListOf<ToolRow>()
    rows += exactApproxRows("期望 EX", exactPair[0], approxPair[0])
    rows += exactApproxRows("方差 DX", exactPair[1], approxPair[1])

    val bounds = GiacMath.exactList(
        "[max(0, ($draw)-(($total)-($good))), min(($draw), ($good))]",
    )
    val start = bounds[0].toInt()
    val supportEnd = bounds[1].toInt()
    val supportCount = supportEnd - start + 1
    val shown = minOf(supportCount, DISTRIBUTION_DISPLAY_LIMIT)
    val exactAvailable = total <= HYPERGEOMETRIC_EXACT_MAX_N
    val tableExpr = hypergeometricExactTableExpr(
        total.toString(), good.toString(), draw.toString(), start, shown,
    )
    val probsExact: List<String>? = if (exactAvailable) {
        GiacMath.exactList(tableExpr)
    } else {
        null
    }
    val nums: List<String> = if (probsExact != null) {
        approxListOfExact(probsExact, digits)
    } else {
        GiacMath.parseList(
            GiacMath.eval("evalf($tableExpr, ${digits + 10})"),
        ).map { SymjaApproxFormatter.format(it, digits) ?: it.trim() }
    }
    for (i in 0 until shown) {
        val text = if (probsExact != null) {
            ExactApproxFormatter.withApprox(probsExact[i], nums[i])
        } else {
            nums[i]
        }
        val tex = if (probsExact != null) {
            ExactApproxFormatter.withApproxTex(probsExact[i], nums[i])
        } else {
            null
        }
        rows += ToolRow("P(X = ${start + i})", text, tex)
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
