package com.nonvioce.cal.parity

/**
 * Symja 输出 TeX 的一个**显示子集**解析器（不是通用 TeX 引擎）。
 *
 * 支持：分式 \frac、根号 \sqrt（含 \sqrt[n]）、上下标 ^ _、可伸缩定界符
 * \left…\right、大运算符 \int \sum \prod \lim、函数名、希腊字母与常用符号。
 *
 * 明确不支持：矩阵 / 分段等环境（\begin…\end）。遇到就抛
 * [UnsupportedOperationException]，由调用方退回纯文本 —— 宁可显示原文，
 * 也不画一半错的东西。
 */
sealed class TexNode

class TexSeq(val children: MutableList<TexNode> = mutableListOf()) : TexNode()

/** 一段文字。[italic] 由调用方决定：字母变量斜体，数字/符号/函数名正体。 */
class TexText(val text: String, val italic: Boolean, val function: Boolean = false) : TexNode()

class TexFrac(val num: TexSeq, val den: TexSeq) : TexNode()

class TexRoot(val index: TexSeq?, val body: TexSeq) : TexNode()

class TexScript(val base: TexNode, val sub: TexSeq?, val sup: TexSeq?) : TexNode()

class TexDelim(val open: String, val close: String, val body: TexSeq) : TexNode()

class TexBigOp(
    val kind: String,
    val lower: TexSeq?,
    val upper: TexSeq?,
    val body: TexSeq,
) : TexNode()

class TexParser(private val src: String) {

    private var i = 0

    fun parse(): TexSeq {
        val out = parseSeq(null)
        return out
    }

    private fun skipSpaces() {
        while (i < src.length && src[i].isWhitespace()) i++
    }

    /** 当前所在分组的结束符（批次 94）：大运算符 / \left 的 body 要用它，否则组内的 `}` 会被当成错配。 */
    private var currentStop: Char? = null

    /** 已打开的 \left 层数（批次 94）：组内的 \left…\right 仍要在 \right 处收尾。 */
    private var leftDepth = 0

    private fun parseSeq(stop: Char?): TexSeq {
        val saved = currentStop
        currentStop = stop
        try {
            return parseSeqInner(stop)
        } finally {
            currentStop = saved
        }
    }

    private fun parseSeqInner(stop: Char?): TexSeq {
        val out = TexSeq()
        while (i < src.length) {
            if ((stop == null || leftDepth > 0) && lookingAtRight()) return out
            val c = src[i]
            if (stop != null && c == stop) {
                i++
                return out
            }
            if (c == '}' || c == ']' || c == ')') {
                if (stop == c) {
                    i++
                    return out
                }
                // 顶层或错配的结束符：宁可抛出让 TexView 回退纯文本，也不静默截断。
                throw UnsupportedOperationException("不匹配的结束符：$c")
            }
            when (c) {
                '^', '_' -> attachScript(out, isSup = c == '^')
                '{' -> {
                    i++
                    // 批次 32：花括号组作为单个上下标底（{ab}^2 的底是 ab，不是 b）。
                    out.children.add(parseSeq('}'))
                }
                '(' -> {
                    i++
                    // 批次 32：圆括号组整体作为上下标底（(x+1)^2 不把底丢到右括号上）。
                    out.children.add(TexDelim("(", ")", parseSeq(')')))
                }
                '[' -> {
                    i++
                    out.children.add(TexDelim("[", "]", parseSeq(']')))
                }
                '\\' -> parseCommand(out)
                ' ' , '\n', '\t', '\r' -> i++
                '&' -> i++
                else -> {
                    i++
                    out.children.add(TexText(c.toString(), italic = c.isLetter()))
                }
            }
        }
        return out
    }

    private fun attachScript(out: TexSeq, isSup: Boolean) {
        i++
        val arg = parseArg()
        val base = out.children.removeLastOrNull()
        when (base) {
            null -> out.children.addAll(arg.children)
            is TexScript -> out.children.add(
                TexScript(
                    base.base,
                    if (isSup) base.sub else arg,
                    if (isSup) arg else base.sup,
                ),
            )
            else -> out.children.add(
                TexScript(
                    base,
                    if (isSup) null else arg,
                    if (isSup) arg else null,
                ),
            )
        }
    }

    /** 一个参数：`{…}` 整组，或单个字符 / 单条命令。 */
    private fun parseArg(): TexSeq {
        skipSpaces()
        if (i >= src.length) return TexSeq()
        val c = src[i]
        if (c == '{') {
            i++
            return parseSeq('}')
        }
        if (c == '\\') {
            val out = TexSeq()
            parseCommand(out)
            return out
        }
        i++
        return TexSeq(mutableListOf(TexText(c.toString(), italic = c.isLetter())))
    }

    private fun parseRawGroup(): String {
        skipSpaces()
        if (i >= src.length || src[i] != '{') {
            if (i >= src.length) return ""
            val c = src[i]
            i++
            return c.toString()
        }
        i++
        val start = i
        var depth = 1
        val sb = StringBuilder()
        while (i < src.length) {
            val c = src[i]
            when (c) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        i++
                        return sb.toString()
                    }
                }
            }
            sb.append(c)
            i++
        }
        if (start > src.length) return ""
        return sb.toString()
    }

    private fun parseCommand(out: TexSeq) {
        i++ // 跳过反斜杠
        val start = i
        while (i < src.length && src[i].isLetter()) i++
        val name = src.substring(start, i)

        if (name.isEmpty()) {
            if (i >= src.length) return
            val ch = src[i]
            i++
            when (ch) {
                // \, \; \: \! 都是间距命令，不显示字符。
                ',', ';', ':', '!' -> Unit
                '\\' -> out.children.add(TexText(" ", italic = false))
                '{' -> out.children.add(TexText("{", italic = false))
                '}' -> out.children.add(TexText("}", italic = false))
                else -> out.children.add(TexText(ch.toString(), italic = false))
            }
            return
        }

        when (name) {
            "frac", "dfrac", "tfrac" -> {
                val num = parseArg()
                val den = parseArg()
                out.children.add(TexFrac(num, den))
            }
            "sqrt" -> {
                skipSpaces()
                var index: TexSeq? = null
                if (i < src.length && src[i] == '[') {
                    i++
                    index = parseSeq(']')
                }
                out.children.add(TexRoot(index, parseArg()))
            }
            "left" -> parseLeft(out)
            "right" -> {
                // 孤立的 \right：把后面的定界符吃掉。
                skipSpaces()
                if (i < src.length) i++
            }
            "int" -> out.children.add(parseBigOp("Integrate"))
            "sum" -> out.children.add(parseBigOp("Sum"))
            "prod" -> out.children.add(parseBigOp("Product"))
            "lim" -> out.children.add(parseBigOp("Limit"))
            "text", "mathrm", "operatorname", "textrm" -> {
                val raw = parseRawGroup()
                out.children.add(TexText(raw, italic = false, function = name == "operatorname"))
            }
            "sin", "cos", "tan", "cot", "sec", "csc", "log", "ln", "exp",
            "max", "min", "det", "gcd", "arcsin", "arccos", "arctan" ->
                out.children.add(TexText(name, italic = false, function = true))
            else -> {
                val mapped = SYMBOLS[name]
                if (mapped != null) {
                    out.children.add(TexText(mapped, italic = false))
                } else if (name == "begin" || name == "end") {
                    throw UnsupportedOperationException("不支持的 TeX 环境: \\$name")
                } else {
                    // 未知命令：按正体文字原样显示命令名，不让整条结果失效。
                    out.children.add(TexText(name, italic = false))
                }
            }
        }
    }

    private fun parseBigOp(kind: String): TexBigOp {
        var lower: TexSeq? = null
        var upper: TexSeq? = null
        while (true) {
            skipSpaces()
            if (i < src.length && src[i] == '_') {
                i++
                lower = parseArg()
                continue
            }
            if (i < src.length && src[i] == '^') {
                i++
                upper = parseArg()
                continue
            }
            break
        }
        // 大运算符的被作用对象 = 本组剩余内容（批次 94：沿用外层分组的结束符，不再在组内 `}` 处抛错）。
        val body = parseSeq(currentStop)
        return TexBigOp(kind, lower, upper, body)
    }

    private fun lookingAtRight(): Boolean =
        i + 6 <= src.length &&
            src.regionMatches(i, "\\right", 0, 6) &&
            (i + 6 == src.length || !src[i + 6].isLetter())

    private fun parseLeft(out: TexSeq) {
        skipSpaces()
        val open = parseDelimiter()
        leftDepth++
        val body = try {
            parseSeq(currentStop)
        } finally {
            leftDepth--
        }
        val close = if (lookingAtRight()) {
            i += 6
            parseDelimiter()
        } else ""
        out.children.add(TexDelim(open, close, body))
    }

    private fun parseDelimiter(): String {
        skipSpaces()
        if (i >= src.length) return ""
        val c = src[i]
        if (c == '\\') {
            i++
            if (i < src.length && !src[i].isLetter()) {
                val ch = src[i]
                i++
                return when (ch) {
                    '{' -> "{"
                    '}' -> "}"
                    '|' -> "|"
                    else -> ch.toString()
                }
            }
            val start = i
            while (i < src.length && src[i].isLetter()) i++
            val name = src.substring(start, i)
            return when (name) {
                "langle" -> "⟨"
                "rangle" -> "⟩"
                "vert", "|" -> "|"
                "lvert", "rvert" -> "|"
                else -> SYMBOLS[name] ?: ""
            }
        }
        i++
        return if (c == '.') "" else c.toString()
    }

    private companion object {
        val SYMBOLS: Map<String, String> = mapOf(
            "pi" to "π",
            "alpha" to "α",
            "beta" to "β",
            "gamma" to "γ",
            "delta" to "δ",
            "epsilon" to "ε",
            "zeta" to "ζ",
            "eta" to "η",
            "theta" to "θ",
            "lambda" to "λ",
            "mu" to "μ",
            "nu" to "ν",
            "xi" to "ξ",
            "rho" to "ρ",
            "sigma" to "σ",
            "tau" to "τ",
            "phi" to "φ",
            "chi" to "χ",
            "psi" to "ψ",
            "omega" to "ω",
            "Gamma" to "Γ",
            "Delta" to "Δ",
            "Theta" to "Θ",
            "Lambda" to "Λ",
            "Sigma" to "Σ",
            "Pi" to "Π",
            "Omega" to "Ω",
            "infty" to "∞",
            "cdot" to "×",
            "times" to "×",
            "div" to "÷",
            "pm" to "±",
            "mp" to "∓",
            "le" to "≤",
            "leq" to "≤",
            "ge" to "≥",
            "geq" to "≥",
            "ne" to "≠",
            "neq" to "≠",
            "approx" to "≈",
            "equiv" to "≡",
            "to" to "→",
            "rightarrow" to "→",
            "leftarrow" to "←",
            "Rightarrow" to "⇒",
            "partial" to "∂",
            "nabla" to "∇",
            "in" to "∈",
            "notin" to "∉",
            "cup" to "∪",
            "cap" to "∩",
            "subset" to "⊂",
            "emptyset" to "∅",
            "ldots" to "…",
            "dots" to "…",
        )
    }
}
