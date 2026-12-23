package com.nonvioce.cal.tools

import com.nonvioce.cal.parity.SymjaApproxFormatter
import java.math.BigDecimal
import java.math.BigInteger
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 批次 9e：剩余 10 个工具的页面层纯逻辑（无 Android 依赖，JVM 单测直接跑）。
 *
 * 批次 64：17 工具表达式迁 Giac 口径；页面层数值改 Kotlin 精确计算（有理数 + 根式），
 * 不再依赖 Mathematica/Symja 表达式；用户可见公式统一 Giac 写法（小写名、`()`、`*`、`^`）。
 */
data class SymjaValue(val text: String, val tex: String?)

object SymjaToolEval {
    private const val TEX_MAX_TEXT = 2000

    fun exact(expr: String): SymjaValue {
        val text = SymjaEvalPool.evaluate(expr).trim()
        val tex = if (text.length > TEX_MAX_TEXT) null else SymjaEvalPool.latex(text)
        return SymjaValue(text, tex)
    }

    fun formatted(expr: String, digits: Int): String =
        formatValue(SymjaEvalPool.evaluate(expr), digits)

    fun formattedList(expr: String, digits: Int): List<String> {
        val raw = SymjaEvalPool.evaluate(expr).trim()
        return parseSymjaNested(raw).map { item ->
            val s = item.toString().trim()
            val d = s.toDoubleOrNull()
            if (d != null) ExactApproxFormatter.decimal(d, digits) else s
        }
    }

    private fun formatValue(raw: String, digits: Int): String =
        SymjaApproxFormatter.format(raw, digits) ?: raw.trim()
}

/** 解析列表（`[...]` / `list[...]` / `{...}`）为嵌套结构。 */
fun parseSymjaNested(raw: String): List<Any> {
    val t = raw.trim()
    val body = when {
        t.startsWith("list[") && t.endsWith("]") -> t.substring(5, t.length - 1)
        t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
        t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
        else -> return listOf(t)
    }
    if (body.isBlank()) return emptyList()
    val out = mutableListOf<Any>()
    val buf = StringBuilder()
    var depth = 0
    for (c in body) {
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
    if (buf.isNotEmpty() || out.isNotEmpty()) out.add(parseItem(buf.toString()))
    return out
}

private fun parseItem(raw: String): Any {
    val t = raw.trim()
    return if ((t.startsWith("{") && t.endsWith("}")) ||
        (t.startsWith("[") && t.endsWith("]")) ||
        (t.startsWith("list[") && t.endsWith("]"))
    ) {
        parseSymjaNested(t)
    } else {
        t
    }
}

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
    if (abs(m + 1) > 1024) {
        throw ToolInputException("指数偏移 m 过大（|m+1| 不能超过 1024）")
    }
    val a = parseRatInput(aRaw, "a (系数)")
    val b = parseRatInput(bRaw, "b (常数)")
    val q = parseRatInput(qRaw, "q (公比)")
    if (q == Rat.ONE) {
        throw ToolInputException("公比 q 不能等于 1（公式要除以 q−1），现在是「$qRaw」")
    }
    val exp = m + 1
    if (q.isZero && exp < 0) throw ToolInputException("公比 q = 0 且指数为负时无定义")
    val qPow = q.pow(exp)
    val A = a * qPow / (q - Rat.ONE)
    val B = (b * qPow - A) / (q - Rat.ONE)

    val aExact = A.toString()
    val bExact = B.toString()
    val qExact = q.toString()
    val formula = cuoWeiFormula(aExact, bExact, qExact)
    val aApprox = A.approx(digits)
    val bApprox = B.approx(digits)

    val rows = mutableListOf<ToolRow>()
    rows += ToolRow("结果 S(n) = (A*n + B)*q^n - B", formula.first, formula.second)
    rows += exactApproxRows("A", aExact, aApprox)
    rows += exactApproxRows("B", bExact, bApprox)
    return rows
}

// ---------------------------------------------------------------------------
// 4. 卷积分布列
// ---------------------------------------------------------------------------

data class ConvRow(val value: String, val probability: String)

private data class ConvPairItem(val sum: Rat, val prob: Rat, val order: Int)

private fun requireConvFilled(name: String, rows: List<ConvRow>) {
    for ((i, row) in rows.withIndex()) {
        if (row.value.trim().isEmpty() || row.probability.trim().isEmpty()) {
            throw ToolInputException("$name 的第 ${i + 1} 行还有空栏，请把取值和概率都填上")
        }
    }
}

private fun parseConvRows(name: String, rows: List<ConvRow>): List<Pair<Rat, Rat>> =
    rows.mapIndexed { i, row ->
        val v = Rat.parse(row.value.trim())
            ?: throw ToolInputException("$name 第 ${i + 1} 行的取值不是有效数字：${row.value.trim()}")
        val p = Rat.parse(row.probability.trim())
            ?: throw ToolInputException("$name 第 ${i + 1} 行的概率不是有效数字：${row.probability.trim()}")
        if (p.n.signum() < 0) throw ToolInputException("$name 的概率不能为负数")
        v to p
    }

private fun requireSumOne(name: String, parsed: List<Pair<Rat, Rat>>) {
    var sum = Rat.ZERO
    for ((_, p) in parsed) sum += p
    if (sum == Rat.ONE) return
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

    val items = mutableListOf<ConvPairItem>()
    var order = 0
    for ((xv, xp) in xs) {
        for ((yv, yp) in ys) {
            items.add(ConvPairItem(xv + yv, xp * yp, order++))
        }
    }
    items.sortWith(compareBy<ConvPairItem> { it.sum }.thenBy { it.order })

    val values = mutableListOf<Rat>()
    val probs = mutableListOf<Rat>()
    for (item in items) {
        if (values.isNotEmpty() && item.sum == values.last()) {
            probs[probs.size - 1] = probs[probs.size - 1] + item.prob
        } else {
            values.add(item.sum)
            probs.add(item.prob)
        }
    }

    val rows = mutableListOf<ToolRow>()
    var grand = Rat.ZERO
    for (i in values.indices) {
        val exact = probs[i].toString()
        val approx = probs[i].approx(digits)
        grand += probs[i]
        rows += ToolRow(
            "X + Y = ${values[i]}",
            ExactApproxFormatter.withApprox(exact, approx),
        )
    }
    val grandExact = grand.toString()
    val grandApprox = grand.approx(digits)
    rows += ToolRow(
        "概率总和",
        ExactApproxFormatter.withApprox(grandExact, grandApprox),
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
    val result = computeGroupAllocation(n, k)
    val ways = result.ways.toString()
    val stirling = result.stirling.toString()
    val rows = mutableListOf<ToolRow>()
    rows += exactApproxRows("方案数 k!·S($n,$k)", ways, ways)
    rows += ToolRow("斯特林数 S($n,$k)", stirling, exactTexOf(stirling))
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
    val count = computeCycleColoring(n, k).count.toString()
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

private fun rejectDegenerateLine(aRaw: String, bRaw: String) {
    val a = parseRatInput(aRaw, "直线 A")
    val b = parseRatInput(bRaw, "直线 B")
    if (a.isZero && b.isZero) {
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

private fun approxRatStrings(values: List<Rat>, digits: Int): List<String> =
    values.map { it.approx(digits) }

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
        val x = parseRatInput(xRaw, "点 x")
        val y = parseRatInput(yRaw, "点 y")
        val A = parseRatInput(aRaw, "直线 A")
        val B = parseRatInput(bRaw, "直线 B")
        val C = parseRatInput(cRaw, "直线 C")
        val denom = A * A + B * B
        if (denom.isZero) throw ToolInputException("直线系数全为 0（无法求对称点）")
        val t = (A * x + B * y + C) / denom
        val rx = x - A * t * 2
        val ry = y - B * t * 2
        fun pair(exact: Rat): String =
            ExactApproxFormatter.withApprox(exact.toString(), exact.approx(digits))
        return listOf(ToolRow("对称点", "(${pair(rx)}, ${pair(ry)})"))
    }

    if (mode == 1) {
        val aRaw = v[0]
        val bRaw = v[1]
        val cRaw = v[2]
        val xRaw = v[3]
        val yRaw = v[4]
        val A = parseRatInput(aRaw, "直线 A")
        val B = parseRatInput(bRaw, "直线 B")
        val C = parseRatInput(cRaw, "直线 C")
        val x = parseRatInput(xRaw, "点 x")
        val y = parseRatInput(yRaw, "点 y")
        val coeffs = listOf(A, B, C - A * x * 2 - B * y * 2)
        return symmetryLineRows(
            coeffs.map { it.toString() },
            approxRatStrings(coeffs, digits),
        )
    }

    val pRaw = v[0]
    val qRaw = v[1]
    val rRaw = v[2]
    val aRaw = v[3]
    val bRaw = v[4]
    val cRaw = v[5]
    rejectDegenerateLine(aRaw, bRaw)
    val P = parseRatInput(pRaw, "原直线 A")
    val Q = parseRatInput(qRaw, "原直线 B")
    val R = parseRatInput(rRaw, "原直线 C")
    val A = parseRatInput(aRaw, "对称轴 A")
    val B = parseRatInput(bRaw, "对称轴 B")
    val C = parseRatInput(cRaw, "对称轴 C")
    val denom = A * A + B * B
    if (denom.isZero) throw ToolInputException("A 和 B 不能同时为 0（那不是一条直线）")
    val k = (P * A + Q * B) * 2 / denom
    val coeffs = listOf(P - A * k, Q - B * k, R - C * k)
    return symmetryLineRows(
        coeffs.map { it.toString() },
        approxRatStrings(coeffs, digits),
    )
}

// ---------------------------------------------------------------------------
// 13. 圆的方程
// ---------------------------------------------------------------------------

fun computeCircleEquationRows(inputs: List<String>, digits: Int): List<ToolRow> {
    val labels = listOf("点1 x", "点1 y", "点2 x", "点2 y", "点3 x", "点3 y")
    val v = labels.mapIndexed { i, label ->
        needScalar(label, inputs.getOrElse(i) { "" })
    }
    val x1 = parseRatInput(v[0], "点1 x")
    val y1 = parseRatInput(v[1], "点1 y")
    val x2 = parseRatInput(v[2], "点2 x")
    val y2 = parseRatInput(v[3], "点2 y")
    val x3 = parseRatInput(v[4], "点3 x")
    val y3 = parseRatInput(v[5], "点3 y")

    val det = x1 * (y2 - y3) - y1 * (x2 - x3) + (x2 * y3 - x3 * y2)
    if (det.isZero) {
        return listOf(ToolRow("结果", "三点共线（没有外接圆）"))
    }
    val r1 = -(x1 * x1 + y1 * y1)
    val r2 = -(x2 * x2 + y2 * y2)
    val r3 = -(x3 * x3 + y3 * y3)
    val dNum = r1 * (y2 - y3) - y1 * (r2 - r3) + (r2 * y3 - y2 * r3)
    val eNum = x1 * (r2 - r3) - r1 * (x2 - x3) + (x2 * r3 - r2 * x3)
    val fNum = x1 * (y2 * r3 - r2 * y3) - y1 * (x2 * r3 - r2 * x3) +
        r1 * (x2 * y3 - y2 * x3)
    val D = dNum / det
    val E = eNum / det
    val F = fNum / det

    val centerX = -D / 2
    val centerY = -E / 2
    val radiusSq = (D * D + E * E - F * 4) / 4
    val radius = GExpr.sqrtOf(radiusSq)

    fun withApprox(r: Rat): String =
        ExactApproxFormatter.withApprox(r.toString(), r.approx(digits))

    val general = polyEqualsZero(
        listOf(
            Triple("1", "x^{2}", "x^2"),
            Triple("1", "y^{2}", "y^2"),
            Triple(D.toString(), "x", "x"),
            Triple(E.toString(), "y", "y"),
            Triple(F.toString(), "", ""),
        ),
    )
    val radiusExact = radius.formatExact()
    val radiusApprox = radius.approx(digits)
    val rows = mutableListOf<ToolRow>()
    rows += ToolRow("圆的一般方程", general.first, general.second)
    rows += ToolRow("D", withApprox(D))
    rows += ToolRow("E", withApprox(E))
    rows += ToolRow("F", withApprox(F))
    rows += ToolRow("圆心", "(${withApprox(centerX)}, ${withApprox(centerY)})")
    rows += ToolRow(
        "半径",
        ExactApproxFormatter.withApprox(radiusExact, radiusApprox),
        radius.tex(),
    )
    return rows
}

// ---------------------------------------------------------------------------
// 14. 三点法向量
// ---------------------------------------------------------------------------

private fun parseG(raw: String, label: String): GExpr {
    val t = raw.trim()
    if (t.isEmpty()) return GExpr.ZERO
    return GExpr.parse(t) ?: throw ToolInputException("「$label」不是有效数字：$t")
}

fun computeVectorNormalRows(inputs: List<String>): List<ToolRow> {
    val labels = listOf(
        "点 A 的 x", "点 A 的 y", "点 A 的 z",
        "点 B 的 x", "点 B 的 y", "点 B 的 z",
        "点 C 的 x", "点 C 的 y", "点 C 的 z",
    )
    val c = labels.mapIndexed { i, label -> parseG(inputs.getOrElse(i) { "" }, label) }
    val ax = c[0]; val ay = c[1]; val az = c[2]
    val bx = c[3]; val by = c[4]; val bz = c[5]
    val cx = c[6]; val cy = c[7]; val cz = c[8]
    val abx = bx - ax; val aby = by - ay; val abz = bz - az
    val acx = cx - ax; val acy = cy - ay; val acz = cz - az
    val nx = aby * acz - abz * acy
    val ny = abz * acx - abx * acz
    val nz = abx * acy - aby * acx
    val text = "[" + listOf(nx, ny, nz).joinToString(", ") { it.formatExact() } + "]"
    val tex = "\\left[" + listOf(nx, ny, nz).joinToString(", ") { it.tex() } + "\\right]"
    return listOf(
        ToolRow("法向量 AB × AC", text, tex),
        ToolRow("说明", "法向量由向量 AB 与向量 AC 的叉积计算得到。"),
    )
}

// ---------------------------------------------------------------------------
// 15. 二分法求根
// ---------------------------------------------------------------------------

private fun fmt6(v: Double): String = String.format(Locale.US, "%.6f", v)

private val BISECTION_VAR = Regex("(?<![A-Za-z0-9_])x(?![A-Za-z0-9_])")

private fun evalBisectionFunction(expr: String, x: Double): Double? {
    val literal = BigDecimal.valueOf(x).toPlainString()
    val src = BISECTION_VAR.replace(expr, "($literal)")
    val raw = runCatching {
        SymjaEvalPool.evaluate("evalf($src, 15)").trim()
    }.getOrNull() ?: return null
    if (raw.isEmpty() || raw.contains("undef") || raw.contains("infinity") ||
        raw.contains("Infinity") || raw.contains("NaN") || raw.contains("i")
    ) {
        return null
    }
    return raw.replace(" ", "").toDoubleOrNull()
}

private data class BisectionRowInternal(
    val iteration: Int,
    val a: Double,
    val b: Double,
    val c: Double,
    val fc: Double,
)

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

    val aVal = parseRatInput(aRaw, "区间左端点 a").toDouble()
    val bVal = parseRatInput(bRaw, "区间右端点 b").toDouble()
    if (aVal >= bVal) {
        throw ToolInputException("区间左端点必须小于右端点（a = $aRaw，b = $bRaw）")
    }
    val fa0 = evalBisectionFunction(f, aVal)
        ?: throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
    val fb0 = evalBisectionFunction(f, bVal)
        ?: throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
    if (fa0 * fb0 > 0.0) {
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

    var lo = aVal
    var hi = bVal
    var fa = fa0
    var c = (lo + hi) / 2.0
    var i = 0
    val rows = mutableListOf<BisectionRowInternal>()
    while (abs(hi - lo) > tol && i < maxIter) {
        c = (lo + hi) / 2.0
        val fc = evalBisectionFunction(f, c)
            ?: throw ToolInputException("函数在区间内无定义或不是实数，请检查表达式与区间")
        i++
        rows.add(BisectionRowInternal(i, lo, hi, c, fc))
        // 与旧 Giac/Symja 口径一致：先记录并计数，再判 |f(c)|<tol 提前退出。
        if (abs(fc) < tol) break
        if ((fa < 0.0) != (fc < 0.0)) {
            hi = c
        } else {
            lo = c
            fa = fc
        }
    }

    val lines = rows.map { row ->
        "迭代 ${row.iteration}: a=${fmt6(row.a)}, b=${fmt6(row.b)}, c=${fmt6(row.c)}, f(c)=${fmt6(row.fc)}"
    }
    return listOf(
        ToolRow("近似解", fmt6(c)),
        ToolRow("迭代次数", i.toString()),
        ToolRow("最终误差", fmt6(abs(hi - lo))),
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
