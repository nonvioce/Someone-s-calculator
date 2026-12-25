package com.nonvioce.cal.parity

/**
 * `lib/solution_rules.dart` 的 Kotlin 对照实现。
 *
 * 只按形状识别解列表，认不出来返回 null —— 宁可少认，不可认错。
 * TeX 生成也在这里（纯字符串），渲染由后续批次的自绘 Canvas 负责。
 */
data class SolutionGroup(val index: Int, val assigns: List<Pair<String, String>>)

// 字符类里的美元符号用 `\$` 转义；末尾那个 `$` 是正则的**行尾锚点**，不能转义。
private val varName = Regex("^[A-Za-z\$][A-Za-z0-9_\$]*$")
private val plainName = Regex("^[A-Za-z][A-Za-z0-9]*$")

fun parseSolutionRules(text: String): List<SolutionGroup>? {
    val t = text.trim()
    if (t.isEmpty()) return null
    if (t.contains('"')) return null

    // 主路径（批次 76）：Giac 解写法 list[x=1] / list[list[x=1],...] / x=1。
    parseGiacSolutionRules(t)?.let { return it }

    // 兜底：legacy Symja 规则列表 x->v / {{x->v},...}。
    if (!t.contains("->")) {
        val inner = outerBraces(t)
        if (inner != null && inner.isEmpty()) return emptyList()
        return null
    }

    val inner = outerBraces(t)
    val body = inner ?: t
    if (inner == null && !balanced(t)) return null

    val items = splitTopLevel(body)
    if (items.isNullOrEmpty()) return null

    val rows = mutableListOf<List<Pair<String, String>>>()
    val bare = mutableListOf<Pair<String, String>>()
    var sawGroup = false
    for (item in items) {
        if (item.isEmpty()) return null
        val wrapped = outerBraces(item)
        if (wrapped != null) {
            val rules = parseRules(wrapped) ?: return null
            rows.add(rules)
            sawGroup = true
        } else {
            val rule = parseRule(item) ?: return null
            bare.add(rule)
        }
    }
    if (sawGroup && bare.isNotEmpty()) return null
    if (bare.isNotEmpty()) rows.add(bare)

    return rows.mapIndexed { index, assigns -> SolutionGroup(index + 1, assigns) }
}

fun solutionVariableCounts(groups: List<SolutionGroup>): Map<String, Int> {
    val counts = LinkedHashMap<String, Int>()
    for (g in groups) {
        val seen = mutableSetOf<String>()
        for ((name, _) in g.assigns) {
            if (seen.add(name)) counts[name] = (counts[name] ?: 0) + 1
        }
    }
    return counts
}

fun solutionSubscript(groups: List<SolutionGroup>, groupIndex: Int, variable: String): Int? {
    if ((solutionVariableCounts(groups)[variable] ?: 0) <= 1) return null
    var n = 0
    var i = 0
    while (i <= groupIndex && i < groups.size) {
        if (groups[i].assigns.any { it.first == variable }) n++
        i++
    }
    return n
}

/**
 * 主计算页结果展示：Dart 的 calculator_page 在有解列表时按行显示
 * `x = 2` / `无解`，不把 Symja 的原始 `{{x->2}}` 交给 TeX 渲染
 * （Symja 3.2.0 的 TeXForm 会丢掉 Rule，只剩 `{{}}`）。
 * 返回 (展示文本, TeX)；不是解列表时原样返回调用方给的 (text, tex)。
 */
fun formatCalculatorResult(text: String, tex: String?): Pair<String, String?> {
    // 主路径：Giac 解列表 list[...] 与 legacy 规则列表统一走结构化 SolutionGroup。
    val groups = parseSolutionRules(text)
    if (groups != null) {
        if (groups.isEmpty()) return "无解" to null
        val lines = groups.indices.joinToString("\n") { solutionPlainLine(groups, it) }
        return lines to null
    }
    // 非赋值列表（如 solve(x^2-1, x) 返回的 list[-1,1]）保持纯文本友好展示。
    formatGiacSolutionList(text)?.let { return it to null }
    return displayImaginaryUnit(displayFunctionAliases(text)) to
        preserveImaginaryPowerInTex(text, preserveNegativeSignInTex(text, tex))
}

/**
 * Giac 解列表：`list[-1,1]` → `-1, 1`；`list[]` → `无解`；
 * 元素为解组 `list[list[x=1,y=2],...]` 时逐组一行。
 * 不是 Giac 列表返回 null，交回旧规则。
 */
fun formatGiacSolutionList(text: String): String? {
    val t = text.trim()
    val body = when {
        t.startsWith("list[") && t.endsWith("]") -> t.substring(5, t.length - 1)
        t.startsWith("[") && t.endsWith("]") -> t.substring(1, t.length - 1)
        else -> return null
    }
    val items = splitGiacListItems(body)
    if (items.size == 1 && items[0].isEmpty()) return "无解"
    val groups = items.map { item ->
        val inner = item.trim()
        when {
            inner.startsWith("list[") && inner.endsWith("]") -> inner.substring(5, inner.length - 1)
            inner.startsWith("[") && inner.endsWith("]") -> inner.substring(1, inner.length - 1)
            else -> null
        }
    }
    if (groups.all { it != null }) {
        return groups.joinToString("\n") { g ->
            displayFunctionAliases(g!!.split(",").joinToString(", ") { it.trim() })
        }
    }
    return displayFunctionAliases(items.joinToString(", ") { it.trim() })
}

private fun splitGiacListItems(body: String): List<String> {
    if (body.isEmpty()) return listOf("")
    val out = mutableListOf<String>()
    val buf = StringBuilder()
    var depth = 0
    for (c in body) {
        when (c) {
            '[', '(', '{' -> depth++
            ']', ')', '}' -> depth--
        }
        if (c == ',' && depth == 0) {
            out.add(buf.toString().trim())
            buf.setLength(0)
            continue
        }
        buf.append(c)
    }
    out.add(buf.toString().trim())
    return out
}

// ------------------------------------------------------------------ Giac 解结构

/** 剥掉 Giac `list[...]` / `[...]` 最外层列表括号；不是完整单列表返回 null。 */
private fun giacListBody(text: String): String? {
    val start = when {
        text.startsWith("list[") -> 4
        text.startsWith("[") -> 0
        else -> return null
    }
    if (!text.endsWith("]")) return null
    var depth = 0
    for (i in start until text.length) {
        when (text[i]) {
            '[', '(', '{' -> depth++
            ']', ')', '}' -> {
                depth--
                if (depth == 0) {
                    return if (i == text.length - 1) text.substring(start + 1, text.length - 1) else null
                }
            }
        }
    }
    return null
}

private fun hasTopLevelEq(text: String): Boolean {
    var depth = 0
    for (i in text.indices) {
        val c = text[i]
        when (c) {
            '[', '(', '{' -> depth++
            ']', ')', '}' -> depth--
            '=' -> if (depth == 0 &&
                (i == 0 || text[i - 1] !in "=:!<>") &&
                (i + 1 >= text.length || text[i + 1] != '=')
            ) return true
        }
    }
    return false
}

/** 解析 Giac 赋值解 `x=1`（右侧允许表达式）；失败返回 null。 */
private fun parseGiacAssignment(item: String): Pair<String, String>? {
    val t = item.trim()
    if (t.isEmpty()) return null
    var depth = 0
    var eq = -1
    for (i in t.indices) {
        val c = t[i]
        when (c) {
            '[', '(', '{' -> depth++
            ']', ')', '}' -> depth--
            '=' -> if (depth == 0 &&
                (i == 0 || t[i - 1] !in "=:!<>") &&
                (i + 1 >= t.length || t[i + 1] != '=')
            ) {
                if (eq >= 0) return null
                eq = i
            }
        }
    }
    if (eq <= 0 || eq >= t.length - 1) return null
    val name = t.substring(0, eq).trim()
    val value = t.substring(eq + 1).trim()
    if (!varName.matches(name) || value.isEmpty()) return null
    if (!balanced(value)) return null
    if (hasTopLevelEq(value)) return null
    return name to value
}

private fun parseGiacAssignments(body: String): List<Pair<String, String>>? {
    if (body.trim().isEmpty()) return null
    val items = splitGiacListItems(body)
    if (items.any { it.isEmpty() }) return null
    val out = mutableListOf<Pair<String, String>>()
    for (item in items) {
        val rule = parseGiacAssignment(item) ?: return null
        out.add(rule)
    }
    return out
}

/**
 * Giac 解形状：
 *   `list[x=1]` / `x=1` → 单组；`list[x=1,y=2]` → 单组两赋值；
 *   `list[list[x=1,y=2],list[x=3,y=4]]` / `[[x=1],[x=3]]` → 多组；
 *   `list[]` / `[]` → 空解列表。
 * 不是赋值解（如 `list[-1,1]`、矩阵 `[[1,2],[3,4]]`）返回 null。
 */
fun parseGiacSolutionRules(text: String): List<SolutionGroup>? {
    val t = text.trim()
    if (t.isEmpty()) return null
    val listBody = giacListBody(t)
    if (listBody != null) {
        val body = listBody.trim()
        if (body.isEmpty()) return emptyList()
        val items = splitGiacListItems(body)
        if (items.isEmpty() || items.any { it.isEmpty() }) return null
        val nested = items.map { giacListBody(it.trim()) }
        if (nested.all { it != null }) {
            val rows = mutableListOf<List<Pair<String, String>>>()
            for (inner in nested) {
                rows.add(parseGiacAssignments(inner!!) ?: return null)
            }
            return rows.mapIndexed { index, assigns -> SolutionGroup(index + 1, assigns) }
        }
        if (nested.any { it != null }) return null
        val assigns = parseGiacAssignments(body) ?: return null
        return listOf(SolutionGroup(1, assigns))
    }
    val bare = parseGiacAssignment(t) ?: return null
    return listOf(SolutionGroup(1, listOf(bare)))
}

/**
 * 显示层兜底：Symja 的 TeXFormFactory 对个别负值（如 `I*I`）可能丢掉负号。
 * 以 Symja 的纯文本为准，纯文本是负数而 TeX 完全没有任何负号时把 `-` 补回去。
 * 只影响显示用 TeX；纯文本、序列化与求值结果不变。
 */
fun preserveNegativeSignInTex(text: String, tex: String?): String? {
    if (tex == null) return null
    if (!text.trim().startsWith("-")) return tex
    if (tex.contains('-') || tex.contains('−') || tex.contains("\\minus")) return tex
    return "-$tex"
}

private val IMAGINARY_UNIT_TOKEN = Regex("(?<![A-Za-z0-9_])I(?![A-Za-z0-9_])")
private val IMAGINARY_POWER = Regex("(?<![A-Za-z0-9_])[Ii]\\s*\\^")

/** 纯文本显示层：把 Symja 的虚数单位 `I` 显示成键面的小写 `i`（`I^I` → `i^i`）。 */
fun displayImaginaryUnit(text: String): String = IMAGINARY_UNIT_TOKEN.replace(text, "i")

/**
 * 显示层兜底（批次 41）：Symja 的 TeXFormFactory 对 `I^I` 只输出底数（丢指数）。
 * 纯文本里出现虚数单位幂时，用 [symjaValueToTex] 从 Symja 纯文本重新生成显示 TeX；
 * 只影响显示用 TeX，纯文本、序列化与求值结果不变。
 */
fun preserveImaginaryPowerInTex(text: String, tex: String?): String? {
    val t = text.trim()
    if (!IMAGINARY_POWER.containsMatchIn(t)) return tex
    return symjaValueToTex(t) ?: tex
}

fun solutionLineTex(groups: List<SolutionGroup>, groupIndex: Int): String? {
    if (groupIndex < 0 || groupIndex >= groups.size) return null
    val parts = mutableListOf<String>()
    for ((name, valueText) in groups[groupIndex].assigns) {
        if (!plainName.matches(name)) return null
        val value = symjaValueToTex(valueText) ?: return null
        val sub = solutionSubscript(groups, groupIndex, name)
        parts.add(if (sub == null) "$name=$value" else "${name}_{$sub}=$value")
    }
    return parts.joinToString(",\\;")
}

fun solutionPlainLine(groups: List<SolutionGroup>, groupIndex: Int): String {
    if (groupIndex < 0 || groupIndex >= groups.size) return ""
    val parts = mutableListOf<String>()
    for ((name, value) in groups[groupIndex].assigns) {
        val sub = solutionSubscript(groups, groupIndex, name)
        parts.add(if (sub == null) "$name = $value" else "${name}_$sub = $value")
    }
    return displayFunctionAliases(parts.joinToString(", "))
}

// ------------------------------------------------------------------ 解析

private fun outerBraces(s: String): String? {
    if (!s.startsWith("{")) return null
    var depth = 0
    for (i in s.indices) {
        when (s[i]) {
            '{', '[', '(' -> depth++
            '}', ']', ')' -> {
                depth--
                if (depth < 0) return null
                if (depth == 0 && i != s.length - 1) return null
            }
        }
    }
    if (depth != 0) return null
    return s.substring(1, s.length - 1).trim()
}

private fun balanced(s: String): Boolean {
    var depth = 0
    for (c in s) {
        when (c) {
            '{', '[', '(' -> depth++
            '}', ']', ')' -> {
                depth--
                if (depth < 0) return false
            }
        }
    }
    return depth == 0
}

private fun splitTopLevel(s: String): List<String>? {
    val out = mutableListOf<String>()
    var depth = 0
    var start = 0
    for (i in s.indices) {
        val c = s[i]
        if (c == '{' || c == '[' || c == '(') {
            depth++
        } else if (c == '}' || c == ']' || c == ')') {
            depth--
            if (depth < 0) return null
        } else if (c == ',' && depth == 0) {
            out.add(s.substring(start, i).trim())
            start = i + 1
        }
    }
    if (depth != 0) return null
    out.add(s.substring(start).trim())
    return out
}

private fun indexOfTopLevelArrow(s: String): Int {
    var depth = 0
    var i = 0
    while (i + 1 < s.length) {
        val c = s[i]
        if (c == '{' || c == '[' || c == '(') {
            depth++
        } else if (c == '}' || c == ']' || c == ')') {
            depth--
        } else if (depth == 0 && c == '-' && s[i + 1] == '>') {
            return i
        }
        i++
    }
    return -1
}

private fun parseRules(s: String): List<Pair<String, String>>? {
    val items = splitTopLevel(s)
    if (items.isNullOrEmpty()) return null
    val out = mutableListOf<Pair<String, String>>()
    for (item in items) {
        out.add(parseRule(item) ?: return null)
    }
    return out
}

private fun parseRule(s: String): Pair<String, String>? {
    val t = s.trim()
    if (t.isEmpty()) return null
    val at = indexOfTopLevelArrow(t)
    if (at < 0) return null
    val name = t.substring(0, at).trim()
    val value = t.substring(at + 2).trim()
    if (!varName.matches(name)) return null
    if (value.isEmpty()) return null
    if (indexOfTopLevelArrow(value) >= 0) return null
    if (!balanced(value)) return null
    return name to value
}

// ------------------------------------------------------------------ 值 → TeX

fun symjaValueToTex(value: String): String? = TexWriter(value).parse()

private class TexWriter(private val src: String) {

    private var i = 0

    private fun ws() {
        while (i < src.length && (src[i] == ' ' || src[i] == '\t' || src[i] == '\n' || src[i] == '\r')) i++
    }

    fun parse(): String? {
        val out = expr() ?: return null
        ws()
        if (i < src.length) return null
        return out
    }

    private fun expr(): String? {
        var left = term() ?: return null
        while (true) {
            ws()
            if (i >= src.length) break
            val c = src[i]
            if (c != '+' && c != '-') break
            i++
            val right = term() ?: return null
            left = "$left$c$right"
        }
        return left
    }

    private fun term(): String? {
        val parts = mutableListOf<String>()
        val ops = mutableListOf<Char>()
        parts.add(factor() ?: return null)
        while (true) {
            ws()
            if (i >= src.length) break
            val c = src[i]
            if (c != '*' && c != '/') break
            i++
            parts.add(factor() ?: return null)
            ops.add(c)
        }
        if (!ops.contains('/')) {
            return if (parts.size == 1) parts[0] else parts.joinToString(" \\cdot ")
        }
        var sign = ""
        var acc = parts[0]
        if (acc.startsWith("-")) {
            sign = "-"
            acc = acc.substring(1)
        }
        for (k in ops.indices) {
            acc = if (ops[k] == '/') {
                "\\frac{$acc}{${parts[k + 1]}}"
            } else {
                "$acc \\cdot ${parts[k + 1]}"
            }
        }
        return "$sign$acc"
    }

    private fun factor(): String? {
        ws()
        if (i < src.length && src[i] == '-') {
            i++
            val f = factor() ?: return null
            return "-$f"
        }
        if (i < src.length && src[i] == '+') {
            i++
            return factor()
        }
        var base = atom() ?: return null
        ws()
        if (i < src.length && src[i] == '^') {
            i++
            val e = factor() ?: return null
            base = "$base^{$e}"
        }
        return base
    }

    private fun atom(): String? {
        ws()
        if (i >= src.length) return null
        val c = src[i]

        if (c == '(' || c == '{') {
            val close = matching(c, if (c == '(') ')' else '}')
            if (close < 0) return null
            val inner = TexWriter(src.substring(i + 1, close)).parse() ?: return null
            i = close + 1
            return if (c == '(') "($inner)" else "\\{$inner\\}"
        }

        if (isDigit(c)) {
            val start = i
            while (i < src.length && (isDigit(src[i]) || src[i] == '.')) i++
            return src.substring(start, i)
        }

        if (isLetter(c)) {
            val start = i
            while (i < src.length &&
                (isLetter(src[i]) || isDigit(src[i]) || src[i] == '_')
            ) i++
            val name = src.substring(start, i)
            if (name.contains('_')) return null
            ws()
            if (i < src.length && (src[i] == '[' || src[i] == '(')) {
                val open = src[i]
                val left = if (open == '[') "\\left[" else "\\left("
                val right = if (open == '[') "\\right]" else "\\right)"
                val close = matching(open, if (open == '[') ']' else ')')
                if (close < 0) return null
                val args = splitTopLevel(src.substring(i + 1, close)) ?: return null
                if (args.size == 1 && args[0].isEmpty()) return null
                i = close + 1
                val texArgs = mutableListOf<String>()
                for (a in args) {
                    texArgs.add(TexWriter(a).parse() ?: return null)
                }
                // 批次 83：键面/输入是新 Giac 小写名（sqrt/surd/abs），旧存档仍是大写，
                // 两种都认；此前只认 Sqrt，历史预览把 sqrt(2)/surd(8, 3) 画成 \mathrm{...}。
                if ((name == "Sqrt" || name == "sqrt") && texArgs.size == 1) {
                    return "\\sqrt{${texArgs[0]}}"
                }
                if ((name == "Surd" || name == "surd") && texArgs.size == 2) {
                    return "\\sqrt[${texArgs[1]}]{${texArgs[0]}}"
                }
                if ((name == "Abs" || name == "abs") && texArgs.size == 1) {
                    return "\\left|${texArgs[0]}\\right|"
                }
                // 批次 85：TeX 与纯文本同源显示别名（log→ln、log10→lg、binomial→C、perm→P）；
                // 单参数 log 才是自然对数，log(x, 10) 保持 log。
                val displayName = displayFunctionName(name, args.size)
                return "\\mathrm{$displayName}$left${texArgs.joinToString(", ")}$right"
            }
            return symbol(name)
        }

        return null
    }

    private fun symbol(name: String): String = when (name) {
        "Pi" -> "\\pi"
        "Infinity" -> "\\infty"
        "I" -> "\\mathrm{i}"
        "E" -> "\\mathrm{e}"
        else -> name
    }

    private fun matching(open: Char, close: Char): Int {
        var depth = 0
        var k = i
        while (k < src.length) {
            val c = src[k]
            if (c == open) {
                depth++
            } else if (c == close) {
                depth--
                if (depth == 0) return k
            }
            k++
        }
        return -1
    }

    private fun isDigit(c: Char) = c in '0'..'9'

    private fun isLetter(c: Char) = c in 'A'..'Z' || c in 'a'..'z'
}
