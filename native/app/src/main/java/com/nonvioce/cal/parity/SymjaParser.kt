package com.nonvioce.cal.parity

/**
 * `lib/expr_parse.dart` 的 Kotlin 对照实现 —— **legacy / parity 专用**（批次 76 标注）。
 *
 * 运行时输入走 [ExprDoc]（Giac 语法：小写函数名 + 圆括号调用 + `=` 方程 + `:=` 赋值）；
 * 本解析器只服务 `ParityGoldenTest` 的旧 golden 用例（`Sin[x]`、`Solve[...]`、`==`、`->`），
 * 新用例请使用 Giac 语法。只解析一个明确子集；不认识就报错，绝不猜；行为以 Dart 版为准。
 */
class ExprParseException(val reason: String, val position: Int) :
    Exception(if (position >= 0) "第 ${position + 1} 个字符：$reason" else reason)

object SymjaParser {
    fun parse(source: String): Seq = Parser(source).parse()
}

private class Parser(private val src: String) {

    private var i = 0

    private val eof: Boolean get() = i >= src.length
    private val cur: Char get() = src[i]

    private fun ws() {
        while (!eof && (cur == ' ' || cur == '\t' || cur == '\n' || cur == '\r')) i++
    }

    private fun expect(ch: Char) {
        ws()
        if (eof) throw ExprParseException("表达式不完整，缺少「$ch」", i)
        if (cur != ch) throw ExprParseException("期望「$ch」，实际是「$cur」", i)
        i++
    }

    fun parse(): Seq {
        val seq = Seq(expr())
        ws()
        if (!eof) throw ExprParseException("多余的内容「${src.substring(i)}」", i)
        return seq
    }

    // ---------------------------------------------------------------- 加减层

    private fun expr(): MutableList<Node> {
        val out = mutableListOf<Node>()
        out.addAll(term())
        while (true) {
            ws()
            if (eof) break
            if (src.startsWith("->", i)) {
                i += 2
                out.add(Lit("->"))
                out.addAll(term())
            } else if (src.startsWith("==", i)) {
                i += 2
                out.add(Lit("=="))
                out.addAll(term())
            } else if (src.startsWith(":=", i)) {
                i += 2
                out.add(Lit(":="))
                out.addAll(term())
            } else if (cur == '+' || cur == '-') {
                out.add(Lit(cur.toString()))
                i++
                out.addAll(term())
            } else {
                break
            }
        }
        return out
    }

    // ---------------------------------------------------------------- 乘除层

    private fun term(): MutableList<Node> {
        var out = mutableListOf<Node>()
        out.addAll(unary())
        while (true) {
            ws()
            if (eof) break
            if (cur == '*') {
                i++
                out.add(Lit("*"))
                out.addAll(unary())
            } else if (cur == '/') {
                i++
                out = mutableListOf<Node>(Frac(Seq(out), Seq(unary())))
            } else if (startsValue(cur)) {
                out.addAll(unary())
            } else {
                break
            }
        }
        return out
    }

    private fun startsValue(c: Char): Boolean =
        isDigit(c) || c == '.' || isIdentStart(c) || c == '(' || c == '{'

    // ---------------------------------------------------------------- 一元 / 幂

    private fun unary(): MutableList<Node> {
        ws()
        if (eof) throw ExprParseException("表达式不完整", i)
        if (cur == '-') {
            i++
            val out = mutableListOf<Node>(Lit("-"))
            out.addAll(unary())
            return out
        }
        if (cur == '+') {
            i++
            return unary()
        }
        return power()
    }

    private fun power(): MutableList<Node> {
        val base = primary()
        ws()
        if (!eof && cur == '^') {
            i++
            val exp = unary()
            return mutableListOf(Pow(Seq(base), Seq(exp)))
        }
        return base
    }

    // ---------------------------------------------------------------- 原子

    private fun primary(): MutableList<Node> {
        ws()
        if (eof) throw ExprParseException("表达式不完整", i)
        val c = cur

        if (c == '(') {
            i++
            val inner = expr()
            expect(')')
            return mutableListOf(Group(Seq(inner)))
        }

        if (c == '{') {
            i++
            val inner = mutableListOf<Node>()
            ws()
            if (!eof && cur != '}') {
                while (true) {
                    if (inner.isNotEmpty()) inner.add(Lit(", "))
                    inner.addAll(expr())
                    ws()
                    if (!eof && cur == ',') {
                        i++
                        continue
                    }
                    break
                }
            }
            expect('}')
            return mutableListOf(Brace(Seq(inner)))
        }

        if (isDigit(c) || c == '.') return mutableListOf(Lit(number()))

        if (c == '%') {
            i++
            return mutableListOf(Lit("ans", display = "ans"))
        }

        if (isIdentStart(c)) {
            val name = ident()
            ws()
            if (!eof && cur == '[') {
                i++
                val args = args()
                expect(']')
                val big = tryBigOp(name, args)
                return mutableListOf(big ?: Func(name, args))
            }
            return mutableListOf(Lit(name))
        }

        throw ExprParseException("看不懂的字符「$c」", i)
    }

    private fun tryBigOp(name: String, args: MutableList<Seq>): Node? {
        if (args.size != 2) return null

        if (name == "Limit") {
            val parts = splitTopLevel(args[1], "->") ?: return null
            return BigOp(
                kind = "Limit",
                body = args[0],
                variable = parts[0],
                lower = parts[1],
                upper = Seq(),
            )
        }

        if (name != "Integrate" && name != "Sum" && name != "Product") return null

        val second = args[1]
        if (second.children.size != 1 || second.children[0] !is Brace) {
            return BigOp(
                kind = name,
                body = args[0],
                variable = second,
                lower = Seq(),
                upper = Seq(),
            )
        }

        val inner = (second.children[0] as Brace).inner
        val parts = splitTopLevel(inner, ",")
        if (parts == null || parts.size != 3) return null
        return BigOp(
            kind = name,
            body = args[0],
            variable = parts[0],
            lower = parts[1],
            upper = parts[2],
        )
    }

    private fun splitTopLevel(seq: Seq, sep: String): MutableList<Seq>? {
        val hits = mutableListOf<Int>()
        for (k in seq.children.indices) {
            val child = seq.children[k]
            if (child is Lit && (child.text == sep || child.text == "$sep ")) hits.add(k)
        }
        if (hits.isEmpty()) return null
        if (hits.size == 1 && sep == "->") {
            val k = hits[0]
            return mutableListOf(
                Seq(seq.children.subList(0, k).toMutableList()),
                Seq(seq.children.subList(k + 1, seq.children.size).toMutableList()),
            )
        }
        if (sep != ",") return null

        val out = mutableListOf<Seq>()
        var start = 0
        for (k in hits) {
            out.add(Seq(seq.children.subList(start, k).toMutableList()))
            start = k + 1
        }
        out.add(Seq(seq.children.subList(start, seq.children.size).toMutableList()))
        return out
    }

    private fun args(): MutableList<Seq> {
        val out = mutableListOf<Seq>()
        ws()
        if (!eof && cur == ']') return out

        while (true) {
            val nodes = expr()
            val isNull = nodes.size == 1 &&
                nodes[0] is Lit &&
                (nodes[0] as Lit).text == "Null"
            out.add(if (isNull) Seq() else Seq(nodes))

            ws()
            if (!eof && cur == ',') {
                i++
                continue
            }
            break
        }
        return out
    }

    private fun number(): String {
        val start = i
        while (!eof && (isDigit(cur) || cur == '.')) i++
        if (!eof && (cur == 'e' || cur == 'E')) {
            var k = i + 1
            if (k < src.length && (src[k] == '+' || src[k] == '-')) k++
            if (k < src.length && isDigit(src[k])) {
                i = k
                while (!eof && isDigit(cur)) i++
            }
        }
        return src.substring(start, i)
    }

    private fun ident(): String {
        val start = i
        while (!eof && isIdentPart(cur)) i++
        return src.substring(start, i)
    }
}

private fun isDigit(c: Char): Boolean = c in '0'..'9'

private fun isLetter(c: Char): Boolean =
    c in 'A'..'Z' || c in 'a'..'z' || c == '√'

private fun isIdentStart(c: Char): Boolean = isLetter(c) || c == '_' || c == '$'

private fun isIdentPart(c: Char): Boolean =
    isLetter(c) || isDigit(c) || c == '_' || c == '$'
