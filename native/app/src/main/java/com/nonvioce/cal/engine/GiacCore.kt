package com.nonvioce.cal.engine

import com.nonvioce.cal.parity.giacFunctionName
import com.nonvioce.cal.parity.giacLiteralText

/** Giac 求值/解析失败的统一异常（消息可直接展示给用户）。 */
class GiacException(message: String) : Exception(message)

/**
 * 批次 60：Giac 引擎核心（运行在 SymjaEvalPool 唯一 worker 线程上）。
 *
 * 新输入由前端直接生成 Giac 语法（小写函数名、`name(args)`、`=` 方程、`:=` 赋值），
 * 原样交给 Giac。`normalizeExpression` 里的 Mathematica 风格归一
 * （`Sin[x]` → `sin(x)`、`==` → `=`、顶层 `a = 1` → `a := 1`、`N[..]` → `evalf(..)`）
 * **仅保留用于旧存档 / Flutter 历史兼容**（批次 73 审计项 8），不用于新输入路径。
 * 会话变量由 C++ 侧持久 `giac::context` 维护。
 */
object GiacCore {

    private val ASSIGN = Regex("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*=(?!=)\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)

    /** 批次 89：新前端直接产出的 `name := rhs`（ASSIGN 只认单 `=`，此前会漏进会话定义）。 */
    private val ASSIGN_COLON =
        Regex("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*:=\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val FUNC_DEF =
        Regex("^\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*\\(([^()]*)\\)\\s*:?=\\s*(.+)$", RegexOption.DOT_MATCHES_ALL)
    private val CLEAR_VAR = Regex("^\\s*Clear\\[\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*]\\s*$")
    private val CLEAR_ALL = Regex("^\\s*ClearAll\\[.*]\\s*$")

    /** 批次 89：`purge(a)` / `purge(a, b)` 也要清会话定义表，否则插件内部辅助函数会被导出回灌。 */
    private val PURGE_VARS = Regex("^\\s*purge\\s*\\(([^()]*)\\)\\s*$")
    private val IDENT = Regex("^[A-Za-z_][A-Za-z0-9_]*$")
    private val IDENT_BEFORE_BRACKET = Regex("([A-Za-z_][A-Za-z0-9_]*)\\s*\\[")
    private val MAX_SESSION_CHARS = 1_000_000

    /** 顶层会话定义（用于 exportDefs / importDefs；Giac 上下文本身已持久保存值）。 */
    private val rawDefs = LinkedHashMap<String, String>()
    private var totalChars = 0

    fun evaluateExact(rawInput: String): String {
        val raw = rawInput.trim()
        if (raw.isEmpty()) throw GiacException("表达式为空")

        if (CLEAR_ALL.matches(raw)) {
            clearAll()
            return "Null"
        }
        CLEAR_VAR.matchEntire(raw)?.let {
            clearVariable(it.groupValues[1])
            return "Null"
        }
        PURGE_VARS.matchEntire(raw)?.let { m ->
            val names = m.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isNotEmpty() && names.all { IDENT.matches(it) }) {
                // 批次 90：无论 Giac 是否报错都要清会话定义表——未定义符号的 purge 可能返回 ERROR，
                // 若只在成功时清理，插件内部辅助函数会残留并被导出回灌。
                try {
                    return nativeEval(raw)
                } finally {
                    for (n in names) forgetDef(n)
                }
            }
        }
        FUNC_DEF.matchEntire(raw)?.let { m ->
            val name = m.groupValues[1]
            val params = m.groupValues[2]
            val body = normalizeExpression(m.groupValues[3].trim())
            val line = "$name($params) := $body"
            rememberDef(name, line)
            return nativeEval(line)
        }
        ASSIGN_COLON.matchEntire(raw)?.let { m ->
            // 已是 Giac 原生语法，右值不再走 legacy 归一（避免把 `x==y` 改成方程）。
            val name = m.groupValues[1]
            val line = "$name := ${m.groupValues[2].trim()}"
            rememberDef(name, line)
            return nativeEval(line)
        }
        ASSIGN.matchEntire(raw)?.let { m ->
            val name = m.groupValues[1]
            val rhs = normalizeExpression(m.groupValues[2].trim())
            val line = "$name := $rhs"
            rememberDef(name, line)
            return nativeEval(line)
        }
        return nativeEval(normalizeExpression(raw))
    }

    /** 对已经是 Giac 语法的表达式直接 evalf（近似第二段）。 */
    fun evalfExpression(expr: String, digits: Int): String {
        val cleaned = expr.trim()
        if (cleaned.isEmpty()) throw GiacException("表达式为空")
        val out = GiacNative.nativeEvalf(cleaned, digits)
        if (out.startsWith("ERROR:")) throw GiacException(out.removePrefix("ERROR:").trim())
        return out
    }

    /** 结果表达式的 TeX（失败返回 null，不抛异常）。 */
    fun latexOf(expr: String): String? {
        val cleaned = expr.trim()
        if (cleaned.isEmpty() || cleaned.startsWith("ERROR") ||
            cleaned.startsWith("list[") || cleaned.startsWith("{")
        ) {
            return null
        }
        return try {
            val out = GiacNative.nativeLatex(cleaned)
            if (out.startsWith("ERROR")) null else out
        } catch (_: Throwable) {
            null
        }
    }

    fun clearVariable(name: String): Unit {
        try {
            val out = GiacNative.nativeClearVar(name)
            if (out.startsWith("ERROR:")) throw GiacException(out.removePrefix("ERROR:").trim())
        } finally {
            // 批次 94：无论 JNI 是否报错都要清会话定义表——失败的删除若残留，会被导出并在下次启动回灌。
            forgetDef(name)
        }
    }

    fun clearAll() {
        GiacNative.nativeReset()
        rawDefs.clear()
        totalChars = 0
    }

    fun variables(): List<Pair<String, String>> {
        val raw = GiacNative.nativeVariables().trim()
        if (raw.isEmpty() || raw.startsWith("ERROR:")) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val at = line.indexOf(" = ")
                if (at <= 0) null else line.substring(0, at).trim() to line.substring(at + 3).trim()
            }
            .sortedBy { it.first }
            .toList()
    }

    fun exportDefs(): List<String> = rawDefs.values.toList()

    fun importDefs(defs: List<String>): Pair<Int, List<String>> {
        var applied = 0
        val failed = ArrayList<String>()
        for (d in defs) {
            try {
                evaluateExact(d)
                applied++
            } catch (t: Throwable) {
                failed.add("$d  ⟵ ${t.message ?: t.javaClass.simpleName}")
            }
        }
        return applied to failed
    }

    /** 从会话定义表里删掉一个名字（同步修正字符计数）。 */
    private fun forgetDef(name: String) {
        rawDefs.remove(name)?.let { totalChars -= it.length }
    }

    private fun rememberDef(name: String, line: String) {
        val old = rawDefs[name]
        if (old != null) totalChars -= old.length
        if (totalChars + line.length > MAX_SESSION_CHARS) return
        rawDefs[name] = line
        totalChars += line.length
    }

    private fun nativeEval(expr: String): String {
        val out = GiacNative.nativeEval(expr).trim()
        if (out.startsWith("ERROR:")) throw GiacException(out.removePrefix("ERROR:").trim())
        return out
    }

    /** legacy 兼容归一（仅旧存档/Flutter 历史）：旧函数名 + `[]` 调用 → Giac `name(...)`；`==` → `=`。 */
    internal fun normalizeExpression(input: String): String {
        var text = input.trim()
        // 常量名（只做完整词替换，避免误伤函数名/变量名）。
        text = replaceWholeTokens(text, mapOf(
            "Pi" to "pi",
            "Infinity" to "infinity",
            "ComplexInfinity" to "infinity",
            "True" to "true",
            "False" to "false",
        ))
        text = convertLegacyCalls(text)
        // Giac 的方程等号是单个 `=`，旧前端/存档的 `==` 统一改掉。
        text = text.replace("==", "=")
        return text
    }

    private fun replaceWholeTokens(text: String, map: Map<String, String>): String {
        var out = text
        for ((from, to) in map) {
            out = Regex("(?<![A-Za-z0-9_])" + Regex.escape(from) + "(?![A-Za-z0-9_])").replace(out, to)
        }
        return out
    }

    /** 把 `Name[...]` / `Name(...)` 的旧函数名映射成 Giac 名字，`[]` 调用改圆括号。 */
    private fun convertLegacyCalls(text: String): String {
        val sb = StringBuilder(text.length + 8)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isLetter() || c == '_') {
                var j = i + 1
                while (j < text.length && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                val name = text.substring(i, j)
                var k = j
                while (k < text.length && text[k] == ' ') k++
                var opened = false
                var closeCh = ')'
                if (k < text.length && text[k] == '[') {
                    opened = true
                    closeCh = ']'
                } else if (k < text.length && text[k] == '(') {
                    opened = true
                    closeCh = ')'
                }
                val mapped = giacFunctionName(name)
                if (opened && (mapped != name || closeCh == ']')) {
                    // 找到匹配的闭合括号，递归处理内部。
                    var depth = 0
                    var end = -1
                    for (p in k until text.length) {
                        if (text[p] == '[' || text[p] == '(') depth++
                        else if (text[p] == ']' || text[p] == ')') {
                            depth--
                            if (depth == 0) {
                                end = p
                                break
                            }
                        }
                    }
                    if (end > k) {
                        val inner = convertLegacyCalls(text.substring(k + 1, end))
                        sb.append(mapped).append('(').append(inner).append(')')
                        i = end + 1
                        continue
                    }
                }
                sb.append(name)
                i = j
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
