package com.nonvioce.cal.tools

import java.util.Locale

/**
 * 批次 9e/66：剩余 10 个工具的页面层纯逻辑（无 Android 依赖，JVM 单测直接跑）。
 *
 * 批次 66：全部数学（错位相减、卷积概率、分组分配、染色计数、对称变换、圆的方程、
 * 法向量、二分迭代）构造 Giac 表达式/程序交宿主求值；Kotlin 只做校验、拼表达式、
 * 解析 Giac 文本与排版（含 TeX 字符串格式化）。
 */

/** 解析列表（`[...]` / `list[...]` / `{...}`）为嵌套结构。 */
fun parseSymjaNested(raw: String): List<Any> = GiacMath.parseNested(raw)

/** 解析显示数字串（整数 / 分数 / 小数）。 */
fun asNumberText(item: Any?): Double? {
    val s = item as? String ?: return null
    return s.replace("`", "").trim().toDoubleOrNull()
}

fun texNum(v: String): String {
    val t = v.trim()
    val m = Regex("^(-?)(\\d+)/(\\d+)$").matchEntire(t) ?: return t
    return m.groupValues[1] + "\\frac{" + m.groupValues[2] + "}{" + m.groupValues[3] + "}"
}

/** 校验单个标量输入（对应 Dart 各页的 `_need`）。 */
fun needScalar(label: String, raw: String): String {
    val tokens = raw.trim().split(Regex("[\\s,，]+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) throw ToolInputException("请填写「$label」")
    if (tokens.size > 1) throw ToolInputException("「$label」只能填一个数")
    return raw.trim()
}

/** 对应 Dart `polyEqualsZero`：拼一条 Giac 写法的 `… = 0` 等式（纯文本 + LaTeX）。 */
fun polyEqualsZero(
    terms: List<Triple<String, String, String>>,
): Pair<String, String> {
    val plain = StringBuilder()
    val tex = StringBuilder()
    var first = true

    for ((coef, varTex, varPlain) in terms) {
        val t = coef.trim()
        if (GiacMath.isZeroText(t)) continue

        val neg = t.startsWith("-")
        val mag = if (neg) t.substring(1) else t
        val hideOne = varPlain.isNotEmpty() && mag == "1"

        val sign = if (first) {
            if (neg) "-" else ""
        } else {
            if (neg) " - " else " + "
        }
        plain.append(sign)
        tex.append(sign)

        if (!hideOne) {
            plain.append(if (varPlain.isEmpty()) mag else "$mag*")
            tex.append(texNum(mag))
            if (varPlain.isNotEmpty()) tex.append(" \\cdot ")
        }
        plain.append(varPlain)
        tex.append(varTex)
        first = false
    }

    if (first) {
        plain.append("0")
        tex.append("0")
    }
    return ("$plain = 0") to ("$tex = 0")
}

private fun sumExprOf(terms: List<String>): String =
    if (terms.isEmpty()) "0" else terms.joinToString("+", "(", ")")

private fun withApproxOf(exact: String, approx: String): String =
    ExactApproxFormatter.withApprox(exact, approx)

// ---------------------------------------------------------------------------
// 1. 错位相减法
// ---------------------------------------------------------------------------

private fun signed(v: String, fmt: (String) -> String): String {
    val t = v.trim()
    return if (t.startsWith("-")) "- ${fmt(t.substring(1))}" else "+ ${fmt(t)}"
}

private fun negate(v: String): String {
    val t = v.trim()
    return if (t.startsWith("-")) t.substring(1) else "-$t"
}

private fun plainFmt(v: String): String = v

/** 对应 Dart `sFormula`：S(n) = (A*n + B)*q^n - B 的纯文本与 LaTeX（Giac 写法）。 */
fun cuoWeiFormula(a: String, b: String, q: String): Pair<String, String> {
    val plain = "S(n) = ($a*n ${signed(b, ::plainFmt)})*$q^n " +
        signed(negate(b), ::plainFmt)
    val tex = "S_{n} = (${texNum(a)}\\cdot n ${signed(b, ::texNum)})\\cdot " +
        "{${texNum(q)}}^{n} ${signed(negate(b), ::texNum)}"
    return plain to tex
}

fun computeCuoWeiRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val aRaw = needScalar("a (系数)", inputs.getOrElse(0) { "" })
    val bRaw = needScalar("b (常数)", inputs.getOrElse(1) { "" })
    val qRaw = needScalar("q (公比)", inputs.getOrElse(2) { "" })
    val mRaw = needScalar("m (指数偏移)", inputs.getOrElse(3) { "" })
    val m = mRaw.toIntOrNull() ?: throw ToolInputException("「m (指数偏移)」必须是整数")
    if (m < -1025 || m > 1023) {
        throw ToolInputException("指数偏移 m 过大（|m+1| 不能超过 1024）")
    }
    val aT = GiacMath.requireFraction(aRaw, "a (系数)")
    val bT = GiacMath.requireFraction(bRaw, "b (常数)")
    val qT = GiacMath.requireFraction(qRaw, "q (公比)")
    val aE = GiacMath.exactOf(GiacMath.exactLit(aT))
    val bE = GiacMath.exactOf(GiacMath.exactLit(bT))
    val qE = GiacMath.exactOf(GiacMath.exactLit(qT))
    if (qE == "1") {
        throw ToolInputException("公比 q 不能等于 1（公式要除以 q−1），现在是「$qRaw」")
    }
    val exp = m + 1
    if (GiacMath.isZeroText(qE) && exp < 0) {
        throw ToolInputException("公比 q = 0 且指数为负时无定义")
    }
    val qPow = "((${qE})^($exp))"
    val aExpr = "((${aE})*$qPow/((${qE})-1))"
    val bExpr = "(((${bE})*$qPow)-($aExpr))/((${qE})-1)"
    val exactPair = GiacMath.exactList("[$aExpr, $bExpr]")
    val approxA = GiacMath.approxOf(exactPair[0], digits)
    val approxB = GiacMath.approxOf(exactPair[1], digits)

    val rows = mutableListOf<ToolRow>()
    val formula = cuoWeiFormula(exactPair[0], exactPair[1], qE)
    rows += ToolRow("结果 S(n) = (A*n + B)*q^n - B", formula.first, formula.second)
    rows += exactApproxRows("A", exactPair[0], approxA)
    rows += exactApproxRows("B", exactPair[1], approxB)
    return rows
}

// ---------------------------------------------------------------------------
// 4. 卷积分布列
// ---------------------------------------------------------------------------

data class ConvRow(val value: String, val probability: String)

private fun requireConvFilled(name: String, rows: List<ConvRow>) {
    for ((i, row) in rows.withIndex()) {
        if (row.value.trim().isEmpty() || row.probability.trim().isEmpty()) {
            throw ToolInputException("$name 的第 ${i + 1} 行还有空栏，请把取值和概率都填上")
        }
    }
}

private fun parseConvRows(name: String, rows: List<ConvRow>): List<Pair<String, String>> =
    rows.mapIndexed { i, row ->
        val vRaw = row.value.trim()
        val pRaw = row.probability.trim()
        val v = runCatching { GiacMath.requireFraction(vRaw, "取值") }.getOrNull()
            ?: throw ToolInputException("$name 第 ${i + 1} 行的取值不是有效数字：$vRaw")
        val p = runCatching { GiacMath.requireFraction(pRaw, "概率") }.getOrNull()
            ?: throw ToolInputException("$name 第 ${i + 1} 行的概率不是有效数字：$pRaw")
        val vE = GiacMath.exactOf(GiacMath.exactLit(v))
        val pE = GiacMath.exactOf(GiacMath.exactLit(p))
        if (pE.startsWith("-") && !GiacMath.isZeroText(pE)) {
            throw ToolInputException("$name 的概率不能为负数")
        }
        vE to pE
    }

private fun requireSumOne(name: String, parsed: List<Pair<String, String>>) {
    val sum = GiacMath.exactOf(sumExprOf(parsed.map { "(${it.second})" }))
    if (sum == "1") return
    throw ToolInputException("$name 的概率之和必须为 1，当前为 $sum")
}

fun computeConvolutionRows(
    xRows: List<ConvRow>,
    yRows: List<ConvRow>,
    digits: Int,
): List<ToolRow> {
    requireConvFilled("X", xRows)
    requireConvFilled("Y", yRows)
    val xs = parseConvRows("X", xRows)
    val ys = parseConvRows("Y", yRows)
    requireSumOne("X", xs)
    requireSumOne("Y", ys)

    val pairSums = mutableListOf<String>()
    val pairProbs = mutableListOf<String>()
    for ((xv, xp) in xs) {
        for ((yv, yp) in ys) {
            pairSums.add("(($xv)+($yv))")
            pairProbs.add("(($xp)*($yp))")
        }
    }
    if (pairSums.isEmpty()) {
        throw ToolInputException("请至少填写一行分布数据")
    }
    val exactSums = GiacMath.exactList("[" + pairSums.joinToString(",") + "]")
    val sortedSums = GiacMath.evalList("sort([" + exactSums.joinToString(",") + "])")

    val uniqueSums = mutableListOf<String>()
    for (s in sortedSums) {
        if (uniqueSums.isEmpty() || uniqueSums.last() != s) uniqueSums.add(s)
    }
    val probsExact = uniqueSums.map { sum ->
        val terms = exactSums.indices.filter { exactSums[it] == sum }.map { "(${pairProbs[it]})" }
        GiacMath.exactOf(sumExprOf(terms))
    }
    val grandExact = GiacMath.exactOf(sumExprOf(probsExact.map { "($it)" }))

    val rows = mutableListOf<ToolRow>()
    for (i in uniqueSums.indices) {
        val exact = probsExact[i]
        val approx = GiacMath.approxOf(exact, digits)
        rows += ToolRow(
            "X + Y = ${uniqueSums[i]}",
            withApproxOf(exact, approx),
            ExactApproxFormatter.withApproxTex(exact, approx),
        )
    }
    val grandApprox = GiacMath.approxOf(grandExact, digits)
    rows += ToolRow(
        "概率总和",
        withApproxOf(grandExact, grandApprox),
        ExactApproxFormatter.withApproxTex(grandExact, grandApprox),
    )
    return rows
}

fun computeConvolutionRowsFlat(
    inputs: List<String>,
    xRowCount: Int,
    digits: Int,
): List<ToolRow> {
    val pairs = inputs.chunked(2)
    val xRows = pairs.take(xRowCount).map {
        ConvRow(it.getOrElse(0) { "" }, it.getOrElse(1) { "" })
    }
    val yRows = pairs.drop(xRowCount).map {
        ConvRow(it.getOrElse(0) { "" }, it.getOrElse(1) { "" })
    }
    return computeConvolutionRows(xRows, yRows, digits)
}

// ---------------------------------------------------------------------------
// 10. 分组分配
// ---------------------------------------------------------------------------

fun computeGroupAllocationRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val n = inputs.getOrElse(0) { "" }.trim().toIntOrNull()
    val k = inputs.getOrElse(1) { "" }.trim().toIntOrNull()
    if (n == null || n < 1) throw ToolInputException("n 要填一个正整数")
    if (k == null || k < 1) throw ToolInputException("k 要填一个正整数")
    if (n > 20) throw ToolInputException("n 过大（上限 20）")
    if (k > 20) throw ToolInputException("k 过大（上限 20）")
    val waysExpr = (0..k).joinToString("+", "(", ")") { j ->
        "((-1)^($k-($j))*binomial($k,$j)*($j)^($n))"
    }
    val ways = GiacMath.exactOf(waysExpr)
    val stirling = GiacMath.exactOf("($ways)/factorial($k)")
    val rows = mutableListOf<ToolRow>()
    rows += exactApproxRows("方案数 k!·S($n,$k)", ways, ways)
    rows += ToolRow("斯特林数 S($n,$k)", stirling, exactTexOf(stirling))
    return rows
}

// ---------------------------------------------------------------------------
// 11. n 边形染色
// ---------------------------------------------------------------------------

private fun isEvenInt(v: Int): Boolean = v.toString().last() in "02468"

fun computeCycleColoringRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val n = inputs.getOrElse(0) { "" }.trim().toIntOrNull()
    val k = inputs.getOrElse(1) { "" }.trim().toIntOrNull()
    if (n == null || n < 3) throw ToolInputException("n 要填一个不小于 3 的整数")
    if (k == null || k < 1) throw ToolInputException("k 要填一个正整数")
    if (k <= 2) {
        val count = when {
            k == 1 -> "0"
            isEvenInt(n) -> "2"
            else -> "0"
        }
        return exactApproxRows("染色方案数", count, count)
    }
    if (n > 63) throw ToolInputException("n 过大（上限 63）")
    val expr = if (isEvenInt(n)) {
        "((($k)-1)^($n))+(($k)-1)"
    } else {
        "((($k)-1)^($n))-(($k)-1)"
    }
    val count = GiacMath.exactOf(expr)
    if (count.toLongOrNull() == null) {
        throw ToolInputException("结果超出 64 位整数范围，请减小 n 或 k")
    }
    return exactApproxRows("染色方案数", count, count)
}

// ---------------------------------------------------------------------------
// 12. 对称变换
// ---------------------------------------------------------------------------

val SYMMETRY_MODE_LABELS = listOf(
    "点关于直线对称",
    "直线关于点对称",
    "直线关于直线对称",
)

val SYMMETRY_FIELD_LABELS = listOf(
    listOf("点 x", "点 y", "直线 A", "直线 B", "直线 C"),
    listOf("直线 A", "直线 B", "直线 C", "点 x", "点 y"),
    listOf("原直线 A", "原直线 B", "原直线 C", "对称轴 A", "对称轴 B", "对称轴 C"),
)

private fun exactInput(raw: String, label: String): String {
    val t = GiacMath.requireFraction(raw, label)
    return GiacMath.exactOf(GiacMath.exactLit(t))
}

private fun rejectDegenerateLine(aRaw: String, bRaw: String) {
    val a = exactInput(aRaw, "直线 A")
    val b = exactInput(bRaw, "直线 B")
    if (GiacMath.isZeroText(a) && GiacMath.isZeroText(b)) {
        throw ToolInputException("A 和 B 不能同时为 0（那不是一条直线），现在是 A=$aRaw、B=$bRaw")
    }
}

private fun symmetryLineRows(
    exact: List<String>,
    approx: List<String>,
): List<ToolRow> {
    if (exact.size < 3) {
        return listOf(ToolRow("对称直线方程", exact.joinToString(", ")))
    }
    fun eq(coeffs: List<String>): Pair<String, String> = polyEqualsZero(
        listOf(
            Triple(coeffs.getOrElse(0) { "" }, "x", "x"),
            Triple(coeffs.getOrElse(1) { "" }, "y", "y"),
            Triple(coeffs.getOrElse(2) { "" }, "", ""),
        ),
    )

    val e = eq(exact)
    val out = mutableListOf(ToolRow("对称直线方程", e.first, e.second))
    val a = eq(approx)
    if (a.first != e.first) {
        out += ToolRow("对称直线方程（近似）", a.first, a.second)
    }
    return out
}

fun computeSymmetryRows(
    inputs: List<String>,
    mode: Int,
    digits: Int,
): List<ToolRow> {
    val labels = SYMMETRY_FIELD_LABELS.getOrNull(mode)
        ?: throw ToolInputException("未知对称变换模式：$mode")
    val v = labels.mapIndexed { i, label ->
        needScalar(label, inputs.getOrElse(i) { "" })
    }

    if (mode == 0) {
        val xRaw = v[0]
        val yRaw = v[1]
        val aRaw = v[2]
        val bRaw = v[3]
        val cRaw = v[4]
        rejectDegenerateLine(aRaw, bRaw)
        val x = exactInput(xRaw, "点 x")
        val y = exactInput(yRaw, "点 y")
        val A = exactInput(aRaw, "直线 A")
        val B = exactInput(bRaw, "直线 B")
        val C = exactInput(cRaw, "直线 C")
        val denom = "(($A)^2+($B)^2)"
        if (GiacMath.isZeroText(GiacMath.exactOf(denom))) {
            throw ToolInputException("直线系数全为 0（无法求对称点）")
        }
        val tExpr = "(($A)*($x)+($B)*($y)+($C))/($denom)"
        val rxExpr = "(($x)-2*($A)*($tExpr))"
        val ryExpr = "(($y)-2*($B)*($tExpr))"
        val pair = GiacMath.exactList("[$rxExpr, $ryExpr]")
        val approx = GiacMath.parseList(GiacMath.eval("evalf([$rxExpr, $ryExpr], ${digits + 10})"))
            .map { com.nonvioce.cal.mathplugin.SymjaApproxFormatter.format(it, digits) ?: it.trim() }
        return listOf(
            ToolRow(
                "对称点",
                "(${withApproxOf(pair[0], approx[0])}, ${withApproxOf(pair[1], approx[1])})",
            ),
        )
    }

    if (mode == 1) {
        // 批次 91：mode 0/2 已有退化直线校验，mode 1 漏了（A=B=0 时输出无意义的「-1 = 0」）。
        rejectDegenerateLine(v[0], v[1])
        val A = exactInput(v[0], "直线 A")
        val B = exactInput(v[1], "直线 B")
        val C = exactInput(v[2], "直线 C")
        val x = exactInput(v[3], "点 x")
        val y = exactInput(v[4], "点 y")
        // 批次 79：直线 Ax+By+C=0 关于点 (x,y) 的对称直线 C' = -2Ax - 2By - C；
        // 旧式写成 C - 2Ax - 2By，C≠0 时系数错号（C=0 的样例看不出来）。
        val c2Expr = "(-2*($A)*($x)-2*($B)*($y)-($C))"
        val c2 = GiacMath.exactOf(c2Expr)
        val exact = listOf(A, B, c2)
        val approx = listOf(
            GiacMath.approxOf(A, digits),
            GiacMath.approxOf(B, digits),
            GiacMath.approxOf(c2, digits),
        )
        return symmetryLineRows(exact, approx)
    }

    val P = exactInput(v[0], "原直线 A")
    val Q = exactInput(v[1], "原直线 B")
    val R = exactInput(v[2], "原直线 C")
    val aRaw = v[3]
    val bRaw = v[4]
    rejectDegenerateLine(aRaw, bRaw)
    val A = exactInput(aRaw, "对称轴 A")
    val B = exactInput(bRaw, "对称轴 B")
    val C = exactInput(v[5], "对称轴 C")
    val denom = "(($A)^2+($B)^2)"
    val kExpr = "(2*(($P)*($A)+($Q)*($B))/($denom))"
    val coeffsExpr = "[($P)-($A)*($kExpr), ($Q)-($B)*($kExpr), ($R)-($C)*($kExpr)]"
    val exact = GiacMath.exactList(coeffsExpr)
    val approx = GiacMath.parseList(GiacMath.eval("evalf($coeffsExpr, ${digits + 10})"))
        .map { com.nonvioce.cal.mathplugin.SymjaApproxFormatter.format(it, digits) ?: it.trim() }
    return symmetryLineRows(exact, approx)
}

// ---------------------------------------------------------------------------
// 13. 圆的方程
// ---------------------------------------------------------------------------

fun computeCircleEquationRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val labels = listOf("点1 x", "点1 y", "点2 x", "点2 y", "点3 x", "点3 y")
    val v = labels.mapIndexed { i, label ->
        needScalar(label, inputs.getOrElse(i) { "" })
    }
    val x1 = exactInput(v[0], "点1 x")
    val y1 = exactInput(v[1], "点1 y")
    val x2 = exactInput(v[2], "点2 x")
    val y2 = exactInput(v[3], "点2 y")
    val x3 = exactInput(v[4], "点3 x")
    val y3 = exactInput(v[5], "点3 y")

    val detExpr = "(($x1)*(($y2)-($y3))-($y1)*(($x2)-($x3))+(($x2)*($y3)-($x3)*($y2)))"
    val det = GiacMath.exactOf(detExpr)
    if (GiacMath.isZeroText(det)) {
        return listOf(ToolRow("结果", "三点共线（没有外接圆）"))
    }
    val r1 = GiacMath.exactOf("" + "-((($x1)^2)+(($y1)^2))")
    val r2 = GiacMath.exactOf("" + "-((($x2)^2)+(($y2)^2))")
    val r3 = GiacMath.exactOf("" + "-((($x3)^2)+(($y3)^2))")

    val dNumExpr = "(($r1)*(($y2)-($y3))-($y1)*(($r2)-($r3))+(($r2)*($y3)-($y2)*($r3)))"
    val eNumExpr = "(($x1)*(($r2)-($r3))-($r1)*(($x2)-($x3))+(($x2)*($r3)-($r2)*($x3)))"
    val fNumExpr = "(($x1)*(($y2)*($r3)-($r2)*($y3))-($y1)*(($x2)*($r3)-($r2)*($x3))+(($r1)*(($x2)*($y3)-($y2)*($x3))))"
    val def = GiacMath.exactList(
        "[($dNumExpr)/($det), ($eNumExpr)/($det), ($fNumExpr)/($det)]",
    )
    val D = def[0]
    val E = def[1]
    val F = def[2]
    val approxDef = listOf(
        GiacMath.approxOf(D, digits),
        GiacMath.approxOf(E, digits),
        GiacMath.approxOf(F, digits),
    )
    val center = GiacMath.exactList("[(-($D)/2), (-($E)/2)]")
    val approxCenter = listOf(
        GiacMath.approxOf(center[0], digits),
        GiacMath.approxOf(center[1], digits),
    )
    val radiusExpr = "sqrt(((($D)^2+(($E)^2)-4*($F)))/4)"
    val radius = GiacMath.exactOf(radiusExpr)
    val approxRadius = GiacMath.approxOf(radius, digits)

    val general = polyEqualsZero(
        listOf(
            Triple("1", "x^{2}", "x^2"),
            Triple("1", "y^{2}", "y^2"),
            Triple(D, "x", "x"),
            Triple(E, "y", "y"),
            Triple(F, "", ""),
        ),
    )
    val rows = mutableListOf<ToolRow>()
    rows += ToolRow("圆的一般方程", general.first, general.second)
    rows += ToolRow("D", withApproxOf(D, approxDef[0]))
    rows += ToolRow("E", withApproxOf(E, approxDef[1]))
    rows += ToolRow("F", withApproxOf(F, approxDef[2]))
    rows += ToolRow(
        "圆心",
        "(${withApproxOf(center[0], approxCenter[0])}, ${withApproxOf(center[1], approxCenter[1])})",
    )
    rows += ToolRow("半径", withApproxOf(radius, approxRadius), exactTexOf(radius))
    return rows
}

// ---------------------------------------------------------------------------
// 14. 三点法向量
// ---------------------------------------------------------------------------

private val VECTOR_TOKEN = Regex("^[0-9+\\-*/().\\s^]+$")

private fun parseG(raw: String, label: String): String {
    val t = raw.trim()
    if (t.isEmpty()) return "0"
    val stripped = t.replace("sqrt", "").replace("pi", "")
    if (stripped.isBlank()) {
        if (t.contains("pi") || t.contains("sqrt")) return t
        throw ToolInputException("「$label」不是有效数字：$t")
    }
    if (!VECTOR_TOKEN.matches(stripped)) {
        throw ToolInputException("「$label」不是有效数字：$t")
    }
    return t
}

fun computeVectorNormalRows(inputs: List<String>): List<ToolRow> {
    val labels = listOf(
        "点 A 的 x", "点 A 的 y", "点 A 的 z",
        "点 B 的 x", "点 B 的 y", "点 B 的 z",
        "点 C 的 x", "点 C 的 y", "点 C 的 z",
    )
    val c = labels.mapIndexed { i, label -> parseG(inputs.getOrElse(i) { "" }, label) }
    val ax = "(${c[0]})"; val ay = "(${c[1]})"; val az = "(${c[2]})"
    val bx = "(${c[3]})"; val by = "(${c[4]})"; val bz = "(${c[5]})"
    val cx = "(${c[6]})"; val cy = "(${c[7]})"; val cz = "(${c[8]})"
    val abx = "(($bx)-($ax))"; val aby = "(($by)-($ay))"; val abz = "(($bz)-($az))"
    val acx = "(($cx)-($ax))"; val acy = "(($cy)-($ay))"; val acz = "(($cz)-($az))"
    val nx = "(($aby)*($acz)-($abz)*($acy))"
    val ny = "(($abz)*($acx)-($abx)*($acz))"
    val nz = "(($abx)*($acy)-($aby)*($acx))"
    val values = GiacMath.exactList("[$nx, $ny, $nz]")
    val text = "[" + values.joinToString(", ") + "]"
    val tex = "\\left[" + values.joinToString(", ") { GiacMath.texOf(it) } + "\\right]"
    return listOf(
        ToolRow("法向量 AB × AC", text, tex),
        ToolRow("说明", "法向量由向量 AB 与向量 AC 的叉积计算得到。"),
    )
}

// ---------------------------------------------------------------------------
// 15. 二分法求根
// ---------------------------------------------------------------------------

private fun fmt6(v: Double): String = String.format(Locale.US, "%.6f", v)

private fun fmt6Raw(raw: String): String {
    val d = raw.trim().replace(" ", "").toDoubleOrNull() ?: return raw.trim()
    return fmt6(d)
}

private val BISECTION_VAR = Regex("(?<![A-Za-z0-9_])x(?![A-Za-z0-9_])")

private fun evalBisectionFunction(expr: String, xLiteral: String): Double? {
    val src = BISECTION_VAR.replace(expr, "($xLiteral)")
    val raw = runCatching {
        GiacMath.eval("evalf(($src), 15)")
    }.getOrNull()?.trim() ?: return null
    if (raw.isEmpty() || raw.contains("undef") || raw.contains("infinity") ||
        raw.contains("Infinity") || raw.contains("NaN") || raw.contains("i")
    ) {
        return null
    }
    return raw.replace(" ", "").toDoubleOrNull()
}

private const val BISECTION_FN = "pua_bis_f_66"
private const val BISECTION_RUN = "pua_bis_run_66"

private fun defineBisectionPrograms(fExpr: String) {
    try {
        GiacMath.eval("$BISECTION_FN(x) := ($fExpr)")
    } catch (e: ToolInputException) {
        throw ToolInputException("函数表达式无效：${e.message}")
    }
    val body = "{" +
        "local lo,hi,fa,fb,c,fc,i,rows;" +
        "lo:=a;" +
        "hi:=b;" +
        "fa:=evalf($BISECTION_FN(lo),15);" +
        "fb:=evalf($BISECTION_FN(hi),15);" +
        "if (fa<=0 && fa>=0) { return [evalf(lo,15),0,0,[]]; }" +
        "if (fb<=0 && fb>=0) { return [evalf(hi,15),0,0,[]]; }" +
        "rows:=[];i:=0;c:=(lo+hi)/2;" +
        "while (abs(hi-lo)>tol && i<maxi) {" +
        "c:=(lo+hi)/2;" +
        "if (c<=lo || c>=hi) { break; }" +
        "fc:=evalf($BISECTION_FN(c),15);" +
        "i:=i+1;" +
        "rows:=append(rows,[i,evalf(lo,15),evalf(hi,15),evalf(c,15),fc]);" +
        "if (abs(fc)<tol) { break; }" +
        "if ((fa<0 && fc>0) || (fa>0 && fc<0)) { hi:=c; } else { lo:=c; fa:=fc; }" +
        "};" +
        "return [evalf(c,15),i,evalf(abs(hi-lo),15),rows];" +
        "}"
    GiacMath.eval("$BISECTION_RUN(a,b,tol,maxi) := $body")
}

/** 清理二分法内部辅助函数；清理失败不掩盖主流程结果或异常。 */
private fun purgeBisectionPrograms() {
    try { GiacMath.eval("purge($BISECTION_FN)") } catch (_: Exception) {}
    try { GiacMath.eval("purge($BISECTION_RUN)") } catch (_: Exception) {}
}

/** 解析精度：支持小数与 `a/b` 分数；不合法或分母为 0 返回 null。 */
private fun parseTolerance(raw: String): Double? {
    val t = raw.trim()
    if (t.isEmpty()) return null
    val slash = t.indexOf('/')
    if (slash < 0) return t.toDoubleOrNull()
    val num = t.substring(0, slash).trim().toDoubleOrNull() ?: return null
    val den = t.substring(slash + 1).trim().toDoubleOrNull() ?: return null
    if (den == 0.0) return null
    return num / den
}

fun computeBisectionRows(inputs: List<String>): List<ToolRow> {
    val f = inputs.getOrElse(0) { "" }.trim()
    val aRaw0 = inputs.getOrElse(1) { "" }.trim()
    val bRaw0 = inputs.getOrElse(2) { "" }.trim()
    val tolRaw = inputs.getOrElse(3) { "" }.trim()
    val maxIterRaw = inputs.getOrElse(4) { "" }.trim()

    if (f.isEmpty()) throw ToolInputException("请输入函数表达式 f(x)")
    if (aRaw0.isEmpty() || bRaw0.isEmpty()) throw ToolInputException("请填写区间端点 a 和 b")
    val maxIter = maxIterRaw.toIntOrNull()
    if (maxIter == null || maxIter <= 0) throw ToolInputException("最大迭代次数必须是正整数")
    if (maxIter > 100000) throw ToolInputException("最大迭代次数过大（上限 100000）")
    // 批次 91：页面说明承诺精度可填分数（如 1/2），原先只认小数还给出误导文案。
    // 纯 Kotlin 解析，不额外打宿主（避免为一次校验占用唯一 Giac 线程）。
    val tol = parseTolerance(tolRaw)
    if (tol == null || !tol.isFinite() || tol <= 0.0) {
        throw ToolInputException("精度 tolerance 必须是大于 0 的数（可填分数如 1/2 或小数），现在是「$tolRaw」")
    }

    val aRaw = GiacMath.requireFraction(aRaw0, "区间左端点 a")
    val bRaw = GiacMath.requireFraction(bRaw0, "区间右端点 b")
    val aVal = GiacMath.eval("evalf(($aRaw), 15)").trim().toDoubleOrNull()
        ?: throw ToolInputException("「区间左端点 a」不是有效数字：$aRaw0")
    val bVal = GiacMath.eval("evalf(($bRaw), 15)").trim().toDoubleOrNull()
        ?: throw ToolInputException("「区间右端点 b」不是有效数字：$bRaw0")
    if (aVal >= bVal) {
        throw ToolInputException("区间左端点必须小于右端点（a = $aRaw0，b = $bRaw0）")
    }
    val fa0 = evalBisectionFunction(f, aRaw)
        ?: throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
    val fb0 = evalBisectionFunction(f, bRaw)
        ?: throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
    if ((fa0 > 0.0 && fb0 > 0.0) || (fa0 < 0.0 && fb0 < 0.0)) {
        throw ToolInputException("函数在区间两端点必须异号：f(a) = ${fmt6(fa0)}，f(b) = ${fmt6(fb0)}")
    }
    if (fa0 == 0.0 || fb0 == 0.0) {
        val hitA = fa0 == 0.0
        val v = if (hitA) aVal else bVal
        return listOf(
            ToolRow("近似解", fmt6(v)),
            ToolRow("迭代次数", "0"),
            ToolRow("最终误差", fmt6(0.0)),
            ToolRow(
                "迭代过程",
                "（端点 ${if (hitA) "a" else "b"} 本身正好是根，无需迭代）",
            ),
        )
    }

    // 内部辅助函数不留在用户会话：定义前先清残留，结束（含异常路径）统一 purge。
    purgeBisectionPrograms()
    val raw = try {
        defineBisectionPrograms(f)
        GiacMath.eval("$BISECTION_RUN(($aRaw0),($bRaw0),($tolRaw),$maxIter)")
    } finally {
        purgeBisectionPrograms()
    }
    val parsed = GiacMath.parseResultList(raw)
    val rootRaw = parsed.getOrNull(0) as? String ?: ""
    val iterRaw = parsed.getOrNull(1) as? String ?: "0"
    val errRaw = parsed.getOrNull(2) as? String ?: ""
    val rowsRaw = parsed.getOrNull(3) as? List<*> ?: emptyList<Any>()

    val lines = rowsRaw.mapNotNull { item ->
        val row = item as? List<*> ?: return@mapNotNull null
        val iter = row.getOrNull(0)?.toString() ?: ""
        val lo = row.getOrNull(1)?.toString() ?: ""
        val hi = row.getOrNull(2)?.toString() ?: ""
        val c = row.getOrNull(3)?.toString() ?: ""
        val fc = row.getOrNull(4)?.toString() ?: ""
        "迭代 $iter: a=${fmt6Raw(lo)}, b=${fmt6Raw(hi)}, c=${fmt6Raw(c)}, f(c)=${fmt6Raw(fc)}"
    }
    val i = iterRaw.trim().toIntOrNull() ?: 0
    return listOf(
        ToolRow("近似解", fmt6Raw(rootRaw)),
        ToolRow("迭代次数", i.toString()),
        ToolRow("最终误差", fmt6Raw(errRaw)),
        ToolRow(
            "迭代过程",
            if (lines.isEmpty()) "（区间长度一开始就不大于精度，未迭代）" else lines.joinToString("\n"),
        ),
    )
}

// ---------------------------------------------------------------------------
// 16/17. 绘图工具的输出与预设（Giac 小写函数名写法）
// ---------------------------------------------------------------------------

const val FUNCTION_PLOT_LABEL = "函数图像"
const val PARAMETRIC_PLOT_LABEL = "参数方程图像"

fun functionPlotFailureRows(failed: List<String>): List<ToolRow> =
    if (failed.isEmpty()) {
        emptyList()
    } else {
        listOf(ToolRow("未能绘制的函数", failed.joinToString("\n")))
    }

/** 对应 Dart：series 与 failed 都为空才报「请至少填写一个函数表达式」。 */
fun requireAnyPlotted(seriesCount: Int, failedCount: Int) {
    if (seriesCount == 0 && failedCount == 0) {
        throw ToolInputException("请至少填写一个函数表达式")
    }
}

fun parametricEquationText(
    x: String,
    y: String,
    tMin: String,
    tMax: String,
    step: String,
    count: Int,
): String =
    "x = $x，y = $y；t ∈ [$tMin, $tMax]，步长 $step（共 $count 个采样点）"

data class ParametricPreset(
    val name: String,
    val x: String,
    val y: String,
    val tMin: String,
    val tMax: String,
)

val PARAMETRIC_PRESETS = listOf(
    ParametricPreset("椭圆", "2*cos(t)", "sin(t)", "0", "6.3"),
    ParametricPreset("螺旋线", "t*cos(t)", "t*sin(t)", "0", "12.6"),
    ParametricPreset("抛物线", "t", "t^2", "-2", "2"),
    ParametricPreset("心形线", "2*cos(t)-cos(2*t)", "2*sin(t)-sin(2*t)", "0", "6.3"),
)
