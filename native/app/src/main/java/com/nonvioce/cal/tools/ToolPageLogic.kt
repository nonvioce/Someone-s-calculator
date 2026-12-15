package com.nonvioce.cal.tools

import com.nonvioce.cal.parity.SymjaApproxFormatter
import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory
import org.matheclipse.core.interfaces.IAST
import org.matheclipse.core.interfaces.IExpr
import java.util.Locale
import kotlin.math.abs

/**
 * 批次 9e：剩余 10 个工具的页面层纯逻辑（无 Android 依赖，JVM 单测直接跑）。
 *
 * 与 Dart `lib/tools/<name>.dart` 的 compute 回调逐条对齐：输入 `_need` 文案、
 * Symja 表达式原文、输出 label 顺序、`withApprox` / `exactAndApprox` 规则与 TeX。
 * `ToolsActivity` 只负责收集输入框文本并把这些行渲染成 [ToolRow]。
 */
data class SymjaValue(val text: String, val tex: String?)

object SymjaToolEval {
    private const val TEX_MAX_TEXT = 2000
    private val texFactory: TeXFormFactory by lazy { TeXFormFactory() }

    /** 与 Dart `session.compute(expr)` 同口径：同一个 Symja 内核 + `TeXFormFactory`。 */
    @Synchronized
    fun exact(expr: String): SymjaValue {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val result = evaluator.evaluate(expr)
        val text = result.toString().trim()
        val tex = try {
            val raw = result.toString()
            if (raw.length > TEX_MAX_TEXT) {
                null
            } else {
                val sb = StringBuilder()
                if (texFactory.convert(sb, result)) sb.toString().ifBlank { null } else null
            }
        } catch (t: Throwable) {
            null
        }
        return SymjaValue(text, tex)
    }

    /**
     * 批次 14：照 Dart 表达式原文求值后，把 Symja 返回的数值对象按 [digits] 位小数
     * 格式化（Symja 的 toString 对单值常截成 6 位有效数字，如 `0.9759`；
     * Dart 的 `N[Round[..., 1/10^digits]]` 需要显示到设置位数）。
     * 只做格式化，数值仍来自 Symja 求值结果，绝不回 Kotlin double 重算。
     */
    @Synchronized
    fun formatted(expr: String, digits: Int): String {
        val evaluator = ExprEvaluator(false, 100.toShort())
        return formatValue(evaluator.evaluate(expr), digits)
    }

    /** 列表结果逐项按 [digits] 位小数格式化（顺序与 Symja 返回一致）。 */
    @Synchronized
    fun formattedList(expr: String, digits: Int): List<String> {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val value = evaluator.evaluate(expr)
        if (value is IAST && value.head().toString() == "List") {
            return (1 until value.size()).map { i -> formatValue(value.get(i), digits) }
        }
        val raw = value.toString().trim()
        return parseSymjaNested(raw).map { item ->
            val s = item.toString().substringBefore('`').trim()
            val d = s.toDoubleOrNull()
            if (d != null) ExactApproxFormatter.decimal(d, digits) else s
        }
    }

    private fun formatValue(value: IExpr, digits: Int): String =
        SymjaApproxFormatter.format(value, digits)
            ?: value.toString().trim().substringBefore('`').trim()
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

    val xPairs = "{" + xRows.joinToString(", ") {
        "{${it.value.trim()}, ${it.probability.trim()}}"
    } + "}"
    val yPairs = "{" + yRows.joinToString(", ") {
        "{${it.value.trim()}, ${it.probability.trim()}}"
    } + "}"
    requireSumOne("X", xRows)
    requireSumOne("Y", yRows)

    val convExpr = "With[{x=$xPairs, y=$yPairs}, " +
        "Flatten[Table[{x[[i,1]]+y[[j,1]], x[[i,2]]*y[[j,2]]}, " +
        "{i,1,Length[x]}, {j,1,Length[y]}], 1]]"
    val pairs = parseSymjaNested(SymjaToolEval.exact(convExpr).text)

    val order = mutableListOf<String>()
    val groups = LinkedHashMap<String, MutableList<String>>()
    for (item in pairs) {
        if (item !is List<*> || item.size < 2) continue
        val v = item[0].toString()
        val p = item[1].toString()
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
        val expr = "With[{A=$a,B=$b,C=$c,x=$x,y=$y}, " +
            "Module[{t=(A*x+B*y+C)/(A^2+B^2)}, {x-2*A*t, y-2*B*t}]]"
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
    val expr = "With[{P=$p,Q=$q,R=$rr,A=$a,B=$b,C=$c}, " +
        "Module[{k=2*(P*A+Q*B)/(A^2+B^2)}, {P-A*k, Q-B*k, R-C*k}]]"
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
    val eqs = "{x1^2+y1^2+dd*x1+ee*y1+ff==0, " +
        "x2^2+y2^2+dd*x2+ee*y2+ff==0, " +
        "x3^2+y3^2+dd*x3+ee*y3+ff==0}"
    val noCircle = "\"三点共线（没有外接圆）\""

    val defExpr = "With[{$bind}, Module[{s}, s=Solve[$eqs,{dd,ee,ff}]; " +
        "If[s==={}, $noCircle, {dd,ee,ff} /. First[s]]]]"
    val defs = parseSymjaNested(SymjaToolEval.exact(defExpr).text)
    if (defs.size != 3) {
        return listOf(ToolRow("结果", if (defs.isEmpty()) "" else defs.first().toString()))
    }

    val centerExpr = "With[{$bind}, Module[{s}, s=Solve[$eqs,{dd,ee,ff}]; " +
        "If[s==={}, $noCircle, " +
        "{-dd/2, -ee/2, Sqrt[dd^2+ee^2-4*ff]/2} /. First[s]]]]"
    val defsN = approxListOf(defExpr, digits)
    val center = parseSymjaNested(SymjaToolEval.exact(centerExpr).text)
    val centerN = approxListOf(centerExpr, digits)

    fun at(list: List<String>, i: Int): String = if (i < list.size) list[i] else ""

    val general = polyEqualsZero(
        listOf(
            Triple("1", "x^{2}", "x^2"),
            Triple("1", "y^{2}", "y^2"),
            Triple(defs[0].toString(), "x", "x"),
            Triple(defs[1].toString(), "y", "y"),
            Triple(defs[2].toString(), "", ""),
        ),
    )
    val rows = mutableListOf<ToolRow>()
    rows += ToolRow("圆的一般方程", general.first, general.second)
    rows += ToolRow(
        "D",
        ExactApproxFormatter.withApprox(defs[0].toString(), at(defsN, 0)),
    )
    rows += ToolRow(
        "E",
        ExactApproxFormatter.withApprox(defs[1].toString(), at(defsN, 1)),
    )
    rows += ToolRow(
        "F",
        ExactApproxFormatter.withApprox(defs[2].toString(), at(defsN, 2)),
    )
    if (center.size == 3) {
        rows += ToolRow(
            "圆心",
            "(${ExactApproxFormatter.withApprox(center[0].toString(), at(centerN, 0))}, " +
                "${ExactApproxFormatter.withApprox(center[1].toString(), at(centerN, 1))})",
        )
        rows += ToolRow(
            "半径",
            ExactApproxFormatter.withApprox(center[2].toString(), at(centerN, 2)),
        )
    }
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

    val ra = realLiteral(aRaw)
    val rb = realLiteral(bRaw)

    val guardExpr = "N[{$f /. x -> $ra, $f /. x -> $rb, $ra, $rb}]"
    val guard = parseSymjaNested(SymjaToolEval.exact(guardExpr).text)
    if (guard.size < 4) throw ToolInputException("无法计算区间端点处的函数值")
    val fa = asNumberText(guard[0])
    val fb = asNumberText(guard[1])
    val aVal = asNumberText(guard[2])
    val bVal = asNumberText(guard[3])
    if (fa == null || fb == null) {
        throw ToolInputException("函数在区间端点处无定义或不是实数，请检查表达式与区间")
    }
    if (aVal == null || bVal == null || aVal >= bVal) {
        throw ToolInputException(
            "区间左端点必须小于右端点（a = ${guard[2]}，b = ${guard[3]}）",
        )
    }
    if (fa * fb > 0) {
        throw ToolInputException("函数在区间两端点必须异号：f(a) = $fa，f(b) = $fb")
    }

    if (fa == 0.0 || fb == 0.0) {
        val hitA = fa == 0.0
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

    val tolLiteral = realLiteral(tolRaw)
    val expr = "Module[{f=$f, aa=$ra, bb=$rb, tol=$tolLiteral, " +
        "i=0, c=(aa+bb)/2, fa, fb, fc, out={}}, " +
        "fa=N[f/.x->aa]; fb=N[f/.x->bb]; " +
        "While[Abs[bb-aa]>tol && i<$maxIter, " +
        "c=(aa+bb)/2; fc=N[f/.x->c]; AppendTo[out,{i+1,aa,bb,c,fc}]; " +
        "Which[Abs[fc]<tol, Break[], fa*fc<0, bb=c; fb=fc, True, aa=c; fa=fc]; " +
        "i++]; " +
        "{out, c, i, Abs[bb-aa]}]"
    val parsed = parseSymjaNested(SymjaToolEval.exact(expr).text)
    if (parsed.size < 4) throw ToolInputException("二分法计算没有返回预期结果")
    val rowsItem = parsed[0]
    val cText = parsed[1].toString()
    val iterText = parsed[2].toString()
    val errText = parsed[3].toString()

    val lines = mutableListOf<String>()
    if (rowsItem is List<*>) {
        for (row in rowsItem) {
            if (row !is List<*> || row.size < 5) continue
            lines.add(
                "迭代 ${row[0]}: " +
                    "a=${fmt6(row[1])}, b=${fmt6(row[2])}, " +
                    "c=${fmt6(row[3])}, f(c)=${fmt6(row[4])}",
            )
        }
    }
    return listOf(
        ToolRow("近似解", fmt6(cText)),
        ToolRow("迭代次数", iterText),
        ToolRow("最终误差", fmt6(errText)),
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
