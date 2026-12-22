package com.nonvioce.cal.engine

import com.nonvioce.cal.parity.Brace
import com.nonvioce.cal.parity.ExprParseException
import com.nonvioce.cal.parity.Frac
import com.nonvioce.cal.parity.Func
import com.nonvioce.cal.parity.Group
import com.nonvioce.cal.parity.Lit
import com.nonvioce.cal.parity.Node
import com.nonvioce.cal.parity.Postfix
import com.nonvioce.cal.parity.Pow
import com.nonvioce.cal.parity.Seq
import com.nonvioce.cal.parity.SymjaParser
import com.nonvioce.cal.parity.SymjaScientific

/** SymEngine 求值/解析失败的统一异常（消息可直接展示给用户）。 */
class SymEngineException(message: String) : Exception(message)

/**
 * 批次 52：SymEngine 引擎核心。
 *
 * 负责把前端产生的 Mathematica 风格串（`Sin[x]`、`D[x^3, x]`、`Solve[x^2 == 1, x]`、
 * `Sqrt[2]`、`^`、`Pi`、`E`、`I`）翻译成 SymEngine parser 语法，再调 JNI。
 * 会话变量/函数定义也在这里维护，SymjaEngine 与工具池共用同一份状态。
 *
 * 注意：所有方法都必须在 SymjaEvalPool 的唯一 worker 线程上调用（会话状态非线程安全）。
 */
object SymEngineCore {

    internal val assignments = LinkedHashMap<String, String>()
    internal val functionDefs = LinkedHashMap<String, Pair<String, String>>() // name -> (param, bodyRaw)
    private val rawDefs = LinkedHashMap<String, String>() // name -> 原始定义行（exportDefs 用）
    private var totalChars = 0
    private const val MAX_SESSION_CHARS = 1_000_000

    private val ASSIGN = Regex("^\\s*([A-Za-z][A-Za-z0-9_]*)\\s*=(?!=)\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val FUNC_DEF =
        Regex("^\\s*([A-Za-z][A-Za-z0-9_]*)\\[([A-Za-z][A-Za-z0-9_]*)_\\]\\s*:?=\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val FUNC_DEF_PAREN =
        Regex("^\\s*([A-Za-z][A-Za-z0-9_]*)\\s*\\(\\s*([A-Za-z][A-Za-z0-9_]*)\\s*\\)\\s*:?=\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val CLEAR_VAR = Regex("^\\s*Clear\\[\\s*([A-Za-z][A-Za-z0-9_]*)\\s*]\\s*$")
    private val CLEAR_ALL = Regex("^\\s*ClearAll\\[.*]\\s*$")
    private val SCI_POWER =
        Regex("(?<![A-Za-z0-9_.])((?:\\d+(?:\\.\\d+)?|\\.\\d+))\\*\\^([+-]?\\d+)")

    internal val SPECIAL_CONSTANTS = mapOf(
        "Pi" to "pi",
        "Infinity" to "oo",
    )

    internal val SIMPLE_FUNCTIONS = mapOf(
        "Sin" to "sin",
        "Cos" to "cos",
        "Tan" to "tan",
        "ArcSin" to "asin",
        "ArcCos" to "acos",
        "ArcTan" to "atan",
        "Sinh" to "sinh",
        "Cosh" to "cosh",
        "Tanh" to "tanh",
        "ArcSinh" to "asinh",
        "ArcCosh" to "acosh",
        "ArcTanh" to "atanh",
        "ArcCot" to "acot",
        "ArcSec" to "asec",
        "ArcCsc" to "acsc",
        "ArcCoth" to "acoth",
        "ArcSech" to "asech",
        "ArcCsch" to "acsch",
        "Floor" to "floor",
        "Ceiling" to "ceiling",
        "Beta" to "beta",
        "PolyGamma" to "polygamma",
        "PrimePi" to "primepi",
        "Zeta" to "zeta",
        "Exp" to "exp",
        "Sqrt" to "sqrt",
        "Abs" to "abs",
        "Gamma" to "gamma",
        "Erf" to "erf",
        "Erfc" to "erfc",
        "Factorial" to "factorial",
        "Binomial" to "binomial",
    )

    fun evaluateExact(rawInput: String): String {
        val raw = rawInput.trim()
        if (raw.isEmpty()) throw SymEngineException("表达式为空")

        if (CLEAR_ALL.matches(raw)) {
            clearAll()
            return "Null"
        }
        CLEAR_VAR.matchEntire(raw)?.let {
            clearVariable(it.groupValues[1])
            return "Null"
        }
        (FUNC_DEF.matchEntire(raw) ?: FUNC_DEF_PAREN.matchEntire(raw))?.let { m ->
            val name = m.groupValues[1]
            val param = m.groupValues[2]
            val body = m.groupValues[3].trim()
            functionDefs[name] = param to body
            rawDefs[name] = "$name[${param}_] := $body"
            totalChars += rawDefs[name]!!.length
            return "Null"
        }
        ASSIGN.matchEntire(raw)?.let { m ->
            val name = m.groupValues[1]
            val rhs = evaluateExact(m.groupValues[2])
            assignments[name] = rhs
            rawDefs[name] = "$name = $rhs"
            totalChars += rawDefs[name]!!.length
            return rhs
        }

        // 批次 54：列表 / 作用域 / 迭代等 Mathematica 结构在适配层求值，
        // 标量代数再回落到 SymEngine 翻译路径。
        return SymEngineRawEval.eval(raw)
    }

    /** 标量表达式翻译到 SymEngine 并求值（[SymEngineRawEval] 的兜底出口）。 */
    internal fun evalTranslated(raw: String): String {
        val root = parseRoot(raw)
        if (root is Func) {
            when (root.name) {
                "Solve" -> return solveTopLevel(root)
                "D" -> return diffTopLevel(root)
                "N" -> return numericTopLevel(root)
                "Simplify", "FullSimplify" -> {
                    val arg = translateSeq(root.args.getOrNull(0) ?: Seq(), Translator())
                    val expr = applyAssignments(arg)
                    return SymEngineCore.callNative { SymEngineNative.nativeSimplify(expr) }
                }
                "Rationalize" -> {
                    val arg = translateSeq(root.args.getOrNull(0) ?: Seq(), Translator())
                    val expr = applyAssignments(arg)
                    return callNative { SymEngineNative.nativeEval(expr) }
                }
            }
        }

        val translated = translateSeq(SymjaParser.parse(preprocess(raw)), Translator())
        val expr = applyAssignments(translated)
        return callNative { SymEngineNative.nativeEval(expr) }
    }

    /** 对已经是 SymEngine 语法的表达式直接 evalf（用于近似第二段）。 */
    fun evalfExpression(expr: String, digits: Int): String {
        val cleaned = expr.trim().replace("**", "^")
        return callNative { SymEngineNative.nativeEvalf(cleaned, digits) }
    }

    /** 数值近似：翻译后调 JNI evalf，返回高精度数字串（失败抛 [SymEngineException]）。 */
    fun evaluateNumeric(rawInput: String, digits: Int = 15): String {
        val raw = rawInput.trim()
        if (raw.isEmpty()) throw SymEngineException("表达式为空")
        val parsedRoot = parseRoot(raw)
        val inner = if (parsedRoot is Func && parsedRoot.name == "N") {
            parsedRoot.args.getOrNull(0) ?: Seq()
        } else {
            val seq = try {
                SymjaParser.parse(preprocess(raw))
            } catch (e: ExprParseException) {
                throw SymEngineException(e.message ?: "解析失败")
            }
            seq
        }
        val translated = translateSeq(inner, Translator())
        val expr = applyAssignments(translated)
        return callNative { SymEngineNative.nativeEvalf(expr, digits) }
    }

    /** 结果表达式的 TeX（失败返回 null，不抛异常）。 */
    fun latexOf(expr: String): String? {
        val cleaned = expr.trim()
        if (cleaned.isEmpty() || cleaned.startsWith("{") || cleaned.startsWith("ERROR")) return null
        return try {
            val out = SymEngineNative.nativeLatex(cleaned.replace("**", "^"))
            if (out.startsWith("ERROR")) null else out
        } catch (_: Throwable) {
            null
        }
    }

    fun variables(): List<Pair<String, String>> =
        assignments.entries.sortedBy { it.key }.map { it.key to it.value }

    fun exportDefs(): List<String> {
        val out = ArrayList<String>()
        var total = 0
        for ((name, value) in assignments) {
            val d = "$name = $value"
            if (total + d.length > MAX_SESSION_CHARS) continue
            total += d.length
            out.add(d)
        }
        for ((name, line) in rawDefs) {
            if (assignments.containsKey(name)) continue
            if (total + line.length > MAX_SESSION_CHARS) continue
            total += line.length
            out.add(line)
        }
        return out
    }

    fun importDefs(defs: List<String>): Pair<Int, List<String>> {
        var applied = 0
        val failed = ArrayList<String>()
        for (d in defs) {
            try {
                evaluateExact(d)
                applied++
            } catch (e: Exception) {
                failed.add("$d  ⟵ ${e.message ?: e.javaClass.simpleName}")
            }
        }
        return applied to failed
    }

    fun clearVariable(name: String) {
        assignments.remove(name)
        functionDefs.remove(name)
        rawDefs.remove(name)
    }

    fun clearAll() {
        assignments.clear()
        functionDefs.clear()
        rawDefs.clear()
        totalChars = 0
    }

    // ------------------------------------------------------------------ 特殊形式

    private fun solveTopLevel(func: Func): String {
        val eqArg = func.args.getOrNull(0) ?: throw SymEngineException("Solve 缺少方程")
        val varArg = func.args.getOrNull(1) ?: throw SymEngineException("Solve 缺少求解变量")
        val varName = translateSeq(varArg, Translator()).trim()
        if (!Regex("^[A-Za-z][A-Za-z0-9_]*$").matches(varName)) {
            throw SymEngineException("Solve 的变量必须是单个符号：$varName")
        }
        val pair = splitEquation(eqArg)
        val lhs = translateSeq(pair.first, Translator())
        val rhs = translateSeq(pair.second, Translator())
        val equation = applyAssignments("($lhs) - ($rhs)")
        val out = callNative { SymEngineNative.nativeSolve(equation, varName) }
        return out
    }

    private fun diffTopLevel(func: Func): String {
        val exprArg = func.args.getOrNull(0) ?: throw SymEngineException("D 缺少表达式")
        val varArg = func.args.getOrNull(1) ?: throw SymEngineException("D 缺少求导变量")
        val varName = translateSeq(varArg, Translator()).trim()
        if (!Regex("^[A-Za-z][A-Za-z0-9_]*$").matches(varName)) {
            throw SymEngineException("D 的变量必须是单个符号：$varName")
        }
        val order = func.args.getOrNull(2)?.let { translateSeq(it, Translator()).trim().toIntOrNull() } ?: 1
        var expr = applyAssignments(translateSeq(exprArg, Translator()))
        var out = expr
        repeat(order.coerceIn(1, 10)) {
            out = callNative { SymEngineNative.nativeDiff(expr, varName) }
            expr = out
        }
        return out
    }

    private fun numericTopLevel(func: Func): String {
        val exprArg = func.args.getOrNull(0) ?: throw SymEngineException("N 缺少表达式")
        val digits = func.args.getOrNull(1)?.let { translateSeq(it, Translator()).trim().toIntOrNull() } ?: 15
        val expr = applyAssignments(translateSeq(exprArg, Translator()))
        return callNative { SymEngineNative.nativeEvalf(expr, digits) }
    }

    private fun splitEquation(seq: Seq): Pair<Seq, Seq> {
        if (seq.children.size == 1) {
            val only = seq.children[0]
            if (only is Func && only.name == "Equal" && only.args.size >= 2) {
                return only.args[0] to only.args[1]
            }
        }
        val idx = seq.children.indexOfFirst { it is Lit && it.text == "==" }
        if (idx < 0) {
            // 没有 == 时按 f == 0 处理（与 SymEngine solve 的零点语义一致）。
            return seq to Seq(mutableListOf(Lit("0")))
        }
        return Seq(seq.children.subList(0, idx).toMutableList()) to
            Seq(seq.children.subList(idx + 1, seq.children.size).toMutableList())
    }

    private fun parseRoot(raw: String): Node? {
        return try {
            val seq = SymjaParser.parse(preprocess(raw))
            if (seq.children.size == 1) seq.children[0] else null
        } catch (_: ExprParseException) {
            null
        }
    }

    internal fun preprocess(raw: String): String {
        val normalized = SymjaScientific.normalize(raw)
        return SCI_POWER.replace(normalized) { m -> "${m.groupValues[1]}*10^(${m.groupValues[2]})" }
    }

    internal fun callNative(block: () -> String): String {
        val out = block()
        if (out.startsWith("ERROR:")) {
            throw SymEngineException(out.removePrefix("ERROR:").trim())
        }
        return normalizeDisplay(out)
    }

    private fun normalizeDisplay(text: String): String = text.replace("**", "^")

    internal fun applyAssignments(expr: String): String {
        var current = expr
        repeat(4) {
            var changed = false
            for ((name, value) in assignments) {
                if (!Regex("(?<![A-Za-z0-9_])$name(?![A-Za-z0-9_])").containsMatchIn(current)) continue
                val next = try {
                    val out = SymEngineNative.nativeSubs(current, name, value)
                    if (out.startsWith("ERROR")) current else out.replace("**", "^")
                } catch (_: Throwable) {
                    current
                }
                if (next != current) {
                    current = next
                    changed = true
                }
            }
            if (!changed) return current
        }
        return current
    }

    // ------------------------------------------------------------------ 翻译层

    internal class Translator(private val depth: Int = 0) {
        private val userFunctions: Map<String, Pair<String, String>> get() = SymEngineCore.functionDefs

        fun seq(seq: Seq): String = SymEngineCore.translateSeq(seq, this)

        fun node(node: Node): String = when (node) {
            is Lit -> literal(node.text)
            is Frac -> "(${seq(node.num)})/(${seq(node.den)})"
            is Pow -> "(${seq(node.base)})^(${seq(node.exp)})"
            is Group -> "(${seq(node.inner)})"
            is Brace -> "{${node.inner.children.joinToString(", ") { this.node(it) }}}"
            is Postfix -> if (node.op == "!") "factorial(${seq(node.operand)})" else
                throw SymEngineException("暂不支持后缀运算符 ${node.op}")
            is Func -> func(node)
            else -> throw SymEngineException("暂不支持该表达式结构：${node.javaClass.simpleName}")
        }

        private fun literal(text: String): String {
            SymEngineCore.SPECIAL_CONSTANTS[text]?.let { return it }
            return text
        }

        private fun func(func: Func): String {
            if (depth > 32) throw SymEngineException("表达式嵌套过深")
            val name = func.name
            val args = func.args

            when (name) {
                "N" -> {
                    val expr = SymEngineCore.applyAssignments(seq(args.getOrNull(0) ?: Seq()))
                    val digits = args.getOrNull(1)?.let { seq(it).trim().toIntOrNull() } ?: 15
                    return SymEngineCore.callNative { SymEngineNative.nativeEvalf(expr, digits) }
                }
                "Simplify", "FullSimplify" -> {
                    val expr = SymEngineCore.applyAssignments(seq(args.getOrNull(0) ?: Seq()))
                    return SymEngineCore.callNative { SymEngineNative.nativeSimplify(expr) }
                }
                "Rationalize" -> return seq(args.getOrNull(0) ?: Seq())
                "Factorial" -> {
                    val argExpr = seq(args.getOrNull(0) ?: Seq())
                    val intVal = SymEngineRawEval.parseInteger(simplifyScalar(argExpr))
                    if (intVal != null && intVal >= java.math.BigInteger.ZERO) {
                        return SymEngineRawEval.factorialValue(intVal).toString()
                    }
                    return "gamma(($argExpr)+1)"
                }
                "Binomial" -> {
                    val nExpr = seq(args.getOrNull(0) ?: Seq())
                    val kExpr = seq(args.getOrNull(1) ?: Seq())
                    val n = SymEngineRawEval.parseInteger(simplifyScalar(nExpr))
                    val k = SymEngineRawEval.parseInteger(simplifyScalar(kExpr))
                    if (n != null && k != null && n >= java.math.BigInteger.ZERO) {
                        return SymEngineRawEval.binomialValue(n, k).toString()
                    }
                    return "gamma(($nExpr)+1)/(gamma(($kExpr)+1)*gamma(($nExpr)-($kExpr)+1))"
                }
                "StirlingS2" -> {
                    val nExpr = seq(args.getOrNull(0) ?: Seq())
                    val kExpr = seq(args.getOrNull(1) ?: Seq())
                    val n = SymEngineRawEval.parseInteger(simplifyScalar(nExpr))
                        ?: throw SymEngineException("StirlingS2 的第一个参数必须是非负整数")
                    val k = SymEngineRawEval.parseInteger(simplifyScalar(kExpr))
                        ?: throw SymEngineException("StirlingS2 的第二个参数必须是非负整数")
                    return SymEngineRawEval.stirling2Value(n, k).toString()
                }
                "D", "Solve", "Clear", "ClearAll",
                -> throw SymEngineException("暂不支持函数 $name（SymEngine 迁移中，后续批次补齐）")
            }

            SymEngineCore.SIMPLE_FUNCTIONS[name]?.let { sym ->
                return "$sym(${args.joinToString(", ") { seq(it) }})"
            }

            when (name) {
                "Log" -> {
                    return if (args.size >= 2) {
                        "log(${seq(args[1])})/log(${seq(args[0])})"
                    } else {
                        "log(${seq(args.getOrNull(0) ?: Seq())})"
                    }
                }
                "Log2" -> return "log(${seq(args.getOrNull(0) ?: Seq())})/log(2)"
                "Log10" -> return "log(${seq(args.getOrNull(0) ?: Seq())})/log(10)"
                "Cot" -> return "cos(${seq(args.getOrNull(0) ?: Seq())})/sin(${seq(args.getOrNull(0) ?: Seq())})"
                "Sec" -> return "1/cos(${seq(args.getOrNull(0) ?: Seq())})"
                "Csc" -> return "1/sin(${seq(args.getOrNull(0) ?: Seq())})"
                "Coth" -> return "cosh(${seq(args.getOrNull(0) ?: Seq())})/sinh(${seq(args.getOrNull(0) ?: Seq())})"
                "Sech" -> return "1/cosh(${seq(args.getOrNull(0) ?: Seq())})"
                "Csch" -> return "1/sinh(${seq(args.getOrNull(0) ?: Seq())})"
                "Power" -> return "(${seq(args.getOrNull(0) ?: Seq())})^(${seq(args.getOrNull(1) ?: Seq())})"
                "Re" -> return "re(${seq(args.getOrNull(0) ?: Seq())})"
                "Im" -> return "im(${seq(args.getOrNull(0) ?: Seq())})"
                "Conjugate" -> return "conjugate(${seq(args.getOrNull(0) ?: Seq())})"
                "Sign" -> return "sign(${seq(args.getOrNull(0) ?: Seq())})"
            }

            // 用户定义的函数 f[x_] := body 或 f(x) = body
            userFunctions[name]?.let { (param, body) ->
                if (args.size != 1) throw SymEngineException("函数 $name 只支持 1 个参数")
                return expandUserFunction(name, param, body, seq(args[0]))
            }

            throw SymEngineException("暂不支持函数 $name（SymEngine 迁移中）")
        }

        fun expandUserFunction(name: String, param: String, body: String, argExpr: String): String {
            val bodyExpr = SymEngineCore.translateSeq(
                SymjaParser.parse(SymEngineCore.preprocess(body)),
                Translator(depth + 1),
            )
            val out = try {
                SymEngineNative.nativeSubs(bodyExpr, param, argExpr)
            } catch (_: Throwable) {
                "ERROR: 函数 $name 展开失败"
            }
            if (out.startsWith("ERROR")) throw SymEngineException(out.removePrefix("ERROR:").trim())
            return out.replace("**", "^")
        }

        private fun simplifyScalar(expr: String): String = try {
            SymEngineCore.callNative { SymEngineNative.nativeEval(expr) }
        } catch (_: Throwable) {
            expr
        }
    }

    internal fun translateSeq(seq: Seq, translator: Translator): String {
        if (seq.children.isEmpty()) return "Null"
        val children = seq.children
        val parts = mutableListOf<String>()
        var i = 0
        while (i < children.size) {
            val child = children[i]
            // 控制台输入 `f(x)`：函数定义用 f(x) = body 时，调用也按圆括号展开。
            if (child is Lit && i + 1 < children.size && children[i + 1] is Group) {
                val group = children[i + 1] as Group
                val user = functionDefs[child.text]
                if (user != null) {
                    val argExpr = translateSeq(group.inner, Translator())
                    val bodyExpr = translateSeq(
                        SymjaParser.parse(preprocess(user.second)),
                        Translator(),
                    )
                    val out = try {
                        SymEngineNative.nativeSubs(bodyExpr, user.first, argExpr)
                    } catch (_: Throwable) {
                        "ERROR: 函数 ${child.text} 展开失败"
                    }
                    if (out.startsWith("ERROR")) {
                        throw SymEngineException(out.removePrefix("ERROR:").trim())
                    }
                    parts.add(out.replace("**", "^"))
                    i += 2
                    continue
                }
                val builtin = SIMPLE_FUNCTIONS[child.text]
                if (builtin != null) {
                    parts.add("$builtin(${translateSeq(group.inner, Translator())})")
                    i += 2
                    continue
                }
            }
            parts.add(translator.node(child))
            i++
        }
        val sb = StringBuilder()
        for (k in parts.indices) {
            if (k > 0) sb.append(joiner(parts[k - 1], parts[k]))
            sb.append(parts[k])
        }
        return sb.toString()
    }

    private val WORD_CHAR = Regex("[A-Za-z0-9_]")

    private fun joiner(left: String, right: String): String {
        if (left.isEmpty() || right.isEmpty()) return ""
        if (!WORD_CHAR.containsMatchIn(left.last().toString())) return ""
        if (!WORD_CHAR.containsMatchIn(right.first().toString())) return ""
        // SymEngine parser 不接受 2x 这类隐式乘法，统一补显式 *。
        return "*"
    }
}
