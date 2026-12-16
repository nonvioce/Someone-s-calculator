package com.nonvioce.cal.parity

/**
 * 与 `lib/expr_node.dart` 一一对应的表达式树 + Symja 序列化。
 *
 * 这是 parity 基线：Dart 侧生成 golden JSON，Kotlin 侧用同一套规则序列化后逐条断言。
 * 任何"看起来更合理"的本地改写都不允许 —— 一致性优先于个人偏好。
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
    val needsUpper: Boolean get() = kind != "Limit"
}

class Postfix(var operand: Seq, val op: String = "!") : Node()

class Seq(val children: MutableList<Node> = mutableListOf())

/**
 * E 键写入的 `2E3` / `1.5E-4` 是编辑器显示字面量，但 Symja 解析器会把 `2E3`
 * 当成 `2*e3`（实测 `ArgumentTypeException: Expression "2*e3" ...`）。
 * 真正送进 Symja 前统一改写为 Mathematica 科学计数法 `2*^3` / `1.5*^-4`。
 * 只匹配完整指数（E/e 后带至少一位数字），不碰独立的 `E` 常量。
 */
object SymjaScientific {
    private val SCIENTIFIC_LITERAL =
        Regex("(?<![A-Za-z0-9_.])((?:\\d+(?:\\.\\d+)?|\\.\\d+))[Ee]([+-]?\\d+)")

    fun normalize(expr: String): String =
        SCIENTIFIC_LITERAL.replace(expr) { m -> "${m.groupValues[1]}*^${m.groupValues[2]}" }
}

object SymjaSerializer {

    private val wordChar = Regex("[A-Za-z0-9_]")
    private val pureNumber = Regex("^[0-9.]+$")

    fun symjaOf(seq: Seq): String = serializeSeq(seq)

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
        is Lit -> node.text
        is Func -> "${node.name}[${node.args.joinToString(", ") { serializeSeq(it) }}]"
        is Frac -> "${grouped(serializeSeq(node.num))}/${grouped(serializeSeq(node.den))}"
        is Pow -> "${grouped(serializeSeq(node.base))}^${grouped(serializeSeq(node.exp))}"
        is Group -> "(${serializeSeq(node.inner)})"
        is Brace -> "{${serializeSeq(node.inner)}}"
        is BigOp -> serializeBigOp(node)
        is Postfix -> "${grouped(serializeSeq(node.operand))}${node.op}"
    }

    private fun serializeBigOp(b: BigOp): String {
        val body = serializeSeq(b.body)
        val variable = serializeSeq(b.variable)
        if (b.kind == "Limit") {
            val to = serializeSeq(b.lower)
            return "Limit[$body, $variable -> $to]"
        }
        if (b.lower.children.isEmpty() && b.upper.children.isEmpty()) {
            return "${b.kind}[$body, $variable]"
        }
        val lo = serializeSeq(b.lower)
        val hi = serializeSeq(b.upper)
        return "${b.kind}[$body, {$variable, $lo, $hi}]"
    }

    /**
     * 相邻两段之间补乘号：`xy` 在 Symja 里是一个符号，不是 x*y；纯数字左边除外（`2x`）。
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
