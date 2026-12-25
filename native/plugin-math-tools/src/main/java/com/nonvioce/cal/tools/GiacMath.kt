package com.nonvioce.cal.tools

import com.nonvioce.cal.mathplugin.SymjaApproxFormatter

/**
 * 批次 66：17 工具统一走 Giac 求值的最小桥。
 *
 * Kotlin 只做：输入语法校验（纯正则/字符串）、拼 Giac 表达式、拆 Giac 返回文本、
 * TeX 排版。所有数值运算（有理数、组合数、概率、方差、回归、根式、迭代）都在 Giac。
 */
internal object GiacMath {
    private const val TIMEOUT_MS = 15_000L

    private val NUM_TOKEN = Regex(
        "^[+-]?\\s*(?:\\d+(?:\\.\\d+)?|\\.\\d+)(?:\\s*/\\s*[+-]?(?:\\d+(?:\\.\\d+)?|\\.\\d+))?$",
    )

    fun eval(expr: String): String {
        val out = try {
            PluginEval.evaluate(expr, TIMEOUT_MS)
        } catch (e: Exception) {
            throw ToolInputException(e.message?.takeIf { it.isNotBlank() } ?: "Giac 求值失败")
        }
        val t = out.trim()
        if (t.startsWith("ERROR") || t.startsWith("Error")) {
            throw ToolInputException(t.removePrefix("ERROR:").removePrefix("Error:").trim())
        }
        if (t.isEmpty()) throw ToolInputException("Giac 返回空结果")
        return normalizeOutput(t)
    }

    /**
     * 批次 85：插件输入框统一弹数字键盘后，把键面符号写法归一成 Giac 输入。
     * 支持 `√2` / `√(2)` / `√x` → `sqrt(...)`，`π` → `pi`，`×÷−` → `*` `/` `-`（全角括号同步）；
     * `2√2` / `2π` 补乘号。原有 `2/3`、`-1`、`1.5`、`sqrt(2)`、`pi` 保持不变。
     */
    fun normalizeInput(raw: String): String {
        if (raw.isEmpty()) return raw
        var s = raw.trim()
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace('（', '(')
            .replace('）', ')')
        s = Regex("(\\d)\\s*√").replace(s) { "${it.groupValues[1]}*√" }
        s = Regex("√\\s*\\(([^()]*)\\)").replace(s) { "sqrt(${it.groupValues[1]})" }
        s = Regex("√\\s*([0-9]+(?:\\.[0-9]+)?|[A-Za-z]+)").replace(s) { "sqrt(${it.groupValues[1]})" }
        s = s.replace("√", "sqrt")
        s = s.replace("π", "pi")
        s = Regex("(\\d)\\s*pi(?![A-Za-z])").replace(s) { "${it.groupValues[1]}*pi" }
        s = Regex("(\\d)\\s*(sqrt\\()").replace(s) { "${it.groupValues[1]}*${it.groupValues[2]}" }
        return s
    }

    /** 把 Giac 文本输出里的 Unicode 根式 `√2` / `√(2)` 归一成 `sqrt(2)`（纯文本替换）。 */
    fun normalizeOutput(raw: String): String {
        var s = raw.trim()
        s = Regex("√\\(([^()]*)\\)").replace(s) { "sqrt(${it.groupValues[1]})" }
        s = Regex("√(\\d+(?:\\.\\d+)?)").replace(s) { "sqrt(${it.groupValues[1]})" }
        return s
    }

    /** 解析程序返回值列表：兼容 Giac 有时省略最外层方括号的输出形态。 */
    fun parseResultList(raw: String): List<Any> {
        val t = raw.trim()
        val wrapped = if (t.startsWith("[") || t.startsWith("{") || t.startsWith("list[")) {
            t
        } else {
            "[$t]"
        }
        return parseNested(wrapped)
    }

    /** 校验并返回清洗后的数值字面量（支持整数、小数、分数，纯字符串规则）。 */
    fun requireNum(raw: String, label: String): String {
        val t = raw.trim()
        if (!NUM_TOKEN.matches(t)) {
            throw ToolInputException("「$label」不是有效数字：$raw")
        }
        return t
    }

    /**
     * 把数值字面量转成 Giac 精确有理表达式（十进制→分数只做字符串搬位）。
     *
     * 批次 82：分数的分子/分母也分别有理化，`0.2/0.4` 这类小数分数不会让 Giac
     * 退回小数近似；卷积概率、二项/超几何等精确列统一受益。
     */
    fun exactLit(raw: String): String {
        val t = raw.trim().replace(" ", "")
        val slash = t.indexOf('/')
        if (slash >= 0) {
            val num = rationalPart(t.substring(0, slash))
            val den = rationalPart(t.substring(slash + 1))
            return "($num/$den)"
        }
        return rationalPart(t)
    }

    private fun rationalPart(raw: String): String {
        val t = raw.trim()
        val sign = if (t.startsWith("-")) "-" else ""
        val body = t.removePrefix("-").removePrefix("+")
        val dot = body.indexOf('.')
        if (dot < 0) return "($sign$body)"
        val digits = body.replace(".", "")
        if (digits.isEmpty() || digits.all { it == '0' }) return "0"
        val num = digits.trimStart('0')
        val scale = body.length - dot - 1
        val den = if (scale <= 0) "1" else "1" + "0".repeat(scale)
        return "($sign$num/$den)"
    }

    /** 求精确值（Giac 规范化文本，如 `1/3`）。 */
    fun exactOf(expr: String): String = eval(expr).trim()

    /** 对精确值求 evalf 近似，按 [digits] 位小数排版。 */
    fun approxOf(exactExpr: String, digits: Int): String {
        val raw = eval("evalf(($exactExpr), ${digits + 10})")
        return SymjaApproxFormatter.format(raw, digits) ?: raw.trim()
    }

    /** 求精确列表（`[...]` / `list[...]` / `{...}`）拆成字符串列表。 */
    fun exactList(expr: String): List<String> = parseList(eval(expr))

    /** 对表达式整体 evalf 后拆列表并按位小数排版。 */
    fun approxList(expr: String, digits: Int): List<String> =
        parseList(eval("evalf($expr, ${digits + 10})")).map {
            SymjaApproxFormatter.format(it, digits) ?: it.trim()
        }

    fun evalList(expr: String): List<String> = parseList(eval(expr))

    fun parseList(raw: String): List<String> {
        val t = raw.trim()
        val body = when {
            t.startsWith("list[") && t.endsWith("]") -> t.substring(5, t.length - 1)
            t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
            t.startsWith("{") && t.endsWith("}") -> t.substring(1, t.length - 1)
            else -> return listOf(t)
        }
        if (body.isBlank()) return emptyList()
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        var depth = 0
        for (c in body) {
            when (c) {
                '[', '{', '(' -> depth++
                ']', '}', ')' -> depth--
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

    /** 递归拆嵌套列表：顶层列表的每个元素若本身是列表则递归。 */
    fun parseNested(raw: String): List<Any> {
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
                '[', '{', '(' -> depth++
                ']', '}', ')' -> depth--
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
        return if ((t.startsWith("[") && t.endsWith("]")) ||
            (t.startsWith("{") && t.endsWith("}")) ||
            (t.startsWith("list[") && t.endsWith("]"))
        ) {
            parseNested(t)
        } else {
            t
        }
    }

    /** 校验输入为分数/小数/整数（不做除法）。 */
    fun requireFraction(raw: String, label: String): String = requireNum(raw, label)

    /** 把 Giac 精确结果排版成 TeX（纯字符串，不做数值运算）。 */
    fun texOf(value: String): String {
        val t = value.trim()
        if (t.isEmpty()) return t
        val frac = Regex("^(-?)(\\d+)/(\\d+)$").matchEntire(t)
        if (frac != null) {
            val sign = if (frac.groupValues[1] == "-") "-" else ""
            return sign + "\\frac{" + frac.groupValues[2] + "}{" + frac.groupValues[3] + "}"
        }
        val sqrtMul = Regex("^(-?)(\\d+)\\*sqrt\\((.+)\\)$").matchEntire(t)
        if (sqrtMul != null) {
            val sign = if (sqrtMul.groupValues[1] == "-") "-" else ""
            return sign + sqrtMul.groupValues[2] + "\\sqrt{" + sqrtMul.groupValues[3] + "}"
        }
        val sqrt = Regex("^(-?)sqrt\\((.+)\\)$").matchEntire(t)
        if (sqrt != null) {
            val sign = if (sqrt.groupValues[1] == "-") "-" else ""
            return sign + "\\sqrt{" + sqrt.groupValues[2] + "}"
        }
        val pi = Regex("(?<![A-Za-z0-9_])pi(?![A-Za-z0-9_])").replace(t, "\\\\pi")
        return pi.replace("*", " \\cdot ")
    }

    fun isZeroText(v: String): Boolean = Regex("^-?0+(?:\\.0+)?$").matches(v.trim())

    /** 比较由 Giac 算出的精确/近似文本（只解析不做运算）。 */
    fun toDoubleOrNull(v: String): Double? = v.trim().toDoubleOrNull()

    fun isNegativeExact(raw: String): Boolean {
        val e = exactOf(exactLit(raw)).trim()
        return e.startsWith("-") && !isZeroText(e)
    }

    fun isNegativeExpr(expr: String): Boolean {
        val e = exactOf(expr).trim()
        return e.startsWith("-") && !isZeroText(e)
    }
}

internal fun exactApproxRows(
    label: String,
    exact: String,
    approx: String,
    tex: String? = GiacMath.texOf(exact),
): List<ToolRow> {
    if (ExactApproxFormatter.sameValue(exact, approx)) {
        return listOf(ToolRow(label, exact, tex))
    }
    return listOf(
        ToolRow(label, exact, tex),
        ToolRow("$label（近似）", approx, approx),
    )
}

internal fun exactTexOf(value: String): String = GiacMath.texOf(value)
