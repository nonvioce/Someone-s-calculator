package com.nonvioce.cal.complexplugin

import com.nonvioce.cal.plugin.PluginHost
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** 输入/计算错误：页面直接展示 message。 */
class ComplexInputException(message: String) : Exception(message)

/**
 * 求值桥：线上走宿主 [PluginHost.evaluate]（Giac），JVM 单测可注入 testEvaluator。
 * 插件不做任何数值运算，只拼接 Giac 表达式并解析/排版结果。
 */
object ComplexEval {
    @Volatile
    var host: PluginHost? = null

    @Volatile
    var testEvaluator: ((String) -> String)? = null

    fun evaluate(expr: String): String {
        val h = host
        if (h != null) return h.evaluate(expr)
        val t = testEvaluator
        if (t != null) return t(expr)
        throw IllegalStateException("插件求值引擎未就绪")
    }

    fun raw(expr: String): String = try {
        evaluate(expr).trim()
    } catch (e: Exception) {
        "ERROR: ${e.message ?: e.javaClass.simpleName}"
    }

    fun failed(out: String): Boolean {
        val t = out.trim()
        if (t.isEmpty()) return true
        if (t.startsWith("ERROR", ignoreCase = true) || t.startsWith("Error")) return true
        if (t.contains("ERROR:")) return true
        val lower = t.lowercase()
        return lower == "undef" || lower == "nan" || lower.contains("exception")
    }
}

fun normalizeComplexInput(raw: String): String {
    var s = raw.trim()
        .replace('×', '*')
        .replace('÷', '/')
        .replace('−', '-')
        .replace('（', '(')
        .replace('）', ')')
        .replace("π", "pi")
    s = Regex("(\\d)\\s*pi(?![A-Za-z])").replace(s) { "${it.groupValues[1]}*pi" }
    s = Regex("(\\d)\\s*i(?![A-Za-z])").replace(s) { "${it.groupValues[1]}*i" }
    return s
}

fun cleanComplexExpr(raw: String, label: String): String {
    val t = normalizeComplexInput(raw)
    if (t.isEmpty()) throw ComplexInputException("请填写$label")
    if (t.contains('\n') || t.contains(';') || t.contains(":=")) {
        throw ComplexInputException("$label 含有不支持的字符")
    }
    return t
}

private fun precOf(digits: Int): Int = (digits + 4).coerceIn(4, 15)

internal fun splitTopLevel(body: String): List<String> {
    val out = mutableListOf<String>()
    val buf = StringBuilder()
    var depth = 0
    for (c in body) {
        when (c) {
            '(', '[', '{' -> depth++
            ')', ']', '}' -> depth--
        }
        if (c == ',' && depth == 0) {
            out.add(buf.toString().trim())
            buf.setLength(0)
            continue
        }
        buf.append(c)
    }
    if (buf.isNotEmpty() || out.isNotEmpty()) out.add(buf.toString().trim())
    return out
}

fun parseNumberText(raw: String): Double? {
    val t = raw.trim().trim('(', ')')
    if (t.isEmpty()) return null
    t.toDoubleOrNull()?.let { return it }
    val lower = t.lowercase()
    if (lower.contains("inf") || lower.contains("undef") || lower.contains("nan")) return null
    val slash = t.indexOf('/')
    if (slash > 0 && slash == t.lastIndexOf('/')) {
        val a = t.substring(0, slash).trim().trim('(', ')').toDoubleOrNull() ?: return null
        val b = t.substring(slash + 1).trim().trim('(', ')').toDoubleOrNull() ?: return null
        if (b == 0.0) return null
        return a / b
    }
    return null
}

fun parseNumberList(raw: String): List<Double?> {
    var t = raw.trim()
    if (t.startsWith("list[")) t = t.substring(5)
    if (t.startsWith("[") && t.endsWith("]")) t = t.substring(1, t.length - 1)
    if (t.startsWith("{") && t.endsWith("}")) t = t.substring(1, t.length - 1)
    if (t.isBlank()) return emptyList()
    return splitTopLevel(t).map { parseNumberText(it) }
}

/** 用 Giac 取表达式的 (Re, Im) 数值坐标；失败返回 null。仅做坐标解析。 */
fun coordinatesOf(expr: String, digits: Int): Pair<Double, Double>? {
    val out = ComplexEval.raw("evalf([re(($expr)), im(($expr))], ${precOf(digits)})")
    if (ComplexEval.failed(out)) return null
    val nums = parseNumberList(out)
    if (nums.size != 2) return null
    val re = nums[0] ?: return null
    val im = nums[1] ?: return null
    if (!re.isFinite() || !im.isFinite()) return null
    return re to im
}

fun approxText(expr: String, digits: Int): String? {
    val out = ComplexEval.raw("evalf(($expr), ${digits.coerceIn(1, 15)})")
    if (ComplexEval.failed(out)) return null
    if (out.contains("integrate(", ignoreCase = true)) return null
    return out
}

// ---------------------------------------------------------------- 围道

sealed class Contour {
    data class Circle(val z0: String, val r: String) : Contour()
    data class Segment(val a: String, val b: String) : Contour()
    data class Rectangle(val z0: String, val w: String, val h: String) : Contour()
    data class Custom(val zt: String, val a: String, val b: String) : Contour()
}

fun contourLabel(contour: Contour): String = when (contour) {
    is Contour.Circle -> "圆 |z-(${contour.z0})|=${contour.r}"
    is Contour.Segment -> "线段 ${contour.a} → ${contour.b}"
    is Contour.Rectangle -> "矩形 左下 ${contour.z0}，宽 ${contour.w}，高 ${contour.h}"
    is Contour.Custom -> "参数曲线 z(t)=${contour.zt}，t∈[${contour.a}, ${contour.b}]"
}

private data class ParamPiece(val zExpr: String, val dzExpr: String, val a: String, val b: String)

private fun paramPieces(contour: Contour): List<ParamPiece> = when (contour) {
    is Contour.Circle -> listOf(
        ParamPiece(
            zExpr = "(${contour.z0})+(${contour.r})*exp(i*t)",
            dzExpr = "i*(${contour.r})*exp(i*t)",
            a = "0",
            b = "2*pi",
        ),
    )
    is Contour.Segment -> listOf(
        ParamPiece(
            zExpr = "(${contour.a})+(((${contour.b})-(${contour.a})))*t",
            dzExpr = "((${contour.b})-(${contour.a}))",
            a = "0",
            b = "1",
        ),
    )
    is Contour.Rectangle -> {
        val c0 = "(${contour.z0})"
        val c1 = "(${contour.z0})+(${contour.w})"
        val c2 = "(${contour.z0})+(${contour.w})+i*(${contour.h})"
        val c3 = "(${contour.z0})+i*(${contour.h})"
        listOf(c0 to c1, c1 to c2, c2 to c3, c3 to c0).map { (p, q) ->
            ParamPiece(
                zExpr = "($p)+(($q)-($p))*t",
                dzExpr = "(($q)-($p))",
                a = "0",
                b = "1",
            )
        }
    }
    is Contour.Custom -> listOf(
        ParamPiece(
            zExpr = "(${contour.zt})",
            dzExpr = "diff((${contour.zt}), t)",
            a = "(${contour.a})",
            b = "(${contour.b})",
        ),
    )
}

private fun integrandExpr(f: String, piece: ParamPiece): String =
    "subst(($f), z, (${piece.zExpr}))*(${piece.dzExpr})"

// ---------------------------------------------------------------- 留数

fun residueExpr(f: String, point: String): String {
    val out = ComplexEval.raw("residue(($f), z, ($point))")
    if (ComplexEval.failed(out) || out.contains("residue(", ignoreCase = true)) {
        throw ComplexInputException("Giac 无法在 z0 = $point 处求留数：$out")
    }
    return out
}

private fun isFiniteText(raw: String): Boolean {
    val t = raw.trim()
    if (ComplexEval.failed(t)) return false
    val lower = t.lowercase()
    if (lower.contains("inf") || lower.contains("∞") || lower.contains("undef") ||
        lower.contains("nan") || lower.contains("limit(") || lower.contains("?")
    ) return false
    return true
}

private fun isZeroText(raw: String): Boolean {
    val t = raw.trim()
    if (t == "0") return true
    return Regex("^[+-]?0+(?:\\.0+)?$").matches(t)
}

/** 判断 z0 处的奇点类型（全部通过 Giac limit，不自行计算；阶数检测到 8 阶）。 */
fun singularityKind(f: String, point: String): String? {
    val lim = ComplexEval.raw("limit((($f)), z, ($point))")
    if (isFiniteText(lim)) return "可去奇点/解析点"
    for (k in 1..8) {
        val r = ComplexEval.raw("limit((z-($point))^$k*(($f)), z, ($point))")
        if (isFiniteText(r) && !isZeroText(r)) {
            return if (k == 1) "极点（1 阶，简单极点）" else "极点（$k 阶）"
        }
    }
    return "本性奇点（或 Giac 无法判定阶数）"
}

data class ResidueOutcome(
    val exact: String,
    val approx: String,
    val kind: String?,
)

fun computeResidue(fRaw: String, pointRaw: String, digits: Int): ResidueOutcome {
    val f = cleanComplexExpr(fRaw, "f(z)")
    val point = cleanComplexExpr(pointRaw, "点 z0")
    val exact = residueExpr(f, point)
    val approx = approxText(exact, digits) ?: exact
    val kind = singularityKind(f, point)
    return ResidueOutcome(exact, approx, kind)
}

// ---------------------------------------------------------------- 极点 / 零点

private fun parseComplexRootList(out: String): List<String>? {
    if (ComplexEval.failed(out)) return null
    val lower = out.lowercase()
    if (lower.contains("rootof") || lower.contains("root_of") || lower.contains("_root")) return null
    var t = out.trim()
    when {
        t.startsWith("list[") && t.endsWith("]") -> t = t.substring(5, t.length - 1)
        t.startsWith("[") && t.endsWith("]") -> t = t.substring(1, t.length - 1)
        t.startsWith("{") && t.endsWith("}") -> t = t.substring(1, t.length - 1)
    }
    if (t.isBlank()) return emptyList()
    val parts = splitTopLevel(t).map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.any { it.contains("z") || it.contains("rootof", true) || it.contains("integrate(") }) return null
    return parts
}

/**
 * 求复根。实测 host Giac 默认 `solve(z^2+1=0, z)` 只返回实根（输出空列表 `[]`），
 * 因此优先用复数求解 `cSolve`，不可用时退回 `cZeros` / `solve`。
 * 重复根去重（避免 `z^5=0` 之类在多极点求和时重复计留数）。
 */
fun solveComplexRoots(expr: String): List<String>? {
    val calls = listOf(
        "cSolve((($expr))=0, z)",
        "cSolve((($expr)), z)",
        "cZeros((($expr)), z)",
        "solve((($expr))=0, z)",
    )
    var anyParsed = false
    for (call in calls) {
        val out = ComplexEval.raw(call)
        val roots = parseComplexRootList(out) ?: continue
        anyParsed = true
        if (roots.isNotEmpty()) return roots.distinct()
    }
    return if (anyParsed) emptyList() else null
}

fun denominatorExpr(f: String): String? {
    val d = ComplexEval.raw("denom(($f))")
    if (ComplexEval.failed(d)) return null
    if (!Regex("\\bz\\b").containsMatchIn(d)) return null
    return d
}

/** 返回分母的零点（候选极点）；无法判定返回 null，无分母返回空列表。 */
fun findPoles(f: String): List<String>? {
    val d = denominatorExpr(f) ?: return emptyList()
    return solveComplexRoots(d)
}

fun findZeros(f: String): List<String> {
    val n = ComplexEval.raw("numer(($f))")
    if (ComplexEval.failed(n)) return emptyList()
    if (!Regex("\\bz\\b").containsMatchIn(n)) return emptyList()
    return solveComplexRoots(n) ?: emptyList()
}

fun isInsideCircle(point: String, center: String, radius: String, digits: Int): Boolean? {
    val out = ComplexEval.raw(
        "evalf(abs((($point))-(($center)))-abs((($radius))), ${precOf(digits)})",
    )
    if (ComplexEval.failed(out)) return null
    val v = parseNumberText(out) ?: return null
    return v < 0
}

// ---------------------------------------------------------------- 积分

data class IntegralOutcome(
    val exact: String?,
    val approx: String,
    val method: String,
)

private fun exactParametricIntegral(f: String, contour: Contour): String? {
    val pieces = paramPieces(contour)
    val expr = pieces.joinToString("+") {
        "integrate(${integrandExpr(f, it)}, t, (${it.a}), (${it.b}))"
    }
    val out = ComplexEval.raw(expr)
    if (ComplexEval.failed(out)) return null
    if (out.contains("integrate(", ignoreCase = true)) return null
    val lower = out.lowercase()
    if (lower.contains("undef") || lower.contains("infinity")) return null
    return out
}

private fun simpsonPiece(f: String, piece: ParamPiece, n: Int, prec: Int): String {
    val a = "(${piece.a})"
    val b = "(${piece.b})"
    val h = "(($b)-($a))/$n"
    val g = integrandExpr(f, piece)
    fun node(j: Int): String = "$a+($j)*($h)"
    // 逐节点在 Giac 内数值求值后再做 Simpson 加权：不用带符号 k 的 sum/subst，
    // 避免 Giac 把 64 个复指数项当符号和展开造成长时间不返回/内存膨胀。
    fun valueAt(j: Int): String = "evalf(subst(($g), t, ${node(j)}), $prec)"
    val parts = mutableListOf<String>()
    parts.add(valueAt(0))
    parts.add(valueAt(n))
    for (j in 1 until n step 2) parts.add("4*(${valueAt(j)})")
    for (j in 2 until n step 2) parts.add("2*(${valueAt(j)})")
    return "($h)/3*(${parts.joinToString("+")})"
}

/** 复积分数值兜底：Simpson 公式，被积函数与求和全部在 Giac 内求值。 */
fun numericIntegral(f: String, contour: Contour, digits: Int, n: Int = 64): String? {
    require(n >= 2 && n % 2 == 0) { "n 必须为正偶数" }
    val prec = (digits + 4).coerceIn(4, 15)
    val pieces = paramPieces(contour)
    val sum = pieces.joinToString("+") { simpsonPiece(f, it, n, prec) }
    val out = ComplexEval.raw("evalf(($sum), $prec)")
    if (ComplexEval.failed(out)) return null
    val lower = out.lowercase()
    if (lower.contains("sum(") || lower.contains("subst(") || lower.contains("integrate(")) return null
    return out
}

private fun residueTheoremCircle(f: String, circle: Contour.Circle, digits: Int): String? {
    val poles = findPoles(f) ?: return null
    if (poles.isEmpty()) return null
    val inside = mutableListOf<String>()
    for (p in poles) {
        val ok = isInsideCircle(p, circle.z0, circle.r, digits) ?: return null
        if (ok) inside.add(p)
    }
    val residues = mutableListOf<String>()
    for (p in inside) {
        val r = ComplexEval.raw("residue(($f), z, ($p))")
        if (ComplexEval.failed(r) || r.contains("residue(", ignoreCase = true)) return null
        residues.add(r)
    }
    val sumExpr = if (residues.isEmpty()) "0" else residues.joinToString("+") { "($it)" }
    val exact = ComplexEval.raw("2*pi*i*($sumExpr)")
    if (ComplexEval.failed(exact) || exact.contains("residue(", ignoreCase = true)) return null
    return exact
}

fun computeIntegral(fRaw: String, contour: Contour, digits: Int): IntegralOutcome {
    val f = cleanComplexExpr(fRaw, "f(z)")
    if (contour is Contour.Circle) {
        val exact = residueTheoremCircle(f, contour, digits)
        if (exact != null) {
            val approx = approxText(exact, digits) ?: numericIntegral(f, contour, digits)
            if (approx != null) {
                return IntegralOutcome(exact, approx, "留数定理（2πi·ΣRes）")
            }
        }
    }
    // 符号 integrate 对复值参数被积函数不可靠（实测可能长时间不返回），统一用 Giac 内 Simpson 数值求和。
    val num = numericIntegral(f, contour, digits)
    if (num != null) {
        return IntegralOutcome(null, num, "参数化积分（数值 Simpson 64 段）")
    }
    throw ComplexInputException("无法计算该复积分：Giac 未给出可用结果")
}

// ---------------------------------------------------------------- 绘图数据

data class PlotPoint(val x: Double, val y: Double)

data class ContourGeometry(val points: List<PlotPoint>, val closed: Boolean)

data class PlotBounds(val xMin: Double, val xMax: Double, val yMin: Double, val yMax: Double) {
    val span: Double get() = max(xMax - xMin, yMax - yMin)
}

data class SingularityInfo(
    val point: String,
    val re: Double,
    val im: Double,
    val kind: String,
    val isZero: Boolean,
)

data class PlotOutcome(
    val contour: ContourGeometry,
    val singularities: List<SingularityInfo>,
    val bounds: PlotBounds,
    val contourLabel: String,
)

private fun fmtNum(v: Double): String = String.format(Locale.US, "%.12g", v)

private fun linePoints(a: PlotPoint, b: PlotPoint, steps: Int, includeStart: Boolean): List<PlotPoint> {
    val out = mutableListOf<PlotPoint>()
    val start = if (includeStart) 0 else 1
    for (i in start..steps) {
        val t = i.toDouble() / steps
        out.add(PlotPoint(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
    }
    return out
}

fun contourGeometry(contour: Contour, digits: Int): ContourGeometry = when (contour) {
    is Contour.Circle -> {
        val c = coordinatesOf(contour.z0, digits)
            ?: throw ComplexInputException("圆心不是有效复数：${contour.z0}")
        val rPair = coordinatesOf(contour.r, digits)
            ?: throw ComplexInputException("半径不是有效数值：${contour.r}")
        val r = rPair.first
        if (r <= 0.0) throw ComplexInputException("半径 R 必须大于 0")
        val pts = (0..96).map { i ->
            val ang = 2.0 * PI * i / 96.0
            PlotPoint(c.first + r * cos(ang), c.second + r * sin(ang))
        }
        ContourGeometry(pts, true)
    }
    is Contour.Segment -> {
        val a = coordinatesOf(contour.a, digits)
            ?: throw ComplexInputException("起点不是有效复数：${contour.a}")
        val b = coordinatesOf(contour.b, digits)
            ?: throw ComplexInputException("终点不是有效复数：${contour.b}")
        ContourGeometry(
            linePoints(PlotPoint(a.first, a.second), PlotPoint(b.first, b.second), 40, true),
            false,
        )
    }
    is Contour.Rectangle -> {
        val z0 = coordinatesOf(contour.z0, digits)
            ?: throw ComplexInputException("左下角不是有效复数：${contour.z0}")
        val wPair = coordinatesOf(contour.w, digits)
            ?: throw ComplexInputException("宽不是有效数值：${contour.w}")
        val hPair = coordinatesOf(contour.h, digits)
            ?: throw ComplexInputException("高不是有效数值：${contour.h}")
        val w = wPair.first
        val h = hPair.first
        if (w == 0.0 || h == 0.0) throw ComplexInputException("矩形的宽和高不能为 0")
        val c0 = PlotPoint(z0.first, z0.second)
        val c1 = PlotPoint(z0.first + w, z0.second)
        val c2 = PlotPoint(z0.first + w, z0.second + h)
        val c3 = PlotPoint(z0.first, z0.second + h)
        val pts = mutableListOf<PlotPoint>()
        pts.addAll(linePoints(c0, c1, 24, true))
        pts.addAll(linePoints(c1, c2, 24, false))
        pts.addAll(linePoints(c2, c3, 24, false))
        pts.addAll(linePoints(c3, c0, 24, false))
        ContourGeometry(pts, true)
    }
    is Contour.Custom -> {
        val aPair = coordinatesOf(contour.a, digits)
            ?: throw ComplexInputException("起点 t=a 不是有效数值：${contour.a}")
        val bPair = coordinatesOf(contour.b, digits)
            ?: throw ComplexInputException("终点 t=b 不是有效数值：${contour.b}")
        val steps = 64
        val exprs = mutableListOf<String>()
        for (i in 0..steps) {
            val tv = aPair.first + (bPair.first - aPair.first) * i / steps
            val ts = fmtNum(tv)
            exprs.add("re(subst((${contour.zt}), t, ($ts)))")
            exprs.add("im(subst((${contour.zt}), t, ($ts)))")
        }
        val out = ComplexEval.raw("evalf([${exprs.joinToString(", ")}], ${precOf(digits)})")
        if (ComplexEval.failed(out)) {
            throw ComplexInputException("无法采样参数曲线 z(t)：$out")
        }
        val nums = parseNumberList(out)
        if (nums.size != (steps + 1) * 2 || nums.any { it == null }) {
            throw ComplexInputException("参数曲线采样结果无法解析")
        }
        val pts = (0..steps).map { i ->
            PlotPoint(nums[2 * i]!!, nums[2 * i + 1]!!)
        }
        ContourGeometry(pts, true)
    }
}

fun fitBounds(points: List<PlotPoint>, singularities: List<SingularityInfo>): PlotBounds {
    var minX = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    var minY = Double.POSITIVE_INFINITY
    var maxY = Double.NEGATIVE_INFINITY
    fun add(x: Double, y: Double) {
        if (!x.isFinite() || !y.isFinite()) return
        minX = minOf(minX, x)
        maxX = maxOf(maxX, x)
        minY = minOf(minY, y)
        maxY = maxOf(maxY, y)
    }
    add(0.0, 0.0)
    for (p in points) add(p.x, p.y)
    for (s in singularities) add(s.re, s.im)
    if (!minX.isFinite() || !minY.isFinite()) {
        return PlotBounds(-2.0, 2.0, -2.0, 2.0)
    }
    var cx = (minX + maxX) / 2.0
    var cy = (minY + maxY) / 2.0
    var span = max(maxX - minX, maxY - minY)
    if (!span.isFinite() || span < 2.0) span = 2.0
    span *= 1.24
    cx = if (cx.isFinite()) cx else 0.0
    cy = if (cy.isFinite()) cy else 0.0
    val half = span / 2.0
    return PlotBounds(cx - half, cx + half, cy - half, cy + half)
}

fun computePlot(fRaw: String, contour: Contour, digits: Int): PlotOutcome {
    val f = cleanComplexExpr(fRaw, "f(z)")
    val geometry = contourGeometry(contour, digits)
    val singularities = mutableListOf<SingularityInfo>()
    val polePoints = findPoles(f)
    val poleCoords = mutableSetOf<Pair<Long, Long>>()
    if (polePoints != null) {
        for (p in polePoints.take(12)) {
            val c = coordinatesOf(p, digits) ?: continue
            val kind = singularityKind(f, p) ?: "极点"
            poleCoords.add(Math.round(c.first * 1e6) to Math.round(c.second * 1e6))
            singularities.add(SingularityInfo(p, c.first, c.second, kind, false))
        }
    }
    for (z in findZeros(f).take(12)) {
        val c = coordinatesOf(z, digits) ?: continue
        val key = Math.round(c.first * 1e6) to Math.round(c.second * 1e6)
        if (key in poleCoords) continue
        singularities.add(SingularityInfo(z, c.first, c.second, "零点", true))
    }
    val bounds = fitBounds(geometry.points, singularities)
    return PlotOutcome(geometry, singularities, bounds, contourLabel(contour))
}
