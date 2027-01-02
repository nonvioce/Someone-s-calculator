package com.nonvioce.cal.complexplugin

import com.nonvioce.cal.plugin.PluginHost
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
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

    /** 宿主求值超时/报错/未定义都以文本返回；这些文本绝不能被当成数值结果。 */
    fun failed(out: String): Boolean {
        val t = out.trim()
        if (t.isEmpty()) return true
        val lower = t.lowercase()
        if (lower.startsWith("error") || lower.contains("error:")) return true
        if (lower.contains("exception") || lower.contains("timeout") || lower.contains("超时") ||
            lower.contains("内核忙") || lower.contains("stuck")
        ) return true
        return lower == "undef" || lower == "nan" || lower == "undefined"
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
    // 先处理 πi -> pi*i（否则 2πi 会变成 2pii，后续数字/pi 规则都匹配不到）。
    s = Regex("pi\\s*i(?![A-Za-z])").replace(s) { "pi*i" }
    s = Regex("(\\d)\\s*pi(?![A-Za-z])").replace(s) { "${it.groupValues[1]}*pi" }
    s = Regex("(\\d)\\s*i(?![A-Za-z])").replace(s) { "${it.groupValues[1]}*i" }
    return s
}

fun cleanComplexExpr(raw: String, label: String): String {
    val t = normalizeComplexInput(raw)
    if (t.isEmpty()) throw ComplexInputException("请填写$label")
    if (t.length > 600) throw ComplexInputException("$label 过长（最多 600 字符）")
    for (bad in listOf('\n', '\r', ';', ':', '=', '<', '>', '"', '\'', '\\', '$', '@', '`', '?')) {
        if (t.contains(bad)) throw ComplexInputException("$label 含有不支持的字符：$bad")
    }
    if (t.contains("!=") || t.contains("==")) {
        throw ComplexInputException("$label 含有不支持的字符")
    }
    return t
}

private val ALLOWED_FUNCTIONS = setOf(
    "sin", "cos", "tan", "cot", "sec", "csc",
    "asin", "acos", "atan", "atan2", "sinh", "cosh", "tanh",
    "asinh", "acosh", "atanh", "coth", "sech", "csch",
    "exp", "log", "ln", "log10", "sqrt", "root", "pow",
    "abs", "arg", "conj", "re", "im", "Re", "Im", "sign", "sgn",
    "floor", "ceil", "round", "trunc", "factorial", "gamma", "erf",
    "min", "max", "mod",
)

private fun validateIdentifiers(expr: String, allowedVars: Set<String>, label: String) {
    var i = 0
    while (i < expr.length) {
        val c = expr[i]
        if (Character.isLetter(c) || c == '_') {
            // 科学计数法 1e-3 / 2E+5 中的 e 不是变量。
            if ((c == 'e' || c == 'E') && i > 0 && Character.isDigit(expr[i - 1])) {
                var j = i + 1
                if (j < expr.length && (expr[j] == '+' || expr[j] == '-')) j++
                if (j < expr.length && Character.isDigit(expr[j])) {
                    i = j
                    while (i < expr.length && Character.isDigit(expr[i])) i++
                    continue
                }
            }
            val start = i
            i++
            while (i < expr.length && (Character.isLetterOrDigit(expr[i]) || expr[i] == '_')) i++
            val ident = expr.substring(start, i)
            var j = i
            while (j < expr.length && Character.isWhitespace(expr[j])) j++
            val isCall = j < expr.length && expr[j] == '('
            if (isCall) {
                if (allowedVars.contains(ident)) {
                    throw ComplexInputException("$label 中变量 $ident 不能当作函数调用")
                }
                if (!ALLOWED_FUNCTIONS.contains(ident)) {
                    throw ComplexInputException("$label 含不支持的函数或符号：$ident")
                }
            } else if (!allowedVars.contains(ident) && ident != "pi" && ident != "i") {
                val allowedText = (allowedVars.toList() + listOf("i", "pi")).joinToString("、")
                throw ComplexInputException("$label 含不支持的变量或符号：$ident（只允许 $allowedText）")
            }
        } else {
            i++
        }
    }
}

/** f(z) 输入：只允许变量 z、虚数单位 i、常数 pi 与白名单数学函数。 */
fun cleanFunctionExpr(raw: String, label: String): String {
    val t = cleanComplexExpr(raw, label)
    validateIdentifiers(t, setOf("z"), label)
    return t
}

/** 复数点 / 数值常量输入：不允许出现 z、t 等自由变量。 */
fun cleanComplexNumberExpr(raw: String, label: String): String {
    val t = cleanComplexExpr(raw, label)
    validateIdentifiers(t, emptySet(), label)
    return t
}

/** 参数曲线 z(t)：只允许变量 t、i、pi 与白名单函数，且必须真正含参数 t。 */
fun cleanParamExpr(raw: String, label: String): String {
    val t = cleanComplexExpr(raw, label)
    validateIdentifiers(t, setOf("t"), label)
    if (!Regex("\\bt\\b").containsMatchIn(t)) {
        throw ComplexInputException("$label 需要含参数 t（如 exp(i*t)）")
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

private fun stripListWrapper(raw: String): String? {
    val t = raw.trim()
    if (t.startsWith("list[")) {
        if (!t.endsWith("]")) return null
        return t.substring(5, t.length - 1).trim()
    }
    if (t.startsWith("[")) {
        if (!t.endsWith("]")) return null
        return t.substring(1, t.length - 1).trim()
    }
    if (t.startsWith("{")) {
        if (!t.endsWith("}")) return null
        return t.substring(1, t.length - 1).trim()
    }
    return t
}

fun parseNumberText(raw: String): Double? {
    val t = raw.trim().trim('(', ')').trim()
    if (t.isEmpty()) return null
    t.toDoubleOrNull()?.let { return it }
    val lower = t.lowercase()
    if (lower.contains("inf") || lower.contains("undef") || lower.contains("nan") ||
        lower.contains("error") || lower.contains("timeout") || lower.contains("超时")
    ) return null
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
    val t = stripListWrapper(raw) ?: return emptyList()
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

private fun looksUnevaluated(expr: String): Boolean {
    val lower = expr.lowercase()
    return lower.contains("integrate(") || lower.contains("subst(") || lower.contains("sum(") ||
        lower.contains("limit(") || lower.contains("residue(") || lower.contains("solve(") ||
        lower.contains("rootof") || expr.contains("?") || expr.contains("∞")
}

fun approxText(expr: String, digits: Int): String? {
    val out = ComplexEval.raw("evalf(($expr), ${digits.coerceIn(1, 15)})")
    if (ComplexEval.failed(out)) return null
    if (looksUnevaluated(out)) return null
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

private fun realValue(raw: String, label: String, digits: Int, positive: Boolean = false): Double {
    val c = coordinatesOf(raw, digits) ?: throw ComplexInputException("$label 不是有效实数：$raw")
    val imagTol = 1e-9 * max(1.0, abs(c.first))
    if (abs(c.second) > imagTol) throw ComplexInputException("$label 必须是实数：$raw")
    val v = c.first
    if (!v.isFinite()) throw ComplexInputException("$label 超出数值范围")
    if (abs(v) > 1e150) throw ComplexInputException("$label 过大，超出可计算范围")
    if (positive && v <= 0.0) throw ComplexInputException("$label 必须大于 0")
    return v
}

private fun validateContour(contour: Contour, digits: Int) {
    when (contour) {
        is Contour.Circle -> {
            val c = coordinatesOf(contour.z0, digits)
                ?: throw ComplexInputException("圆心不是有效复数：${contour.z0}")
            if (!c.first.isFinite() || !c.second.isFinite()) {
                throw ComplexInputException("圆心坐标超出数值范围")
            }
            if (abs(c.first) > 1e150 || abs(c.second) > 1e150) {
                throw ComplexInputException("圆心坐标过大，超出可计算范围")
            }
            realValue(contour.r, "半径 R", digits, positive = true)
        }
        is Contour.Segment -> {
            val a = coordinatesOf(contour.a, digits)
                ?: throw ComplexInputException("起点不是有效复数：${contour.a}")
            val b = coordinatesOf(contour.b, digits)
                ?: throw ComplexInputException("终点不是有效复数：${contour.b}")
            if (!a.first.isFinite() || !a.second.isFinite() || !b.first.isFinite() || !b.second.isFinite()) {
                throw ComplexInputException("线段端点坐标超出数值范围")
            }
            if (hypot(a.first - b.first, a.second - b.second) < 1e-12) {
                throw ComplexInputException("线段的起点和终点不能相同")
            }
        }
        is Contour.Rectangle -> {
            val z0 = coordinatesOf(contour.z0, digits)
                ?: throw ComplexInputException("左下角不是有效复数：${contour.z0}")
            if (!z0.first.isFinite() || !z0.second.isFinite()) {
                throw ComplexInputException("矩形左下角坐标超出数值范围")
            }
            val w = realValue(contour.w, "宽 w", digits, positive = true)
            val h = realValue(contour.h, "高 h", digits, positive = true)
            if (abs(z0.first) > 1e150 || abs(z0.second) > 1e150 || w > 1e150 || h > 1e150) {
                throw ComplexInputException("矩形尺寸过大，超出可计算范围")
            }
        }
        is Contour.Custom -> {
            cleanParamExpr(contour.zt, "参数方程 z(t)")
            val a = realValue(contour.a, "t 的起点 a", digits)
            val b = realValue(contour.b, "t 的终点 b", digits)
            if (abs(a - b) < 1e-12) {
                throw ComplexInputException("参数区间 [a,b] 不能为空（a 与 b 相同）")
            }
        }
    }
}

// ---------------------------------------------------------------- 留数

fun residueExpr(f: String, point: String): String {
    val out = ComplexEval.raw("residue(($f), z, ($point))")
    if (ComplexEval.failed(out) || looksUnevaluated(out)) {
        throw ComplexInputException("Giac 无法在 z0 = $point 处求留数：$out")
    }
    return out
}

private fun isFiniteText(raw: String): Boolean {
    val t = raw.trim()
    if (ComplexEval.failed(t)) return false
    val lower = t.lowercase()
    if (lower.contains("inf") || lower.contains("∞") || lower.contains("undef") ||
        lower.contains("nan") || looksUnevaluated(t)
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
    val f = cleanFunctionExpr(fRaw, "f(z)")
    val point = cleanComplexNumberExpr(pointRaw, "点 z0")
    val exact = residueExpr(f, point)
    val approx = approxText(exact, digits) ?: exact
    val kind = singularityKind(f, point)
    return ResidueOutcome(exact, approx, kind)
}

// ---------------------------------------------------------------- 极点 / 零点 / 超越函数

private fun isNumericComplexExpr(expr: String): Boolean {
    if (expr.isBlank() || expr.contains('=') || expr.contains(';')) return false
    return try {
        validateIdentifiers(expr, emptySet(), "")
        true
    } catch (_: ComplexInputException) {
        false
    }
}

private fun parseComplexRootList(out: String): List<String>? {
    if (ComplexEval.failed(out)) return null
    val lower = out.lowercase()
    if (lower.contains("rootof") || lower.contains("root_of") || lower.contains("_root")) return null
    if (out.contains("?")) return null
    val t = stripListWrapper(out) ?: return null
    if (t.isBlank()) return emptyList()
    val parts = splitTopLevel(t).map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.any { !isNumericComplexExpr(it) || looksUnevaluated(it) }) return null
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

private val TRANSCENDENTAL_RE = Regex(
    "(?i)\\b(sin|cos|tan|cot|sec|csc|asin|acos|atan|atan2|sinh|cosh|tanh|asinh|acosh|atanh|" +
        "coth|sech|csch|exp|log|ln|log10|sqrt|root|pow)\\s*\\(",
)
private val NON_ENTIRE_TRANSCENDENTAL_RE = Regex(
    "(?i)\\b(tan|tanh|cot|sec|csc|asin|acos|atan|atan2|asinh|acosh|atanh|coth|sech|csch|" +
        "log|ln|log10|sqrt|root|pow)\\s*\\(",
)

private fun transcendentalNames(expr: String): List<String> =
    TRANSCENDENTAL_RE.findAll(expr).map { it.groupValues[1].lowercase() }.distinct().toList()

/** 简单词法改写：tan(X) -> sin(X)/cos(X) 等，让 denom 能暴露 cos(X)/sin(X) 因子。 */
internal fun rewriteTrigReciprocals(expr: String): String {
    val sb = StringBuilder()
    var i = 0
    while (i < expr.length) {
        val c = expr[i]
        if (Character.isLetter(c) || c == '_') {
            val start = i
            i++
            while (i < expr.length && (Character.isLetterOrDigit(expr[i]) || expr[i] == '_')) i++
            val name = expr.substring(start, i)
            var j = i
            while (j < expr.length && Character.isWhitespace(expr[j])) j++
            if ((name == "tan" || name == "cot" || name == "sec" || name == "csc") &&
                j < expr.length && expr[j] == '('
            ) {
                var depth = 0
                var k = j
                while (k < expr.length) {
                    if (expr[k] == '(') depth++
                    if (expr[k] == ')') {
                        depth--
                        if (depth == 0) break
                    }
                    k++
                }
                if (k < expr.length) {
                    val inner = rewriteTrigReciprocals(expr.substring(j + 1, k))
                    val repl = when (name) {
                        "tan" -> "((sin($inner))/(cos($inner)))"
                        "cot" -> "((cos($inner))/(sin($inner)))"
                        "sec" -> "(1/(cos($inner)))"
                        else -> "(1/(sin($inner)))"
                    }
                    sb.append(repl)
                    i = k + 1
                    continue
                }
            }
            sb.append(name)
        } else {
            sb.append(c)
            i++
        }
    }
    return sb.toString()
}

/** 提取超越函数调用的参数文本，用于发现 exp(1/z) / sin(1/z) 这类复合奇点。 */
private fun transcendentalArgs(expr: String): List<String> {
    val out = mutableListOf<String>()
    val first = TRANSCENDENTAL_RE.findAll(expr).map { it.range.first }.toList()
    for (start in first) {
        val open = expr.indexOf('(', start)
        if (open < 0) continue
        var depth = 0
        var k = open
        while (k < expr.length) {
            if (expr[k] == '(') depth++
            if (expr[k] == ')') {
                depth--
                if (depth == 0) break
            }
            k++
        }
        if (k < expr.length) out.add(expr.substring(open + 1, k))
    }
    return out
}

private fun transcArgCanBeSingular(arg: String): Boolean =
    Regex("/\\s*\\(?[^(),]*z").containsMatchIn(arg) ||
        Regex("\\^\\s*\\(?\\s*-").containsMatchIn(arg)

private fun hasSingularTranscendentalArg(expr: String): Boolean =
    transcendentalArgs(expr).any { transcArgCanBeSingular(it) }

data class PoleScan(
    val poles: List<String>,
    val complete: Boolean,
    val note: String?,
)

private fun stripOuterParens(raw: String): String {
    var t = raw.trim()
    while (t.startsWith("(") && t.endsWith(")") && t.length > 2) {
        t = t.substring(1, t.length - 1).trim()
    }
    return t
}

private fun denomRaw(expr: String): String? {
    val d = ComplexEval.raw("denom(($expr))")
    if (ComplexEval.failed(d)) return null
    return d.trim()
}

fun denominatorExpr(f: String): String? {
    val d = (denomRaw(rewriteTrigReciprocals(f)) ?: return null)
    if (ComplexEval.failed(d)) return null
    if (!Regex("\\bz\\b").containsMatchIn(d)) return null
    return d
}

/**
 * 极点扫描：返回候选极点 + 结果是否“完整可信”。
 * 只有分母为不含超越函数的 z 有理/多项式表达式时才标记 complete；
 * 超越函数（tan / exp(1/z) / log 等）既不静默当成“无极点”，也不硬猜有限列表。
 */
fun scanPoles(f: String): PoleScan {
    val r = rewriteTrigReciprocals(f)
    var d = denomRaw(r)
        ?: return PoleScan(emptyList(), false, "Giac denom 求值失败，极点检测不完整")
    var dNames = transcendentalNames(d)
    val hadRecipTrig = Regex("(?i)\\b(tan|cot|sec|csc)\\s*\\(").containsMatchIn(f)
    val needsAltDenom = hadRecipTrig &&
        (dNames.isEmpty() || dNames.any { it == "tan" || it == "cot" || it == "sec" || it == "csc" })
    if (needsAltDenom) {
        // 若 Giac 把 sin/cos 化简回 tan 导致 denom 丢失 cos 因子，用 tan2sincos 再取一次分母。
        val alt = denomRaw("tan2sincos(($f))")
        if (alt != null) {
            val altNames = transcendentalNames(alt)
            if (altNames.isNotEmpty() &&
                altNames.none { it == "tan" || it == "cot" || it == "sec" || it == "csc" }
            ) {
                d = alt
                dNames = altNames
            }
        }
    }
    if (dNames.isNotEmpty()) {
        val hint = if (hadRecipTrig) "（如 tan(z) 奇点在 cos(z)=0，可能有无穷多个）" else ""
        // 实测 host Giac：cSolve(cos(z)=0,z) 约 83ms 返回 list[-1/2*pi,1/2*pi]（有限主值候选）；
        // 只对纯 cos(z)/sin(z) 分母尝试，其余超越分母不冒险调用求解器。
        val core = stripOuterParens(d)
        val roots = if (core == "cos(z)" || core == "sin(z)") solveComplexRoots(d) else null
        val note = if (!roots.isNullOrEmpty()) {
            "分母含超越函数 ${dNames.joinToString("、")}$hint，仅列出 Giac 求得的有限候选极点（可能漏检/有无穷多个），未使用留数定理"
        } else {
            "分母含超越函数 ${dNames.joinToString("、")}$hint，极点可能漏检或有无穷多个，未使用留数定理"
        }
        return PoleScan(roots ?: emptyList(), false, note)
    }
    if (hadRecipTrig) {
        // 即使 Giac 把 sin(z)/cos(z) 化简回 tan(z) 导致 denom 丢失 cos 因子，也必须判定不完整。
        return PoleScan(
            emptyList(),
            false,
            "函数含 tan/cot/sec/csc（如 tan(z) 奇点在 cos(z)=0，可能有无穷多个），极点可能漏检，未使用留数定理",
        )
    }
    val hasZInDenom = Regex("\\bz\\b").containsMatchIn(d)
    if (!hasZInDenom) {
        if (hasNonEntire(r) || hasSingularTranscendentalArg(r)) {
            return PoleScan(emptyList(), false, "函数含特殊/复合超越项，奇点可能漏检")
        }
        // 分母为常数且分子为整函数（exp/sin 等）或初等多项式：没有极点。
        return PoleScan(emptyList(), true, null)
    }
    if (hasNonEntire(r) || hasSingularTranscendentalArg(r)) {
        return PoleScan(emptyList(), false, "函数含超越/特殊函数，极点可能漏检")
    }
    val roots = solveComplexRoots(d)
        ?: return PoleScan(emptyList(), false, "无法求解分母零点（$d），极点检测不完整")
    return PoleScan(roots, true, null)
}

private fun hasNonEntire(expr: String): Boolean = NON_ENTIRE_TRANSCENDENTAL_RE.containsMatchIn(expr)

fun findPoles(f: String): List<String>? {
    val scan = scanPoles(f)
    return if (scan.complete) scan.poles else null
}

data class ZeroScan(
    val zeros: List<String>,
    val complete: Boolean,
    val note: String?,
)

fun scanZeros(f: String): ZeroScan {
    val r = rewriteTrigReciprocals(f)
    val n = ComplexEval.raw("numer(($r))")
    if (ComplexEval.failed(n)) return ZeroScan(emptyList(), false, "Giac numer 求值失败，零点检测不完整")
    val nt = n.trim()
    if (!Regex("\\bz\\b").containsMatchIn(nt)) {
        if (hasNonEntire(r) || hasSingularTranscendentalArg(r)) {
            return ZeroScan(emptyList(), false, "函数含超越/特殊项，零点可能漏检")
        }
        return ZeroScan(emptyList(), true, null)
    }
    if (transcendentalNames(nt).isNotEmpty() || hasNonEntire(r)) {
        return ZeroScan(emptyList(), false, "分子含超越函数，零点可能漏检或有无穷多个")
    }
    val roots = solveComplexRoots(nt)
        ?: return ZeroScan(emptyList(), false, "无法求解分子零点（$nt），零点检测不完整")
    return ZeroScan(roots, true, null)
}

fun findZeros(f: String): List<String> = scanZeros(f).zeros

private fun circleRelation(point: String, center: String, radius: String, digits: Int): Int? {
    val out = ComplexEval.raw(
        "evalf(abs((($point))-(($center)))/abs((($radius))), ${precOf(digits)})",
    )
    if (ComplexEval.failed(out)) return null
    val v = parseNumberText(out) ?: return null
    if (!v.isFinite()) return null
    val eps = max(1e-7, Math.pow(10.0, -(digits + 2).toDouble()))
    return when {
        abs(v - 1.0) <= eps -> 0
        v < 1.0 -> -1
        else -> 1
    }
}

fun isInsideCircle(point: String, center: String, radius: String, digits: Int): Boolean? {
    val rel = circleRelation(point, center, radius, digits) ?: return null
    return rel < 0
}

// ---------------------------------------------------------------- 积分

data class IntegralOutcome(
    val exact: String?,
    val approx: String,
    val method: String,
    val errorEstimate: String? = null,
    val note: String? = null,
)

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

/** 复积分数值兜底：固定 n 段复合 Simpson，被积函数与求和全部在 Giac 内求值。 */
fun numericIntegral(f: String, contour: Contour, digits: Int, n: Int = 64): String? {
    require(n >= 2 && n % 2 == 0) { "n 必须为正偶数" }
    val prec = (digits + 4).coerceIn(4, 15)
    val pieces = paramPieces(contour)
    val sum = pieces.joinToString("+") { simpsonPiece(f, it, n, prec) }
    val out = ComplexEval.raw("evalf(($sum), $prec)")
    if (ComplexEval.failed(out)) return null
    if (looksUnevaluated(out)) return null
    return out
}

data class NumericIntegralResult(
    val value: String,
    val segments: Int,
    val errorEstimate: String?,
    val converged: Boolean,
)

/**
 * 自适应 Simpson：64 → 128 → 256 段逐步加密，用相邻两次结果之差 |S(2n)-S(n)|
 * 作为误差估计（Giac 求值），收敛即停；到上限仍未收敛时返回最细结果并标记 converged=false。
 */
fun adaptiveNumericIntegral(
    f: String,
    contour: Contour,
    digits: Int,
    maxSegments: Int = 256,
): NumericIntegralResult? {
    var n = 64
    var prev = numericIntegral(f, contour, digits, n) ?: return null
    val prec = precOf(digits)
    val tol = Math.pow(10.0, -digits.coerceIn(2, 12).toDouble())
    var lastErr: String? = null
    var converged = false
    while (n < maxSegments) {
        val nextN = n * 2
        val next = numericIntegral(f, contour, digits, nextN) ?: break
        val errOut = ComplexEval.raw("evalf(abs(($next)-($prev)), $prec)")
        val errVal = if (!ComplexEval.failed(errOut) && !looksUnevaluated(errOut)) {
            parseNumberText(errOut)
        } else null
        if (errVal != null && errVal.isFinite() && errVal >= 0.0) {
            lastErr = errOut
            prev = next
            n = nextN
            if (errVal <= tol) {
                converged = true
                break
            }
        } else {
            prev = next
            n = nextN
        }
    }
    return NumericIntegralResult(prev, n, lastErr, converged)
}

private fun residueTheoremCircle(
    f: String,
    poles: List<String>,
    circle: Contour.Circle,
    digits: Int,
): String? {
    val inside = mutableListOf<String>()
    for (p in poles) {
        val rel = circleRelation(p, circle.z0, circle.r, digits) ?: return null
        when (rel) {
            -1 -> inside.add(p)
            0 -> throw ComplexInputException(
                "极点 $p 位于围道 ${contourLabel(circle)} 上：留数定理不适用（积分发散或需绕开该点）",
            )
        }
    }
    val residues = mutableListOf<String>()
    for (p in inside) {
        val r = ComplexEval.raw("residue(($f), z, ($p))")
        if (ComplexEval.failed(r) || looksUnevaluated(r)) return null
        residues.add(r)
    }
    val sumExpr = if (residues.isEmpty()) "0" else residues.joinToString("+") { "($it)" }
    val exact = ComplexEval.raw("2*pi*i*($sumExpr)")
    if (ComplexEval.failed(exact) || looksUnevaluated(exact)) return null
    return exact
}

private fun pointOnSegment(
    px: Double,
    py: Double,
    ax: Double,
    ay: Double,
    bx: Double,
    by: Double,
): Boolean {
    val dx = bx - ax
    val dy = by - ay
    val len2 = dx * dx + dy * dy
    val eps = 1e-7 * max(1.0, hypot(dx, dy))
    if (len2 == 0.0) return hypot(px - ax, py - ay) <= eps
    val t = ((px - ax) * dx + (py - ay) * dy) / len2
    if (t < -1e-9 || t > 1.0 + 1e-9) return false
    return hypot(px - (ax + t * dx), py - (ay + t * dy)) <= eps
}

/** 线段 / 矩形围道若经过已知极点，数值积分同样发散，提前拒绝。 */
private fun rejectPolesOnPolylineContour(f: String, contour: Contour, digits: Int) {
    if (contour !is Contour.Segment && contour !is Contour.Rectangle) return
    val scan = scanPoles(f)
    if (!scan.complete || scan.poles.isEmpty()) return
    val edges: List<Pair<Pair<Double, Double>, Pair<Double, Double>>> = when (contour) {
        is Contour.Segment -> {
            val a = coordinatesOf(contour.a, digits) ?: return
            val b = coordinatesOf(contour.b, digits) ?: return
            listOf((a.first to a.second) to (b.first to b.second))
        }
        is Contour.Rectangle -> {
            val z0 = coordinatesOf(contour.z0, digits) ?: return
            val w = coordinatesOf(contour.w, digits)?.first ?: return
            val h = coordinatesOf(contour.h, digits)?.first ?: return
            val x0 = z0.first
            val y0 = z0.second
            listOf(
                (x0 to y0) to (x0 + w to y0),
                (x0 + w to y0) to (x0 + w to y0 + h),
                (x0 + w to y0 + h) to (x0 to y0 + h),
                (x0 to y0 + h) to (x0 to y0),
            )
        }
        else -> return
    }
    for (p in scan.poles) {
        val c = coordinatesOf(p, digits) ?: continue
        for ((a, b) in edges) {
            if (pointOnSegment(c.first, c.second, a.first, a.second, b.first, b.second)) {
                throw ComplexInputException(
                    "极点 $p 位于围道 ${contourLabel(contour)} 上：积分发散或需绕开该点",
                )
            }
        }
    }
}

private fun numericMethodText(n: NumericIntegralResult): String {
    val flag = if (n.converged) "" else "，未达到目标误差"
    return "参数化积分（数值自适应 Simpson ${n.segments} 段$flag）"
}

fun computeIntegral(fRaw: String, contour: Contour, digits: Int): IntegralOutcome {
    val f = cleanFunctionExpr(fRaw, "f(z)")
    validateContour(contour, digits)
    rejectPolesOnPolylineContour(f, contour, digits)
    val notes = mutableListOf<String>()
    if (contour is Contour.Circle) {
        val scan = scanPoles(f)
        if (scan.complete) {
            val exact = residueTheoremCircle(f, scan.poles, contour, digits)
            if (exact != null) {
                val approx = approxText(exact, digits)
                    ?: adaptiveNumericIntegral(f, contour, digits)?.value
                if (approx != null) {
                    return IntegralOutcome(exact, approx, "留数定理（2πi·ΣRes）")
                }
                notes.add("留数定理精确值无法近似，已改用数值积分")
            } else if (scan.poles.isNotEmpty()) {
                notes.add("留数定理求值失败，已回退数值积分")
            }
        } else {
            notes.add(scan.note ?: "超越函数奇点可能漏检，未使用留数定理，已改用数值积分")
        }
    }
    val num = adaptiveNumericIntegral(f, contour, digits)
        ?: throw ComplexInputException("无法计算该复积分：Giac 未给出可用结果")
    if (!num.converged) {
        notes.add("数值积分在最多 ${num.segments} 段内未达到目标误差，结果可能精度不足")
    }
    return IntegralOutcome(
        exact = null,
        approx = num.value,
        method = numericMethodText(num),
        errorEstimate = num.errorEstimate,
        note = notes.joinToString("；").takeIf { it.isNotBlank() },
    )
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
    val notes: List<String> = emptyList(),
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

private fun ensureFinitePoints(points: List<PlotPoint>, label: String) {
    if (points.any { !it.x.isFinite() || !it.y.isFinite() }) {
        throw ComplexInputException("$label 的坐标超出可绘制范围")
    }
}

fun contourGeometry(contour: Contour, digits: Int): ContourGeometry {
    validateContour(contour, digits)
    return when (contour) {
        is Contour.Circle -> {
            val c = coordinatesOf(contour.z0, digits)
                ?: throw ComplexInputException("圆心不是有效复数：${contour.z0}")
            val r = coordinatesOf(contour.r, digits)?.first
                ?: throw ComplexInputException("半径不是有效数值：${contour.r}")
            if (!r.isFinite() || r <= 0.0) throw ComplexInputException("半径 R 必须大于 0")
            val pts = (0..96).map { i ->
                val ang = 2.0 * PI * i / 96.0
                PlotPoint(c.first + r * cos(ang), c.second + r * sin(ang))
            }
            ensureFinitePoints(pts, "圆围道")
            ContourGeometry(pts, true)
        }
        is Contour.Segment -> {
            val a = coordinatesOf(contour.a, digits)
                ?: throw ComplexInputException("起点不是有效复数：${contour.a}")
            val b = coordinatesOf(contour.b, digits)
                ?: throw ComplexInputException("终点不是有效复数：${contour.b}")
            val pts = linePoints(PlotPoint(a.first, a.second), PlotPoint(b.first, b.second), 40, true)
            ensureFinitePoints(pts, "线段围道")
            ContourGeometry(pts, false)
        }
        is Contour.Rectangle -> {
            val z0 = coordinatesOf(contour.z0, digits)
                ?: throw ComplexInputException("左下角不是有效复数：${contour.z0}")
            val w = coordinatesOf(contour.w, digits)?.first
                ?: throw ComplexInputException("宽不是有效数值：${contour.w}")
            val h = coordinatesOf(contour.h, digits)?.first
                ?: throw ComplexInputException("高不是有效数值：${contour.h}")
            if (!w.isFinite() || !h.isFinite() || w <= 0.0 || h <= 0.0) {
                throw ComplexInputException("矩形的宽和高必须大于 0")
            }
            val c0 = PlotPoint(z0.first, z0.second)
            val c1 = PlotPoint(z0.first + w, z0.second)
            val c2 = PlotPoint(z0.first + w, z0.second + h)
            val c3 = PlotPoint(z0.first, z0.second + h)
            val pts = mutableListOf<PlotPoint>()
            pts.addAll(linePoints(c0, c1, 24, true))
            pts.addAll(linePoints(c1, c2, 24, false))
            pts.addAll(linePoints(c2, c3, 24, false))
            pts.addAll(linePoints(c3, c0, 24, false))
            ensureFinitePoints(pts, "矩形围道")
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
            if (nums.size != (steps + 1) * 2 || nums.any { it == null || !it.isFinite() }) {
                throw ComplexInputException("参数曲线采样结果无法解析或超出数值范围")
            }
            val pts = (0..steps).map { i ->
                PlotPoint(nums[2 * i]!!, nums[2 * i + 1]!!)
            }
            var minX = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for (p in pts) {
                minX = minOf(minX, p.x)
                maxX = maxOf(maxX, p.x)
                minY = minOf(minY, p.y)
                maxY = maxOf(maxY, p.y)
            }
            val extent = max(maxX - minX, maxY - minY).coerceAtLeast(1e-12)
            val gap = hypot(pts.first().x - pts.last().x, pts.first().y - pts.last().y)
            val closed = gap <= 1e-6 * max(1.0, extent)
            ContourGeometry(pts, closed)
        }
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
    for (p in points) add(p.x, p.y)
    if (!minX.isFinite()) {
        for (s in singularities) add(s.re, s.im)
    }
    if (!minX.isFinite()) {
        return PlotBounds(-2.0, 2.0, -2.0, 2.0)
    }
    val baseSpan = max(maxX - minX, maxY - minY).coerceAtLeast(2.0)
    val boxXMin = minX
    val boxXMax = maxX
    val boxYMin = minY
    val boxYMax = maxY
    fun near(x: Double, y: Double): Boolean {
        if (!x.isFinite() || !y.isFinite()) return false
        val dx = max(0.0, max(boxXMin - x, x - boxXMax))
        val dy = max(0.0, max(boxYMin - y, y - boxYMax))
        return hypot(dx, dy) <= 3.0 * baseSpan
    }
    // 近处包含原点与奇点；极远的奇点不把围道压成不可见的小点（页面仍会列出并提示）。
    if (near(0.0, 0.0)) add(0.0, 0.0)
    for (s in singularities) {
        if (near(s.re, s.im)) add(s.re, s.im)
    }
    if (!minX.isFinite() || !minY.isFinite()) {
        return PlotBounds(-2.0, 2.0, -2.0, 2.0)
    }
    var span = max(maxX - minX, maxY - minY)
    if (!span.isFinite()) span = 2.0
    if (span < 2.0) span = 2.0
    span *= 1.24
    if (!span.isFinite()) span = 2.0
    var cx = (minX + maxX) / 2.0
    var cy = (minY + maxY) / 2.0
    cx = if (cx.isFinite()) cx else 0.0
    cy = if (cy.isFinite()) cy else 0.0
    val half = span / 2.0
    return PlotBounds(cx - half, cx + half, cy - half, cy + half)
}

fun computePlot(fRaw: String, contour: Contour, digits: Int): PlotOutcome {
    val f = cleanFunctionExpr(fRaw, "f(z)")
    val geometry = contourGeometry(contour, digits)
    val singularities = mutableListOf<SingularityInfo>()
    val notes = mutableListOf<String>()
    val poleScan = scanPoles(f)
    val poleKeys = mutableSetOf<Pair<Long, Long>>()
    for (p in poleScan.poles.take(12)) {
        val c = coordinatesOf(p, digits) ?: continue
        val kind = singularityKind(f, p) ?: "极点"
        val key = Math.round(c.first * 1e6) to Math.round(c.second * 1e6)
        if (!poleKeys.add(key)) continue
        singularities.add(SingularityInfo(p, c.first, c.second, kind, false))
    }
    if (!poleScan.complete) {
        notes.add(poleScan.note ?: "超越函数极点可能漏检")
    }
    val zeroScan = scanZeros(f)
    for (z in zeroScan.zeros.take(12)) {
        val c = coordinatesOf(z, digits) ?: continue
        val key = Math.round(c.first * 1e6) to Math.round(c.second * 1e6)
        if (key in poleKeys) continue
        val duplicate = singularities.any {
            !it.isZero && Math.round(it.re * 1e6) == key.first && Math.round(it.im * 1e6) == key.second
        }
        if (duplicate) continue
        singularities.add(SingularityInfo(z, c.first, c.second, "零点", true))
    }
    if (!zeroScan.complete) {
        notes.add(zeroScan.note ?: "超越函数零点可能漏检")
    }
    val bounds = fitBounds(geometry.points, singularities)
    val offView = singularities.count { s ->
        s.re < bounds.xMin || s.re > bounds.xMax || s.im < bounds.yMin || s.im > bounds.yMax
    }
    if (offView > 0) {
        notes.add("有 $offView 个奇点位于默认视窗之外，可在图上拖拽/缩放查看")
    }
    return PlotOutcome(geometry, singularities, bounds, contourLabel(contour), notes.distinct())
}
