package com.nonvioce.cal.parity

/**
 * 与「精确 / 近似」相关的纯逻辑（类名保留历史命名，底层已切到 Giac）。
 *
 * 关键口径：
 *  · 带赋值的表达式不参与近似（`a := 1/3`、`f(x) := x^2` 不能被包一层）；
 *  · 只有**纯数值结果**才允许取近似，符号结果原样返回；
 *  · `log(9)` / `sin(1)` / `sqrt(2)` / `pi/2` 这类「无自由变量的数值函数表达式」
 *    也是数值结果（Giac 精确结果原样返回，近似阶段用 `evalf`）；
 *  · 包的是**结果**而不是用户表达式；
 *  · 第二段统一用 Giac 的 `evalf(result, digits)`。
 */
object SymjaMode {

    /**
     * 宿主侧 `ans` 注入（批次 73）：Giac 内置 `ans` 读 history_out，JNI 直接
     * gen+eval 不会写入 history_out，所以把独立的 `ans`（以及旧历史里的 `%`）
     * 替换成上一次完整结果的带括号文本，再交给 Giac。
     *
     * 数字后允许隐式乘法（`2ans` → `2(42)`，序列化器对纯数字左侧不补 `*`），
     * 但标识符里的字母片段（`x2ans`、`status`）不替换。
     */
    fun substituteAns(expr: String, lastOutput: String?): String {
        if (lastOutput == null) return expr
        val out = StringBuilder(expr.length + 16)
        var i = 0
        while (i < expr.length) {
            if (expr.startsWith("ans", i) &&
                ansBoundaryBefore(expr, i) &&
                (i + 3 >= expr.length || !isRawTokenChar(expr[i + 3]))
            ) {
                out.append('(').append(lastOutput).append(')')
                i += 3
            } else if (expr[i] == '%' &&
                (i == 0 || !isRawTokenChar(expr[i - 1])) &&
                (i + 1 >= expr.length || !isRawTokenChar(expr[i + 1]))
            ) {
                out.append('(').append(lastOutput).append(')')
                i += 1
            } else {
                out.append(expr[i])
                i++
            }
        }
        return out.toString()
    }

    private fun isRawTokenChar(c: Char): Boolean =
        c.isLetterOrDigit() || c == '_' || c == '$'

    private fun ansBoundaryBefore(expr: String, i: Int): Boolean {
        if (i == 0) return true
        val prev = expr[i - 1]
        if (!isRawTokenChar(prev)) return true
        if (!prev.isDigit()) return false
        var j = i - 1
        while (j > 0 && (expr[j - 1].isDigit() || expr[j - 1] == '.')) j--
        return j == 0 || !isRawTokenChar(expr[j - 1])
    }

    /** 带赋值的表达式不参与近似：顶层 `a = ...` 或任意 `:=`；方程 `solve(x=1, x)` 不算。 */
    private val ASSIGNMENT = Regex("^\\s*[A-Za-z_][A-Za-z0-9_]*\\s*:?=(?!=)")

    /** 结果文本只允许数字、小数点、算术符号与科学计数 e/E —— 出现其他字母就是符号结果。 */
    private val NUMERIC_CHARS = Regex("^[0-9eE+\\-*/^.\\s]+$")
    private val HAS_DIGIT = Regex("[0-9]")

    /**
     * 去掉一层或多层「包住整个字符串」的圆括号：
     * Giac/复数数值结果可能出现外层括号 `(0.20788)`，`i^i` 的结果也走这个格式。
     * 只在括号确实首尾配对且中间不提前闭合时剥离，`(1)+(2)` 不会被误当一层。
     */
    private fun stripOuterParens(text: String): String {
        var t = text.trim()
        while (t.length >= 2 && t.first() == '(' && t.last() == ')' && wrapsWhole(t)) {
            t = t.substring(1, t.length - 1).trim()
        }
        return t
    }

    private fun wrapsWhole(t: String): Boolean {
        var depth = 0
        for (i in t.indices) {
            when (t[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0 && i != t.lastIndex) return false
                    if (depth < 0) return false
                }
            }
        }
        return depth == 0
    }

    /** 这条**用户表达式**该不该走「取近似」这条路。 */
    fun shouldApplyApproximation(expr: String, approximate: Boolean): Boolean {
        if (!approximate) return false
        if (expr.trim().isEmpty()) return false
        if (expr.contains(":=") || ASSIGNMENT.containsMatchIn(expr)) return false
        return true
    }

    /** 求值结果是不是**纯数值** —— 只有纯数值才允许被取近似。 */
    fun isNumericResultText(text: String): Boolean {
        val t = stripOuterParens(text)
        if (t.isEmpty()) return false
        if (!NUMERIC_CHARS.matches(t)) return false
        return HAS_DIGIT.containsMatchIn(t)
    }

    private val FORBIDDEN_IN_APPROX = Regex("[{}\\[\\],;=<>!_|]")
    private val IDENTIFIER = Regex("[A-Za-z][A-Za-z0-9]*")

    /**
     * 批次 95：科学计数法的指数段（`1e5` / `1.5e-10`）会被 IDENTIFIER 当成标识符——
     * `1e5` 抽出 "e5" 不在白名单 → 判为不可近似，而 `1.5e-10` 抽出 "e" 却在白名单 → 可近似，
     * 同一个东西两种结论。提取标识符前先把指数段抹掉。
     */
    private val SCIENTIFIC = Regex("(?<![A-Za-z0-9_.])(?:\\d+(?:\\.\\d+)?|\\.\\d+)[eE][+-]?\\d+")
    private val ALLOWED_IDENTIFIERS = setOf(
        "pi", "e", "i", "infinity",
        "sin", "cos", "tan", "cot", "sec", "csc",
        "asin", "acos", "atan", "acot", "asec", "acsc",
        "sinh", "cosh", "tanh", "asinh", "acosh", "atanh",
        "log", "log10", "log2", "ln", "logb", "exp", "sqrt", "abs",
        "re", "im", "conj", "sign",
        "round", "floor", "ceil",
        "Gamma", "Beta", "erf", "erfc",
    )

    /**
     * 结果文本是否适合取近似（批次 11b 根因修复）。
     *
     * 比 [isNumericResultText] 放宽：除纯数字外，还接受「只由白名单数值函数/常量 +
     * 数字/运算符组成」的闭式数值表达式（`log(9)`、`sin(1)`、`sqrt(2)`、`pi/2`）。
     * 仍拒绝自由变量（`x`）、列表/矩阵（`{1,2}`）、`Infinity`、方程等。
     * 批次 45：放行复数单位 `I`（`I^I` 的精确结果要进第二段取近似）。
     * 第二段结果还会再用 [isNumericResultText] 验一遍，符号结果绝不被改坏。
     */
    fun isApproximableResultText(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (FORBIDDEN_IN_APPROX.containsMatchIn(t)) return false
        val identifiers = IDENTIFIER.findAll(SCIENTIFIC.replace(t, "")).map { it.value }.toList()
        if (identifiers.any { it !in ALLOWED_IDENTIFIERS }) return false
        return HAS_DIGIT.containsMatchIn(t) ||
            identifiers.any { it == "pi" || it == "e" || it == "i" }
    }

    private val INTEGER_LITERAL = Regex("^-?\\d+$")

    /**
     * 把一个已经算出来的数值结果包成「保留 [digits] 位小数」的近似求值。
     *
     * 含复数单位 `i` 的结果同样交给 Giac `evalf(result, digits)` 取数值复数
     * （虚部 0 时由 [SymjaApproxFormatter] 按 digits 格式化实部）。
     */
    fun approximateResultExpr(resultText: String, digits: Int): String =
        "evalf($resultText, $digits)"

    /**
     * 两段式求值：先精确，只有「该近似且结果是纯数值」时才发起第二段。
     *
     * 第二段失败（任何 Throwable）必须**保留第一段的精确结果** ——
     * 这是 `test/symja_approx_fallback_test.dart` 钉死的行为：近似只是锦上添花，
     * 不能把已经算对的结果弄丢，也不能把这条记成错误。
     */
    fun <T> twoStage(
        expr: String,
        approximate: Boolean,
        digits: Int,
        evalExact: (String) -> T,
        evalApprox: (String) -> T,
        textOf: (T) -> String,
    ): T {
        val first = evalExact(expr)
        if (!shouldApplyApproximation(expr, approximate)) return first
        val firstText = textOf(first)
        if (INTEGER_LITERAL.matches(firstText.trim())) return first
        if (!isApproximableResultText(firstText)) return first
        return try {
            val second = evalApprox(approximateResultExpr(firstText, digits))
            if (isNumericResultText(textOf(second))) second else first
        } catch (t: Throwable) {
            first
        }
    }
}
