package com.nonvioce.cal.tools

import com.nonvioce.cal.engine.SymEngineCore
import com.nonvioce.cal.engine.SymEngineNative
import com.nonvioce.cal.parity.SymjaApproxFormatter
import java.math.BigInteger
import java.util.Locale
import kotlin.math.abs

/** 若 [raw] 是非负有理数的完全平方，返回其有理平方根串；否则 null。 */
internal fun toolPerfectSquareRoot(raw: String): String? {
    val t = raw.trim()
    val m = Regex("^(\\d+)(?:/(\\d+))?$").matchEntire(t) ?: return null
    val num = m.groupValues[1].toBigIntegerOrNull() ?: return null
    val den = m.groupValues[2].ifEmpty { "1" }.toBigIntegerOrNull() ?: return null
    if (den == BigInteger.ZERO) return null
    val sn = integerSqrt(num) ?: return null
    val sd = integerSqrt(den) ?: return null
    return if (sd == BigInteger.ONE) sn.toString() else "$sn/$sd"
}

private fun integerSqrt(n: BigInteger): BigInteger? {
    if (n.signum() < 0) return null
    if (n.signum() == 0) return BigInteger.ZERO
    var x = n
    var y = x.add(BigInteger.ONE).shiftRight(1)
    while (y < x) {
        x = y
        y = x.add(n.divide(x)).shiftRight(1)
    }
    return if (x.multiply(x) == n) x else null
}

/** 批次 54：已规范化的标量表达式直接交 SymEngine 化简/求值（走共享 worker 串行）。 */
internal fun toolSymEval(expr: String): String =
    SymjaEvalPool.evaluateSymEngine(expr)

/** 把用户输入的一段 Mathematica 风格标量表达式求值成规范 SymEngine 串。 */
internal fun toolSymInput(raw: String): String = SymjaToolEval.exact(raw).text.trim()

internal fun toolSymSum(items: List<String>): String =
    if (items.isEmpty()) "0" else toolSymEval(items.joinToString("+") { "($it)" })

internal fun toolApproxText(exact: String, digits: Int): String =
    ExactApproxFormatter.approxText(exact, digits)

/**
 * 批次 52：工具页面层逻辑（已去掉 matheclipse 类型，改走 SymEngine 字符串门面）。
 * 复杂 Mathematica 表达式（With/Module/Table/Total 等）暂不支持，会抛可读错误。
 */
data class SymjaValue(val text: String, val tex: String?)

object SymjaToolEval {
    private const val TEX_MAX_TEXT = 2000

    fun exact(expr: String): SymjaValue {
        val text = SymjaEvalPool.evaluate(expr).trim()
        val tex = if (text.length > TEX_MAX_TEXT) null else SymjaEvalPool.latexOf(text)
        return SymjaValue(text, tex)
    }

    fun formatted(expr: String, digits: Int): String {
        return try {
            SymjaEvalPool.evaluateApprox(expr, digits)
        } catch (e: Exception) {
            val text = SymjaEvalPool.evaluate(expr).trim()
            SymjaApproxFormatter.format(text, digits) ?: text
        }
    }

    fun formattedList(expr: String, digits: Int): List<String> {
        val raw = SymjaEvalPool.evaluate(expr).trim()
        return parseSymjaNested(raw).map { item ->
            val s = item.toString().substringBefore('`').trim()
            val d = s.toDoubleOrNull()
            if (d != null) {
                ExactApproxFormatter.decimal(d, digits)
            } else {
                runCatching { SymjaEvalPool.evaluateApprox(s, digits) }.getOrNull()
                    ?: SymjaApproxFormatter.format(s, digits)
                    ?: s
            }
        }
    }
}

/** 解析 Symja 列表为嵌套结构（对应 Dart `parseSymjaList`）。 */
fun parseSymjaNested(raw: String): List<Any> {
    val t = raw.trim()
    if (!t.startsWith("{") || !t.endsWith("}")) return listOf(t)
    val out = mutableListOf<Any>()
    val buf = StringBuilder()
    var depth = 0
    for (i in 1 until t.length - 1) {
        val c = t[i]
        when (c) {
            '{', '[', '(' -> depth++
            '}', ']', ')' -> depth--
        }
        if (c == ',' && depth == 0) {
            out.add(parseItem(buf.toString()))
            buf.setLength(0)
            continue
        }
        buf.append(c)
    }
    if (buf.isNotEmpty()) out.add(parseItem(buf.toString()))
    return out
}

private fun parseItem(raw: String): Any {
    val t = raw.trim()
    return if (t.startsWith("{") && t.endsWith("}")) parseSymjaNested(t) else t
}

/** 对应 Dart `asNumber`：去掉 Symja 精度反引号再解析。 */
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

/** 对应 Dart `polyEqualsZero`：拼一条 `… = 0` 的等式（纯文本 + LaTeX）。 */
fun polyEqualsZero(
    terms: List<Triple<String, String, String>>,
): Pair<String, String> {
    val plain = StringBuilder()
    val tex = StringBuilder()
    var first = true

    for ((coef, varTex, varPlain) in terms) {
        val t = coef.trim()
        val n = asNumberText(t)
        if (n != null && n == 0.0) continue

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
            plain.append(if (varPlain.isEmpty()) mag else "$mag·")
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

/** 对应 Dart `sFormula`：S(n) = (A·n + B)·q^n − B 的纯文本与 LaTeX。 */
fun cuoWeiFormula(a: String, b: String, q: String): Pair<String, String> {
    val plain = "S(n) = ($a·n ${signed(b, ::plainFmt)})·$q^n " +
        signed(negate(b), ::plainFmt)
    val tex = "S_{n} = (${texNum(a)}\\cdot n ${signed(b, ::texNum)})\\cdot " +
        "{${texNum(q)}}^{n} ${signed(negate(b), ::texNum)}"
    return plain to tex
}

private fun approxOf(expr: String, digits: Int): String =
    SymjaToolEval.formatted(
        "N[Round[Rationalize[$expr], 1/10^$digits]]",
        digits,
    )

private fun approxListOf(expr: String, digits: Int): List<String> =
    runCatching {
        SymjaToolEval.formattedList(
            "N[Round[Rationalize[$expr], 1/10^$digits]]",
            digits,
        )
    }.getOrElse { emptyList() }

fun computeCuoWeiRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val a = needScalar("a (系数)", inputs.getOrElse(0) { "" })
    val b = needScalar("b (常数)", inputs.getOrElse(1) { "" })
    val q = needScalar("q (公比)", inputs.getOrElse(2) { "" })
    val mRaw = needScalar("m (指数偏移)", inputs.getOrElse(3) { "" })
    val m = mRaw.toIntOrNull() ?: throw ToolInputException("「m (指数偏移)」必须是整数")
    if (abs(m + 1) > 1024) {
        throw ToolInputException("指数偏移 m 过大（|m+1| 不能超过 1024）")
    }

    val isOne = SymjaToolEval.exact("With[{vq=$q}, Equal[vq,1]]").text
    if (isOne == "True") {
        throw ToolInputException("公比 q 不能等于 1（公式要除以 q−1），现在是「$q」")
    }

    val bind = "va=$a,vb=$b,vq=$q,vm=$m"
    val aExpr = "With[{$bind}, va*vq^(vm+1)/(vq-1)]"
    val bExpr = "With[{$bind}, (vb*vq^(vm+1)-(va*vq^(vm+1)/(vq-1)))/(vq-1)]"
    val aRes = SymjaToolEval.exact(aExpr)
    val bRes = SymjaToolEval.exact(bExpr)
    val qv = SymjaToolEval.exact("With[{$bind}, vq]").text
    val av = aRes.text
    val bv = bRes.text

    val formula = cuoWeiFormula(av, bv, qv)
    val aApprox = approxOf(aExpr, digits)
    val bApprox = approxOf(bExpr, digits)

    val rows = mutableListOf<ToolRow>()
    rows += ToolRow("结果 Sₙ = (A·n + B)·qⁿ − B", formula.first, formula.second)
    rows += ToolRow("A", av, aRes.tex)
    if (aApprox != av) rows += ToolRow("A（近似）", aApprox)
    rows += ToolRow("B", bv, bRes.tex)
    if (bApprox != bv) rows += ToolRow("B（近似）", bApprox)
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

private fun requireSumOne(name: String, rows: List<ConvRow>) {
    val probs = "{" + rows.joinToString(", ") { it.probability.trim() } + "}"
    val ok = SymjaToolEval.exact("Total[$probs] == 1").text
    if (ok == "True") return
    val sum = SymjaToolEval.exact("Total[$probs]").text
    throw ToolInputException("$name 的概率之和必须为 1，当前为 $sum")
}

fun computeConvolutionRows(
    xRows: List<ConvRow>,
    yRows: List<ConvRow>,
    digits: Int,
): List<ToolRow> {
    requireConvFilled("X", xRows)
    requireConvFilled("Y", yRows)

    val xValues = xRows.map { toolSymInput(it.value) }
    val xProbs = xRows.map { toolSymInput(it.probability) }
    val yValues = yRows.map { toolSymInput(it.value) }
    val yProbs = yRows.map { toolSymInput(it.probability) }
    requireSumOne("X", xRows)
    requireSumOne("Y", yRows)

    // 批次 54：Table/Flatten/Part 改在 Kotlin 侧展开（数学等价，输出保持 `{值, 概率}`）。
    val pairs = ArrayList<List<String>>()
    for (i in xValues.indices) {
        for (j in yValues.indices) {
            val v = toolSymEval("(${xValues[i]})+(${yValues[j]})")
            val p = toolSymEval("(${xProbs[i]})*(${yProbs[j]})")
            pairs.add(listOf(v, p))
        }
    }

    val order = mutableListOf<String>()
    val groups = LinkedHashMap<String, MutableList<String>>()
    for (item in pairs) {
        val v = item[0]
        val p = item[1]
        groups.getOrPut(v) {
            order.add(v)
            mutableListOf()
        }.add(p)
    }

    val sorted: List<Any> = if (order.isEmpty()) {
        emptyList()
    } else {
        parseSymjaNested(SymjaToolEval.exact("Sort[{${order.joinToString(", ")}}]").text)
    }

    val rows = mutableListOf<ToolRow>()
    val groupSums = mutableListOf<String>()
    for (v in sorted) {
        val key = v.toString()
        val ps = groups[key] ?: continue
        val expr = "Total[{${ps.joinToString(", ")}}]"
        // 批次 25：精确列强制 Rationalize（输入写 0.5/0.25 时 Symja 的 Total 会是小数，
        // 不能把精确列降级成小数）；近似列继续按设置位数取。
        val exactExpr = "Rationalize[$expr]"
        val total = SymjaToolEval.exact(exactExpr).text
        val totalN = approxOf(expr, digits)
        groupSums.add(total)
        rows += ToolRow(
            "X + Y = $key",
            ExactApproxFormatter.withApprox(total, totalN),
        )
    }

    val grandExpr = "Total[{${groupSums.joinToString(", ")}}]"
    val grand = SymjaToolEval.exact("Rationalize[$grandExpr]").text
    val grandN = SymjaToolEval.formatted(
        "N[Rationalize[$grandExpr], $digits]",
        digits,
    )
    rows += ToolRow("概率总和", ExactApproxFormatter.withApprox(grand, grandN))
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
    val rows = mutableListOf<ToolRow>()
    rows += ExactApproxFormatter.richRowsFor(
        "方案数 k!·S($n,$k)",
        "Factorial[$k]*StirlingS2[$n, $k]",
        digits,
    )
    rows += ToolRow(
        "斯特林数 S($n,$k)",
        SymjaToolEval.exact("StirlingS2[$n, $k]").text,
    )
    return rows
}

// ---------------------------------------------------------------------------
// 11. n 边形染色
// ---------------------------------------------------------------------------

fun computeCycleColoringRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val n = inputs.getOrElse(0) { "" }.trim().toIntOrNull()
    val k = inputs.getOrElse(1) { "" }.trim().toIntOrNull()
    if (n == null || n < 3) throw ToolInputException("n 要填一个不小于 3 的整数")
    if (k == null || k < 1) throw ToolInputException("k 要填一个正整数")
    if (k > 2 && n > 63) throw ToolInputException("n 过大（上限 63）")
    return ExactApproxFormatter.richRowsFor(
        "染色方案数",
        "($k-1)^$n + ($k-1)*(-1)^$n",
        digits,
    )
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

private fun rejectDegenerateLine(a: String, b: String) {
    val zero = SymjaToolEval.exact("With[{A=$a,B=$b}, And[Equal[A,0], Equal[B,0]]]").text
    if (zero == "True") {
        throw ToolInputException("A 和 B 不能同时为 0（那不是一条直线），现在是 A=$a、B=$b")
    }
}

private fun symmetryLineRows(
    exact: List<Any>,
    approx: List<Any>,
): List<ToolRow> {
    if (exact.size < 3) {
        return listOf(ToolRow("对称直线方程", exact.joinToString(", ")))
    }
    fun eq(coeffs: List<Any>): Pair<String, String> = polyEqualsZero(
        listOf(
            Triple(coeffs.getOrElse(0) { "" }.toString(), "x", "x"),
            Triple(coeffs.getOrElse(1) { "" }.toString(), "y", "y"),
            Triple(coeffs.getOrElse(2) { "" }.toString(), "", ""),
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
        val x = v[0]
        val y = v[1]
        val a = v[2]
        val b = v[3]
        val c = v[4]
        rejectDegenerateLine(a, b)
        // 批次 54：Module 局部变量改直接展开（与 t=(A*x+B*y+C)/(A^2+B^2) 数学等价）。
        val t = "((A*x+B*y+C)/(A^2+B^2))"
        val expr = "With[{A=$a,B=$b,C=$c,x=$x,y=$y}, " +
            "{x-2*A*$t, y-2*B*$t}]"
        val r = parseSymjaNested(SymjaToolEval.exact(expr).text)
        val rN = approxListOf(expr, digits)
        fun pair(i: Int): String = ExactApproxFormatter.withApprox(
            r.getOrNull(i)?.toString() ?: "",
            rN.getOrNull(i) ?: "",
        )
        return listOf(ToolRow("对称点", "(${pair(0)}, ${pair(1)})"))
    }

    if (mode == 1) {
        val a = v[0]
        val b = v[1]
        val c = v[2]
        val x = v[3]
        val y = v[4]
        val expr = "With[{A=$a,B=$b,C=$c,x=$x,y=$y}, " +
            "{A, B, -2*A*x-2*B*y-C}]"
        val r = parseSymjaNested(SymjaToolEval.exact(expr).text)
        val n = approxListOf(expr, digits)
        return symmetryLineRows(r, n)
    }

    val p = v[0]
    val q = v[1]
    val rr = v[2]
    val a = v[3]
    val b = v[4]
    val c = v[5]
    rejectDegenerateLine(a, b)
    val k = "(2*(P*A+Q*B)/(A^2+B^2))"
    val expr = "With[{P=$p,Q=$q,R=$rr,A=$a,B=$b,C=$c}, " +
        "{P-A*$k, Q-B*$k, R-C*$k}]"
    val r = parseSymjaNested(SymjaToolEval.exact(expr).text)
    val n = approxListOf(expr, digits)
    return symmetryLineRows(r, n)
}

// ---------------------------------------------------------------------------
// 13. 圆的方程
// ---------------------------------------------------------------------------

fun computeCircleEquationRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val labels = listOf("点1 x", "点1 y", "点2 x", "点2 y", "点3 x", "点3 y")
    val v = labels.mapIndexed { i, label ->
        needScalar(label, inputs.getOrElse(i) { "" })
    }
    val bind = "x1=${v[0]},y1=${v[1]},x2=${v[2]},y2=${v[3]},x3=${v[4]},y3=${v[5]}"

    // 批次 54：SymEngine 没有多元 Solve/ReplaceAll，圆方程直接用克拉默法则展开。
    // x^2+y^2 + D*x + E*y + F = 0，三点代入得到关于 D/E/F 的三元线性方程组。
    val rhs1 = "-(x1^2+y1^2)"
    val rhs2 = "-(x2^2+y2^2)"
    val rhs3 = "-(x3^2+y3^2)"
    val detA = "x1*(y2-y3)-y1*(x2-x3)+(x2*y3-y2*x3)"
    val detD = "$rhs1*(y2-y3)-y1*($rhs2-$rhs3)+($rhs2*y3-y2*$rhs3)"
    val detE = "x1*($rhs2-$rhs3)-$rhs1*(x2-x3)+(x2*$rhs3-$rhs2*x3)"
    val detF = "x1*(y2*$rhs3-$rhs2*y3)-y1*(x2*$rhs3-$rhs2*x3)+$rhs1*(x2*y3-y2*x3)"

    fun withEval(body: String): String =
        SymjaToolEval.exact("With[{$bind}, $body]").text.trim()

    if (withEval(detA) == "0") {
        return listOf(ToolRow("结果", "三点共线（没有外接圆）"))
    }
    val dB = "($detD)/($detA)"
    val eB = "($detE)/($detA)"
    val fB = "($detF)/($detA)"
    val dx = withEval("$dB")
    val ex = withEval("$eB")
    val fx = withEval("$fB")
    val centerX = withEval("(-($dB)/2)")
    val centerY = withEval("(-($eB)/2)")
    val radicand = withEval("($dB)^2+($eB)^2-4*($fB)")
    val sqrtRadicand = toolPerfectSquareRoot(radicand)
    val radius = if (sqrtRadicand != null) {
        toolSymEval("($sqrtRadicand)/2")
    } else {
        withEval("Sqrt[($dB)^2+($eB)^2-4*($fB)]/2")
    }

    val general = polyEqualsZero(
        listOf(
            Triple("1", "x^{2}", "x^2"),
            Triple("1", "y^{2}", "y^2"),
            Triple(dx, "x", "x"),
            Triple(ex, "y", "y"),
            Triple(fx, "", ""),
        ),
    )
    val rows = mutableListOf<ToolRow>()
    rows += ToolRow("圆的一般方程", general.first, general.second)
    rows += ToolRow("D", ExactApproxFormatter.withApprox(dx, toolApproxText(dx, digits)))
    rows += ToolRow("E", ExactApproxFormatter.withApprox(ex, toolApproxText(ex, digits)))
    rows += ToolRow("F", ExactApproxFormatter.withApprox(fx, toolApproxText(fx, digits)))
    rows += ToolRow(
        "圆心",
        "(${ExactApproxFormatter.withApprox(centerX, toolApproxText(centerX, digits))}, " +
            "${ExactApproxFormatter.withApprox(centerY, toolApproxText(centerY, digits))})",
    )
    rows += ToolRow("半径", ExactApproxFormatter.withApprox(radius, toolApproxText(radius, digits)))
    return rows
}

// ---------------------------------------------------------------------------
// 14. 三点法向量
// ---------------------------------------------------------------------------

fun computeVectorNormalRows(inputs: List<String>): List<ToolRow> {
    val coords = List(9) { inputs.getOrElse(it) { "" }.trim() }
    fun coord(point: Int, axis: Int): String =
        coords[point * 3 + axis].ifEmpty { "0" }
    fun edge(from: Int, to: Int): String =
        "{(${coord(to, 0)}) - (${coord(from, 0)}), " +
            "(${coord(to, 1)}) - (${coord(from, 1)}), " +
            "(${coord(to, 2)}) - (${coord(from, 2)})}"

    val ab = edge(0, 1)
    val ac = edge(0, 2)
    val r = SymjaToolEval.exact("Cross[$ab, $ac]")
    return listOf(
        ToolRow("法向量 AB × AC", r.text, r.tex),
        ToolRow("说明", "法向量由向量 AB 与向量 AC 的叉积计算得到。"),
    )
}

// ---------------------------------------------------------------------------
// 15. 二分法求根
// ---------------------------------------------------------------------------

private fun realLiteral(raw: String): String {
    val t = raw.trim()
    return if (Regex("^[+-]?\\d+$").matches(t)) "$t." else t
}

private fun fmt6(item: Any?): String {
    val s = if (item is String) item else item.toString()
    val n = asNumberText(s)
    return if (n == null) s else String.format(Locale.US, "%.6f", n)
}

fun computeBisectionRows(inputs: List<String>): List<ToolRow> {
    val f = inputs.getOrElse(0) { "" }.trim()
    val aRaw = inputs.getOrElse(1) { "" }.trim()
    val bRaw = inputs.getOrElse(2) { "" }.trim()
    val tolRaw = inputs.getOrElse(3) { "" }.trim()
    val maxIterRaw = inputs.getOrElse(4) { "" }.trim()

    if (f.isEmpty()) throw ToolInputException("请输入函数表达式 f(x)")
    if (aRaw.isEmpty() || bRaw.isEmpty()) throw ToolInputException("请填写区间端点 a 和 b")
    val maxIter = maxIterRaw.toIntOrNull()
    if (maxIter == null || maxIter <= 0) throw ToolInputException("最大迭代次数必须是正整数")
    if (maxIter > 100000) throw ToolInputException("最大迭代次数过大（上限 100000）")
    val tol = tolRaw.toDoubleOrNull()
    if (tol == null || !tol.isFinite() || tol <= 0.0) {
        throw ToolInputException("精度 tolerance 必须大于 0")
    }

    // 批次 54：While/Which/ReplaceAll 改在 Kotlin 循环（逐点仍由 SymEngine 求值）。
    fun numericOf(exprRaw: String): Double? = runCatching {
        val text = SymjaToolEval.formatted("N[$exprRaw]", 15).trim()
        text.toDoubleOrNull()?.takeIf { it.isFinite() }
    }.getOrNull()

    val xPattern = Regex("(?<![A-Za-z0-9_])x(?![A-Za-z0-9_])")
    fun evalAt(pointRaw: String): Double? = runCatching {
        val substituted = xPattern.replace(f, "($pointRaw)")
        val text = SymjaToolEval.formatted("N[$substituted]", 15).trim()
        text.toDoubleOrNull()?.takeIf { it.isFinite() }
    }.getOrNull()

    val aVal = numericOf(aRaw)
    val bVal = numericOf(bRaw)
    val fa = evalAt(aRaw)
    val fb = evalAt(bRaw)
    val faVal = fa
        ?: throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
    val fbVal = fb
        ?: throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
    val aNumber = aVal
        ?: throw ToolInputException("区间左端点必须小于右端点（a = $aRaw，b = $bRaw）")
    val bNumber = bVal
        ?: throw ToolInputException("区间左端点必须小于右端点（a = $aRaw，b = $bRaw）")
    if (aNumber >= bNumber) {
        throw ToolInputException(
            "区间左端点必须小于右端点（a = $aRaw，b = $bRaw）",
        )
    }
    if (faVal * fbVal > 0) {
        throw ToolInputException("函数在区间两端点必须异号：f(a) = $faVal，f(b) = $fbVal")
    }

    if (faVal == 0.0 || fbVal == 0.0) {
        val hitA = faVal == 0.0
        val v = if (hitA) aNumber else bNumber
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

    var aa = aNumber
    var bb = bNumber
    var fLow = faVal
    var c = (aa + bb) / 2.0 // 对应原表达式 c=(aa+bb)/2
    var iterations = 0
    val lines = mutableListOf<String>()
    while (abs(bb - aa) > tol && iterations < maxIter) {
        c = (aa + bb) / 2.0
        val fc = evalAt(c.toString())
            ?: throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
        iterations++
        lines.add(
            "迭代 $iterations: " +
                "a=${fmt6(aa)}, b=${fmt6(bb)}, " +
                "c=${fmt6(c)}, f(c)=${fmt6(fc)}",
        )
        if (abs(fc) < tol) break
        if (fLow * fc < 0) {
            bb = c
        } else {
            aa = c
            fLow = fc
        }
    }
    return listOf(
        ToolRow("近似解", fmt6(c)),
        ToolRow("迭代次数", iterations.toString()),
        ToolRow("最终误差", fmt6(abs(bb - aa))),
        ToolRow(
            "迭代过程",
            if (lines.isEmpty()) "（区间长度一开始就不大于精度，未迭代）" else lines.joinToString("\n"),
        ),
    )
}

// ---------------------------------------------------------------------------
// 16/17. 绘图工具的输出与预设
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
    ParametricPreset("椭圆", "2*Cos[t]", "Sin[t]", "0", "6.3"),
    ParametricPreset("螺旋线", "t*Cos[t]", "t*Sin[t]", "0", "12.6"),
    ParametricPreset("抛物线", "t", "t^2", "-2", "2"),
    ParametricPreset("心形线", "2*Cos[t]-Cos[2*t]", "2*Sin[t]-Sin[2*t]", "0", "6.3"),
)
