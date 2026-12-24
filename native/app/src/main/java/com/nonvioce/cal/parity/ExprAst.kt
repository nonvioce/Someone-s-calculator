package com.nonvioce.cal.parity

/**
 * 与 `lib/expr_node.dart` 一一对应的表达式树 + Giac 序列化（批次 60）。
 *
 * 这是 parity 基线：Dart 侧生成 golden JSON（同步输出 Giac 语法），Kotlin 侧用同一套规则序列化后逐条断言。
 */
sealed class Node

class Lit(val text: String, val display: String? = null) : Node()

class Func(val name: String, val args: MutableList<Seq>) : Node()

class Frac(var num: Seq, var den: Seq) : Node()

class Pow(var base: Seq, var exp: Seq) : Node()

class Group(val inner: Seq) : Node()

class Brace(val inner: Seq) : Node()

class BigOp(
    val kind: String,
    var body: Seq,
    var variable: Seq,
    var lower: Seq,
    var upper: Seq,
) : Node() {
    val needsUpper: Boolean get() = kind != "Limit" && kind != "limit"
}

class Postfix(var operand: Seq, val op: String = "!") : Node()

class Seq(val children: MutableList<Node> = mutableListOf())

/**
 * E 键写入的 `2E3` / `1.5E-4` 是编辑器显示字面量。
 * 送进 Giac 前统一改写为 `2*10^(3)` / `1.5*10^(-4)`，保持精确整数值并兼容 Giac 解析。
 * 只匹配完整指数（E/e 后带至少一位数字），不碰独立的 `E` 常量。
 */
object SymjaScientific {
    private val SCIENTIFIC_LITERAL =
        Regex("(?<![A-Za-z0-9_.])((?:\\d+(?:\\.\\d+)?|\\.\\d+))[Ee]([+-]?\\d+)")

    fun normalize(expr: String): String =
        SCIENTIFIC_LITERAL.replace(expr) { m ->
            val exponent = m.groupValues[2]
            "${m.groupValues[1]}*10^($exponent)"
        }
}

/** 批次 60：把表达式 AST 序列化为 Giac 语法（函数调用用 `()`，函数名小写）。 */
object GiacSerializer {

    private val wordChar = Regex("[A-Za-z0-9_]")
    private val pureNumber = Regex("^[0-9.]+$")

    fun giacOf(seq: Seq): String = serializeSeq(seq)

    fun serializeSeq(seq: Seq): String {
        if (seq.children.isEmpty()) return "Null"
        val parts = seq.children.map { serialize(it) }
        val sb = StringBuilder()
        for (k in parts.indices) {
            if (k > 0) sb.append(joiner(parts[k - 1], parts[k]))
            sb.append(parts[k])
        }
        return sb.toString()
    }

    fun serialize(node: Node): String = when (node) {
        is Lit -> giacLiteralText(node.text)
        is Func -> "${giacFunctionName(node.name)}(${node.args.joinToString(", ") { serializeSeq(it) }})"
        is Frac -> "${grouped(serializeSeq(node.num))}/${grouped(serializeSeq(node.den))}"
        is Pow -> "${grouped(serializeSeq(node.base))}^${grouped(serializeSeq(node.exp))}"
        is Group -> "(${serializeSeq(node.inner)})"
        // Giac `{...}` 是集合；花括号键/矩阵行对应 Giac 列表/矩阵 `[...]`：
        // 单个 `{1,2}` → `[1,2]`，2×2 模板 `{{1,2},{3,4}}` → `[[1,2],[3,4]]`。
        is Brace -> "[${serializeSeq(node.inner)}]"
        is BigOp -> serializeBigOp(node)
        is Postfix -> "${grouped(serializeSeq(node.operand))}${node.op}"
    }

    private fun serializeBigOp(b: BigOp): String {
        val body = serializeSeq(b.body)
        val variable = serializeSeq(b.variable)
        if (b.kind == "Limit" || b.kind == "limit") {
            val to = serializeSeq(b.lower)
            return "limit($body, $variable, $to)"
        }
        val kind = giacFunctionName(b.kind)
        if (b.lower.children.isEmpty() && b.upper.children.isEmpty()) {
            return "$kind($body, $variable)"
        }
        val lo = serializeSeq(b.lower)
        val hi = serializeSeq(b.upper)
        return "$kind($body, $variable, $lo, $hi)"
    }

    /**
     * 相邻两段之间补乘号：`xy` 在 Giac 里是一个符号，不是 x*y；纯数字左边除外（`2x`）。
     */
    private fun joiner(left: String, right: String): String {
        if (left.isEmpty() || right.isEmpty()) return ""
        if (!wordChar.containsMatchIn(left.last().toString())) return ""
        if (!wordChar.containsMatchIn(right.first().toString())) return ""
        if (pureNumber.matches(left)) return ""
        return "*"
    }

    private fun grouped(s: String): String {
        if (s.isEmpty()) return s
        if (isFullyParenthesized(s)) return s
        if (isSimpleTerm(s)) return s
        return "($s)"
    }

    private fun isFullyParenthesized(s: String): Boolean {
        if (!s.startsWith("(") || !s.endsWith(")")) return false
        var depth = 0
        for (i in s.indices) {
            when (s[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i == s.length - 1
                }
            }
        }
        return false
    }

    private fun isSimpleTerm(s: String): Boolean {
        var depth = 0
        for (i in s.indices) {
            val c = s[i]
            if (c == '(' || c == '[' || c == '{') {
                depth++
            } else if (c == ')' || c == ']' || c == '}') {
                depth--
            } else if (depth == 0 && (c == '+' || c == '-' || c == '*' || c == '/' || c == '^')) {
                // 开头的正负号是正负号，不是顶层运算符。
                if (i == 0 && (c == '-' || c == '+')) continue
                return false
            }
        }
        return true
    }
}

/** 兼容旧名字（批次 60 起委托给 GiacSerializer）。 */
object SymjaSerializer {
    fun symjaOf(seq: Seq): String = GiacSerializer.giacOf(seq)
    fun serializeSeq(seq: Seq): String = GiacSerializer.serializeSeq(seq)
    fun serialize(node: Node): String = GiacSerializer.serialize(node)
}
