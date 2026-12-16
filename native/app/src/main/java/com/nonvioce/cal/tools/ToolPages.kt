package com.nonvioce.cal.tools

/**
 * 批次 13：统计/分布 7 个工具的页面层纯逻辑（无 Android 依赖，JVM 单测直接跑）。
 *
 * 逐条照抄 Dart `lib/tools/<name>.dart` 的 compute 回调：
 *  · 校验顺序与文案；
 *  · 交给 Symja 的表达式原文（`exactAndApprox` 的 `Rationalize[expr]`、
 *    `approxExpr = N[Round[expr, 1/10^digits]]`、分布表的
 *    `Rationalize[With[... Table[...]]]`）；
 *  · 输出 label 顺序；
 *  · **精确行只允许来自 Symja 返回的串**，Kotlin double 仅保留给图表/近似。
 *
 * `ToolsActivity` 只负责收集输入框、调用这里拿行、再用 core 的数值结果画图。
 */
private val PAGE_TOKEN_SPLIT = Regex("[\\s,，]+")

private fun pageTokens(raw: String): List<String> =
    raw.trim().split(PAGE_TOKEN_SPLIT).filter { it.isNotEmpty() }

private fun pageList(raw: String): String =
    "{" + pageTokens(raw).joinToString(", ") + "}"

private fun dartApproxExpr(expr: String, digits: Int): String =
    "N[Round[$expr, 1/10^$digits]]"

// ---------------------------------------------------------------------------
// 8. 直方图统计
// ---------------------------------------------------------------------------

data class HistogramPageResult(
    val rows: List<ToolRow>,
    /** 图表横轴边界标签（Symja 精确原文，如 1/2）；解析失败为空，由调用方回退数值轴。 */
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
    if (pctRaw.isNotEmpty()) {
        val pOk = SymjaToolEval.exact(
            "With[{p=$pctRaw}, And[Greater[p,0], Less[p,1]]]",
        ).text
        if (pOk != "True") {
            throw ToolInputException(
                "百分位数要填 0 到 1 之间的比例（如 3/4 或 0.75），现在是「$pctRaw」",
            )
        }
    }
    val fExpr = "{" + fTokens.joinToString(", ") + "}"
    val sumOk = SymjaToolEval.exact("Total[$fExpr] == 1").text
    if (sumOk != "True") {
        val sum = SymjaToolEval.exact("Total[$fExpr]").text
        throw ToolInputException("各组频率之和必须为 1，当前为 $sum")
    }

    fun quantileExpr(pRaw: String): String =
        "With[{a=$aRaw,d=$dRaw,f=$fExpr,p=$pRaw}, " +
            "Module[{cum=Accumulate[f],k}, " +
            "k=First[FirstPosition[cum, q_ /; q>p]]; " +
            "a+(k-1)*d+(p-If[k==1,0,cum[[k-1]]])/f[[k]]*d]]"

    val meanExpr =
        "With[{a=$aRaw,d=$dRaw,f=$fExpr}, " +
            "With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, Total[mid*f]]]"
    val varianceExpr =
        "With[{a=$aRaw,d=$dRaw,f=$fExpr}, " +
            "With[{mid=Table[a+i*d+d/2,{i,0,Length[f]-1}]}, " +
            "Total[(mid-Total[mid*f])^2*f]]]"

    val rows = mutableListOf<ToolRow>()
    rows += ExactApproxFormatter.richRowsFor("均值", meanExpr, digits)
    rows += ExactApproxFormatter.richRowsFor("方差", varianceExpr, digits)
    rows += ExactApproxFormatter.richRowsFor("中位数", quantileExpr("1/2"), digits)
    if (pctRaw.isNotEmpty()) {
        rows += ExactApproxFormatter.richRowsFor(
            "$pctRaw 百分位数",
            quantileExpr(pctRaw),
            digits,
        )
    }

    val edgeExpr =
        "With[{a=$aRaw,d=$dRaw,f=$fExpr}, " +
            "Table[{a+i*d, a+(i+1)*d}, {i,0,Length[f]-1}]]"
    val edgeLabels = runCatching {
        val pairs = parseSymjaNested(SymjaToolEval.exact(edgeExpr).text)
        val out = mutableListOf<String>()
        for (item in pairs) {
            if (item !is List<*> || item.size < 2) continue
            val left = item[0].toString()
            val right = item[1].toString()
            if (out.isEmpty()) out.add(left)
            out.add(right)
        }
        out
    }.getOrDefault(emptyList())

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

fun computeRegressionStatsExpr(xList: String, yList: String, digits: Int): String =
    dartApproxExpr(
        "With[{x=$xList, y=$yList}, " +
            "Module[{xb, yb, sxx, syy, sxy, b, aa, se2}, " +
            "xb=Mean[x]; yb=Mean[y]; " +
            "sxx=Total[(x-xb)^2]; syy=Total[(y-yb)^2]; " +
            "sxy=Total[(x-xb)*(y-yb)]; " +
            "b=sxy/sxx; aa=yb-b*xb; se2=Total[(y-(aa+b*x))^2]; " +
            "{xb, yb, sxx, syy, sxy, sxy/Sqrt[sxx*syy], b, aa, se2, 1-se2/syy}]]",
        digits,
    )

/** Dart `regression.dart` 的 compute：10 行全部来自 Symja `N[Round[With[...], ...]]`。 */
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
    val xList = pageList(inputs[0])
    val yList = pageList(inputs[1])
    val statsExpr = computeRegressionStatsExpr(xList, yList, digits)
    // 同一条 Dart 表达式，但逐项按设置位数格式化 Symja 的数值结果：
    // 直接用 Symja 的 toString 会把 0.9759000729 截成 0.9759（批次 14 实测）。
    val stats = SymjaToolEval.formattedList(statsExpr, digits)
    if (stats.size < 10) throw ToolInputException("回归计算没有返回预期结果")
    // 守卫必须用未截断的 Symja 精确表达式：stats 已按 approxDigits Round，
    // 低位数会把有效数据的 sxx/syy 截成 0（误报）或放过近似 0。
    val xAllSame = SymjaToolEval.exact(
        "With[{x=$xList}, Total[(x-Mean[x])^2] == 0]",
    ).text
    if (xAllSame == "True") {
        throw ToolInputException("x 的取值不能全部相同（Σ(x−x̄)² = 0，无法拟合）")
    }
    val yAllSame = SymjaToolEval.exact(
        "With[{y=$yList}, Total[(y-Mean[y])^2] == 0]",
    ).text
    if (yAllSame == "True") {
        throw ToolInputException("y 的取值不能全部相同（Σ(y−ȳ)² = 0，无法计算相关系数）")
    }
    return REGRESSION_LABELS.mapIndexed { i, label -> ToolRow(label, stats[i]) }
}

// ---------------------------------------------------------------------------
// 5. 卡方检验
// ---------------------------------------------------------------------------

fun computeChiSquareK2Expr(a: String, b: String, c: String, d: String): String =
    "With[{a=$a,b=$b,c=$c,d=$d}, Module[{nn=a+b+c+d}, " +
        "nn*(a*d-b*c)^2/((a+b)*(c+d)*(a+c)*(b+d))]]"

fun computeChiSquareRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val labels = listOf("a", "b", "c", "d")
    val v = labels.mapIndexed { i, label ->
        needScalar(label, inputs.getOrElse(i) { "" })
    }
    val check = SymjaToolEval.exact(
        "With[{a=${v[0]},b=${v[1]},c=${v[2]},d=${v[3]}}, " +
            "If[Or[Less[a,0],Less[b,0],Less[c,0],Less[d,0]], -1, " +
            "If[Or[Equal[a+b,0],Equal[c+d,0],Equal[a+c,0],Equal[b+d,0]], -2, 0]]]",
    ).text.trim()
    if (check == "-1") throw ToolInputException("列联表计数不能为负数")
    if (check == "-2") {
        throw ToolInputException("列联表的行和与列和都不能为 0（无法计算卡方检验）")
    }
    val expr = computeChiSquareK2Expr(v[0], v[1], v[2], v[3])
    return ExactApproxFormatter.richRowsFor("K²", expr, digits)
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
    val n = "{" + nTokens.joinToString(", ") + "}"
    val m = "{" + mTokens.joinToString(", ") + "}"
    val v = "{" + vTokens.joinToString(", ") + "}"
    // 与 core / Dart 页面同一组守卫：否则 Total[n] == 0 会算出 ComplexInfinity。
    val check = SymjaToolEval.exact(
        "With[{n=$n,v=$v}, If[Less[Min[n],0], 1, " +
            "If[Equal[Total[n],0], 2, If[Less[Min[v],0], 3, 0]]]]",
    ).text.trim()
    when (check) {
        "1" -> throw ToolInputException("各层样本量必须是非负实数")
        "2" -> throw ToolInputException("各层样本量之和不能为 0")
        "3" -> throw ToolInputException("各层方差必须是非负实数")
    }
    val muExpr = "Total[$n*$m]/Total[$n]"
    val mixedExpr = "Total[$n*($v+($m-($muExpr))^2)]/Total[$n]"
    val rows = mutableListOf<ToolRow>()
    rows += ExactApproxFormatter.richRowsFor("总均值 μ", muExpr, digits)
    rows += ExactApproxFormatter.richRowsFor("混合方差", mixedExpr, digits)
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
    /** 图表用 double（来自 Symja 精确值的近似格式化，不是精确行来源）。 */
    val chartProbabilities: List<Double>,
)

/** 与 Dart `kDistributionDisplayLimit` 一致：分布明细/表格最多 200 项。 */
const val DISTRIBUTION_DISPLAY_LIMIT = 200

/** 与 Dart `kBinomialExactMaxN` 一致：超过后跳过精确分数列，只保留数值列。 */
const val BINOMIAL_EXACT_MAX_N = 2000

/** 与 Dart `kHypergeometricExactMaxN` 一致：超过后跳过精确分数列。 */
const val HYPERGEOMETRIC_EXACT_MAX_N = 2000

fun binomialExactTableExpr(nRaw: String, pRaw: String, shown: Int): String =
    "Rationalize[With[{n=$nRaw,p=$pRaw}, " +
        "Table[Binomial[n,i]*p^i*(1-p)^(n-i), {i,0,${shown - 1}}]]]"

fun binomialNumericTableExpr(nRaw: String, pRaw: String, shown: Int, digits: Int): String =
    "With[{n=$nRaw,p=$pRaw}, N[Table[Binomial[n,i]*p^i*(1-p)^(n-i), " +
        "{i,0,${shown - 1}}], $digits]]"

private fun exactListText(expr: String): List<String> {
    val raw = SymjaToolEval.exact(expr).text.trim()
    return ExactApproxFormatter.parseTopLevelList(raw).map {
        it.substringBefore('`').trim()
    }
}

/**
 * Dart `binomial_distribution.dart` 的 compute（照抄表达式）：
 *  · p 原样交给 Symja 判 [0,1]（允许 1/3，不先转 double）；
 *  · EX/DX 走 `exactAndApprox`；
 *  · 每项概率 `Rationalize[With[... Table[...]]]` 出精确分数 + 近似，
 *    用 `withApprox` 拼一行；截断/图表规则同 Dart。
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
    val inRange = SymjaToolEval.exact(
        "With[{p=$pRaw}, And[GreaterEqual[p,0], LessEqual[p,1]]]",
    ).text
    if (inRange != "True") {
        throw ToolInputException("成功概率 p 必须在 0 到 1 之间，现在是「$pRaw」")
    }

    val rows = mutableListOf<ToolRow>()
    val nExpr = n.toString()
    rows += ExactApproxFormatter.richRowsFor(
        "期望 EX", "With[{n=$nExpr,p=$pRaw}, n*p]", digits,
    )
    rows += ExactApproxFormatter.richRowsFor(
        "方差 DX", "With[{n=$nExpr,p=$pRaw}, n*p*(1-p)]", digits,
    )

    val totalCount = n + 1
    val shown = minOf(totalCount, DISTRIBUTION_DISPLAY_LIMIT)
    // 照 Dart 原文各跑一次：精确列 Rationalize[Table[...]]、数值列 N[Table[..., digits]]；
    // 近似串直接取 Symja 返回的列表项（10 位有效数字，与 Dart 输出逐字一致）。
    val probs = if (n <= BINOMIAL_EXACT_MAX_N) {
        exactListText(binomialExactTableExpr(nExpr, pRaw, shown))
    } else {
        emptyList()
    }
    val nums = SymjaToolEval.formattedList(
        binomialNumericTableExpr(nExpr, pRaw, shown, digits),
        digits,
    )
    val itemCount = if (probs.isNotEmpty()) {
        minOf(shown, probs.size)
    } else {
        minOf(shown, nums.size)
    }
    for (i in 0 until itemCount) {
        val text = if (probs.isNotEmpty()) {
            ExactApproxFormatter.withApprox(probs[i], nums.getOrElse(i) { "" })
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
        chartProbabilities = nums.take(shown).mapNotNull { asNumberText(it) },
    )
}

fun hypergeometricExactTableExpr(
    totalRaw: String,
    goodRaw: String,
    drawRaw: String,
    start: Int,
    shown: Int,
): String =
    "With[{nn=$totalRaw,mm=$goodRaw,kk=$drawRaw}," +
        "Rationalize[Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/" +
        "Binomial[nn,kk], {j, $start, ${start + shown - 1}}]]]"

fun hypergeometricWrap(totalRaw: String, goodRaw: String, drawRaw: String): String =
    "With[{nn=$totalRaw,mm=$goodRaw,kk=$drawRaw},"

fun hypergeometricNumericTableExpr(
    totalRaw: String,
    goodRaw: String,
    drawRaw: String,
    start: Int,
    shown: Int,
    digits: Int,
): String =
    hypergeometricWrap(totalRaw, goodRaw, drawRaw) +
        " N[Table[Binomial[mm,j]*Binomial[nn-mm,kk-j]/Binomial[nn,kk], " +
        "{j, $start, ${start + shown - 1}}], $digits]]"

/** Dart `hypergeometric_distribution.dart` 的 compute（照抄表达式）。 */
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

    val wrap = hypergeometricWrap(total.toString(), good.toString(), draw.toString())
    val rows = mutableListOf<ToolRow>()
    rows += ExactApproxFormatter.richRowsFor("期望 EX", "$wrap kk*mm/nn]", digits)
    rows += ExactApproxFormatter.richRowsFor(
        "方差 DX", "$wrap kk*mm*(nn-mm)*(nn-kk)/(nn^2*(nn-1))]", digits,
    )

    // 支撑区间起点交给 Symja（对齐 Dart）。
    val startText = SymjaToolEval.exact("$wrap Max[0,kk-(nn-mm)]]").text.trim()
    val start = startText.toIntOrNull()
        ?: throw ToolInputException("无法确定 k 的起始值：$startText")

    val supportEnd = minOf(draw, good)
    val supportCount = supportEnd - start + 1
    val shown = minOf(supportCount, DISTRIBUTION_DISPLAY_LIMIT)
    val probs = if (total <= HYPERGEOMETRIC_EXACT_MAX_N) {
        exactListText(
            hypergeometricExactTableExpr(
                total.toString(), good.toString(), draw.toString(), start, shown,
            ),
        )
    } else {
        emptyList()
    }
    val nums = SymjaToolEval.formattedList(
        hypergeometricNumericTableExpr(
            total.toString(), good.toString(), draw.toString(), start, shown, digits,
        ),
        digits,
    )
    val itemCount = if (probs.isNotEmpty()) minOf(shown, probs.size) else minOf(shown, nums.size)
    for (i in 0 until itemCount) {
        val text = if (probs.isNotEmpty()) {
            ExactApproxFormatter.withApprox(probs[i], nums.getOrElse(i) { "" })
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
        chartProbabilities = nums.take(shown).mapNotNull { asNumberText(it) },
    )
}
