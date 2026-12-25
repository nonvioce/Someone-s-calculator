package com.nonvioce.cal.parity

import kotlin.math.max
import kotlin.math.min

/**
 * `lib/math_layout.dart` / `lib/expr_editor.dart` 的纯 Kotlin 排版层。
 *
 * 只做「量」和「摆」，不碰 Android：
 *  · 每个盒子先算 width / ascent / descent，父级按**基线对齐**摆放孩子；
 *  · 绘制内容用 [Ink] 描述（相对盒子左上角），由 ui 层的 Canvas 解释；
 *  · 文字度量由 [GlyphMeasurer] 注入 —— JVM 单测用假实现，真机用 Paint。
 *
 * 这样命中测试、光标位置、分式/根号/大运算符的几何都能脱离 Android 单测。
 */

// ---------------------------------------------------------------------- 度量

data class MathMetrics(
    val width: Float,
    val ascent: Float,
    val descent: Float,
) {
    val height: Float get() = ascent + descent

    companion object {
        fun space(width: Float) = MathMetrics(width, 0f, 0f)
    }
}

/** 文字度量接口。实现方负责与真正渲染时用的字号/字形完全一致。 */
interface GlyphMeasurer {
    fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics
}

// ------------------------------------------------------------ 原子与间距

enum class MathAtom { ORD, BIN, REL, PUNCT, OPEN, CLOSE, BIG_OP }

object MathSpace {
    const val THIN = 0.167f
    const val MEDIUM = 0.222f
    const val THICK = 0.278f
    const val LIMIT_GAP = 0.18f
    const val FRACTION_GAP = 0.16f
    const val AXIS = 0.25f
}

/**
 * 大运算符（∫ / ∑ / ∏）显示字形。
 * 批次 78：键面 payload 已是 Giac 小写名（integrate/sum/product），
 * 这里统一按小写比较，大小写旧名（Integrate/Sum/Product）仍兼容。
 */
fun bigOpGlyph(kind: String): String = when (kind.lowercase()) {
    "integrate" -> "∫"
    "product" -> "∏"
    else -> "∑"
}

/** 大运算符类别归一：兼容旧的 Mathematica 大写名与 Giac 小写名。 */
fun bigOpKind(kind: String): String = kind.lowercase()

/** 行首的二元运算符实际是正负号；跟在运算符/关系符/左括号/逗号后面同理。 */
fun effectiveAtom(atom: MathAtom, previous: MathAtom?): MathAtom {
    if (atom != MathAtom.BIN) return atom
    if (previous == null) return MathAtom.ORD
    return when (previous) {
        MathAtom.BIN, MathAtom.REL, MathAtom.OPEN, MathAtom.PUNCT -> MathAtom.ORD
        else -> MathAtom.BIN
    }
}

/** 两个相邻原子之间的空隙（em）。与 Dart 版逐分支一致。 */
fun spaceBetween(left: MathAtom, right: MathAtom): Float {
    if (left == MathAtom.OPEN || right == MathAtom.CLOSE) return 0f
    if (left == MathAtom.PUNCT) return MathSpace.THIN

    return when (left) {
        MathAtom.ORD, MathAtom.BIG_OP -> when (right) {
            MathAtom.BIN -> MathSpace.MEDIUM
            MathAtom.REL -> MathSpace.THICK
            MathAtom.BIG_OP -> MathSpace.THIN
            else -> 0f
        }
        MathAtom.BIN -> if (right == MathAtom.REL) 0f else MathSpace.MEDIUM
        MathAtom.REL -> if (right == MathAtom.REL) 0f else MathSpace.THICK
        MathAtom.CLOSE -> when (right) {
            MathAtom.BIN -> MathSpace.MEDIUM
            MathAtom.REL -> MathSpace.THICK
            else -> 0f
        }
        MathAtom.OPEN, MathAtom.PUNCT -> 0f
    }
}

// ------------------------------------------------------------------ 绘画描述

sealed class PathCmd {
    data class Move(val x: Float, val y: Float) : PathCmd()
    data class Line(val x: Float, val y: Float) : PathCmd()
    data class Quad(val cx: Float, val cy: Float, val x: Float, val y: Float) : PathCmd()
}

/** 盒子里的墨水。坐标相对盒子左上角；文字 [baseline] 是基线相对顶部的距离。 */
sealed class Ink {
    data class Text(
        val text: String,
        val size: Float,
        val italic: Boolean,
        val serif: Boolean,
        val color: Int,
        val baseline: Float,
    ) : Ink()

    data class FillRect(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val color: Int,
    ) : Ink()

    data class StrokeRect(
        val x: Float,
        val y: Float,
        val w: Float,
        val h: Float,
        val strokeWidth: Float,
        val color: Int,
        val radius: Float = 0f,
    ) : Ink()

    data class StrokePath(
        val commands: List<PathCmd>,
        val strokeWidth: Float,
        val color: Int,
    ) : Ink()
}

/** 一个排版好的盒子。墨水先画，孩子按 [Placed] 的偏移后画。 */
class MathBox(
    val metrics: MathMetrics,
    val ink: Ink? = null,
    val children: List<Placed> = emptyList(),
    val tag: Any? = null,
)

class Placed(val dx: Float, val dy: Float, val box: MathBox)

class FlowItem(
    val box: MathBox,
    val atom: MathAtom? = MathAtom.ORD,
    val raise: Float = 0f,
    val spaceBefore: Float = 0f,
    val spaceAfter: Float = 0f,
)

// ------------------------------------------------------------------ 水平流

private fun gapAt(atoms: List<MathAtom?>, i: Int): Float {
    if (i == 0) return 0f

    fun nearest(from: Int, step: Int): MathAtom? {
        var k = from
        while (k >= 0 && k < atoms.size) {
            if (atoms[k] != null) return atoms[k]
            k += step
        }
        return null
    }

    val here = atoms[i]
    if (here != null) {
        if (atoms[i - 1] == null) return 0f
        return spaceBetween(atoms[i - 1]!!, here)
    }
    if (atoms[i - 1] == null) return 0f
    val left = nearest(i - 1, -1) ?: return 0f
    val right = nearest(i + 1, 1) ?: return 0f
    return spaceBetween(left, right)
}

/** 水平序列：所有孩子压在同一条基线上，按原子间距表插空隙。 */
fun flowOf(items: List<FlowItem>, em: Float): MathBox {
    if (items.isEmpty()) return MathBox(MathMetrics.space(0f))

    val atoms = ArrayList<MathAtom?>(items.size)
    var ascent = 0f
    var descent = 0f
    for (item in items) {
        var previous: MathAtom? = null
        for (k in atoms.indices.reversed()) {
            if (atoms[k] != null) {
                previous = atoms[k]
                break
            }
        }
        atoms.add(item.atom?.let { effectiveAtom(it, previous) })
        ascent = max(ascent, item.box.metrics.ascent + item.raise)
        descent = max(descent, item.box.metrics.descent - item.raise)
    }

    val gaps = FloatArray(items.size)
    var width = 0f
    for (i in items.indices) {
        val gap = (if (i == 0) 0f else gapAt(atoms, i) * em) +
            items[i].spaceBefore * em +
            (if (i == 0) 0f else items[i - 1].spaceAfter * em)
        gaps[i] = gap
        width += gap + items[i].box.metrics.width
    }

    var x = 0f
    val children = ArrayList<Placed>(items.size)
    for (i in items.indices) {
        x += gaps[i]
        val top = max(0f, ascent - items[i].box.metrics.ascent - items[i].raise)
        children.add(Placed(x, top, items[i].box))
        x += items[i].box.metrics.width
    }

    return MathBox(MathMetrics(width, ascent, descent), children = children)
}

// ---------------------------------------------------------------- 上下堆叠

private fun stack(
    above: List<MathBox>,
    below: List<MathBox>,
    ascent: Float,
    descent: Float,
    gap: Float,
    em: Float,
): MathBox {
    var width = 0f
    for (b in above) width = max(width, b.metrics.width)
    for (b in below) width = max(width, b.metrics.width)

    val children = ArrayList<Placed>(above.size + below.size)
    var y = 0f
    for (i in above.indices) {
        if (i > 0) y += gap * em
        val b = above[i]
        children.add(Placed((width - b.metrics.width) / 2f, y, b))
        y += b.metrics.height
    }
    for (i in below.indices) {
        if ((i > 0 || above.isNotEmpty()) && gap > 0f) y += gap * em
        val b = below[i]
        children.add(Placed((width - b.metrics.width) / 2f, y, b))
        y += b.metrics.height
    }

    return MathBox(MathMetrics(width, ascent, descent), children = children)
}

/** 大运算符：中间符号中心压在数学轴上，上下限分列两侧。 */
fun axisStackedOf(
    upper: MathBox?,
    lower: MathBox?,
    middle: MathBox,
    em: Float,
    gap: Float = MathSpace.LIMIT_GAP,
    axis: Float = MathSpace.AXIS,
): MathBox {
    val half = middle.metrics.height / 2f
    val axisEm = axis * em

    var ascent = half + axisEm
    var descent = half - axisEm
    if (upper != null) ascent += upper.metrics.height + gap * em
    if (lower != null) descent += lower.metrics.height + gap * em

    val above = ArrayList<MathBox>(2)
    if (upper != null) above.add(upper)
    above.add(middle)
    val below = ArrayList<MathBox>(1)
    if (lower != null) below.add(lower)

    return stack(above, below, ascent, descent, gap, em)
}

/** 基线自己落在公共基线上的堆叠（lim 用）。 */
fun stackedOf(
    above: List<MathBox>,
    below: List<MathBox>,
    em: Float,
    gap: Float = 0f,
): MathBox {
    var ascent = 0f
    for (i in above.indices) {
        if (i > 0) ascent += gap * em
        ascent += above[i].metrics.height
    }
    var descent = 0f
    for (i in below.indices) {
        if (i > 0 || above.isNotEmpty()) descent += gap * em
        descent += below[i].metrics.height
    }
    return stack(above, below, ascent, descent, gap, em)
}

/** 横线（分数线）。 */
fun ruleBox(width: Float, color: Int, thickness: Float = 1.4f): MathBox =
    MathBox(
        MathMetrics(width, thickness / 2f, thickness / 2f),
        Ink.FillRect(0f, 0f, width, thickness, color),
    )

/** 光标竖线。 */
fun caretBox(
    ascent: Float,
    descent: Float,
    thickness: Float,
    margin: Float,
    color: Int,
): MathBox {
    val h = ascent + descent
    return MathBox(
        MathMetrics(thickness + margin * 2f, ascent, descent),
        Ink.FillRect(margin, 0f, thickness, h, color),
    )
}

/** 空槽占位框。 */
fun placeholderBox(
    ascent: Float,
    descent: Float,
    width: Float,
    color: Int,
): MathBox {
    val h = ascent + descent
    return MathBox(
        MathMetrics(width, ascent, descent),
        Ink.StrokeRect(0f, 0f, width, h, 1f, color, 2f),
    )
}

// -------------------------------------------------------------- 可变高度件

/** 根号：折线盖子，度量按内容算。 */
fun radicalBox(content: MathBox, em: Float, color: Int): MathBox {
    val arm = em * 0.45f
    val lift = em * 0.28f
    val w = content.metrics.width + arm
    val top = content.metrics.ascent + lift
    val h = top + content.metrics.descent

    val path = listOf(
        PathCmd.Move(0f, h * 0.55f),
        PathCmd.Line(arm * 0.4f, h * 0.92f),
        PathCmd.Line(arm, 0f),
        PathCmd.Line(w, 0f),
    )
    return MathBox(
        MathMetrics(w, top, content.metrics.descent),
        Ink.StrokePath(path, 1.4f, color),
        listOf(Placed(arm, lift, content)),
    )
}

enum class DelimKind { PAREN, BRACKET, BRACE, BAR }

fun delimKindOf(glyph: String): DelimKind = when (glyph) {
    "(", ")" -> DelimKind.PAREN
    "[", "]" -> DelimKind.BRACKET
    "{", "}" -> DelimKind.BRACE
    else -> DelimKind.BAR
}

private const val STRETCH_THRESHOLD = 1.35f

fun delimiterNeedsStretch(content: MathMetrics, em: Float): Boolean =
    content.height > em * STRETCH_THRESHOLD

/** 拉伸的定界符：高度正好罩住内容。 */
fun stretchDelimiter(
    content: MathMetrics,
    glyph: String,
    opening: Boolean,
    em: Float,
    color: Int,
): MathBox {
    val kind = delimKindOf(glyph)
    val w = if (kind == DelimKind.BAR) em * 0.24f else em * 0.32f
    val over = em * 0.06f
    val ascent = content.ascent + over
    val descent = content.descent + over
    val h = ascent + descent

    val path = when (kind) {
        DelimKind.PAREN -> {
            val outer = if (opening) w else 0f
            val belly = if (opening) 0f else w
            listOf(
                PathCmd.Move(outer, 0f),
                PathCmd.Quad(belly, 0f, belly, h / 2f),
                PathCmd.Quad(belly, h, outer, h),
            )
        }
        DelimKind.BRACKET -> {
            val tip = if (opening) w else 0f
            val back = if (opening) 0f else w
            listOf(
                PathCmd.Move(tip, 0f),
                PathCmd.Line(back, 0f),
                PathCmd.Line(back, h),
                PathCmd.Line(tip, h),
            )
        }
        DelimKind.BRACE -> {
            val mid = h / 2f
            val tip = if (opening) w else 0f
            val back = if (opening) 0f else w
            listOf(
                PathCmd.Move(tip, 0f),
                PathCmd.Quad(back, 0f, back, h * 0.22f),
                PathCmd.Line(back, mid - h * 0.12f),
                PathCmd.Quad(back, mid, tip, mid),
                PathCmd.Quad(back, mid, back, mid + h * 0.12f),
                PathCmd.Line(back, h * 0.78f),
                PathCmd.Quad(back, h, tip, h),
            )
        }
        DelimKind.BAR -> listOf(
            PathCmd.Move(w / 2f, 0f),
            PathCmd.Line(w / 2f, h),
        )
    }

    return MathBox(
        MathMetrics(w, ascent, descent),
        Ink.StrokePath(path, 1.5f, color),
    )
}

/** 分式：分子 / 横线 / 分母，横线落在数学轴上。 */
fun fractionBox(
    numerator: MathBox,
    denominator: MathBox,
    em: Float,
    color: Int,
    gap: Float = MathSpace.FRACTION_GAP,
    margin: Float = 0.1f,
    thickness: Float = 1.4f,
): MathBox {
    val barWidth = max(numerator.metrics.width, denominator.metrics.width) + margin * 2f * em

    var ascent = numerator.metrics.height + gap * em + thickness / 2f
    var descent = denominator.metrics.height + gap * em + thickness / 2f
    val axis = MathSpace.AXIS * em
    val shift = min(axis, descent)
    ascent += shift
    descent -= shift

    val numDy = 0f
    val ruleDy = numerator.metrics.height + gap * em
    val denDy = ruleDy + thickness + gap * em

    val children = listOf(
        Placed((barWidth - numerator.metrics.width) / 2f, numDy, numerator),
        Placed((barWidth - barWidth) / 2f, ruleDy, ruleBox(barWidth, color, thickness)),
        Placed((barWidth - denominator.metrics.width) / 2f, denDy, denominator),
    )
    return MathBox(MathMetrics(barWidth, ascent, descent), children = children)
}

// ------------------------------------------------------------ 编辑器排版

/** 槽位标签：点击空白处时把光标落到槽尾。 */
class SlotTag(val path: SlotPath, val seq: Seq)

/** 节点标签：点击左半边 / 右半边把光标放到节点前 / 后。 */
class NodeTag(val parent: SlotPath, val index: Int)

/** 光标本身，用于计算"光标是否在可视区"。 */
object CaretTag

class MathColors(
    val onSurface: Int,
    val primary: Int,
    val outlineVariant: Int,
    val selection: Int,
    /** 聚焦槽的底色（通常是 primary 6% 叠在白底上的结果）。 */
    val focusedBackground: Int,
)

/**
 * 显示层乘法符号：表达式输入区/历史/控制台一律把 `*` 显示成 `×`。
 * 只用于显示；内部 `Lit.text`、Symja 序列化与求值仍保持 `*`。
 */
fun displayMultiplication(text: String): String = text.replace('*', '×')

/** 纯文本里的乘法显示（历史/控制台）：`2*3` 显示为 `2 × 3`。 */
private val MUL_DISPLAY_TOKEN = Regex("\\s*\\*\\s*")

/**
 * 显示层函数名：内部 Func.name / 序列化继续用 Giac 小写名（`log`/`log10`/`binomial`/`perm`），
 * 批次 85 起表现层统一显示为键面标签 `ln`/`lg`/`C`/`P`；旧存档别名 `FactorialPower`/`Perm`
 * 先归一到 `perm` 再显示成 `P`。
 */
private val LEGACY_DISPLAY_ALIASES = mapOf(
    "FactorialPower" to "perm",
    "Perm" to "perm",
)

/** 批次 85：Giac 内部小写名 → 键面显示标签。仅用于显示，不影响序列化/求值。 */
private val DISPLAY_ALIASES = mapOf(
    "log" to "ln",
    "log10" to "lg",
    "binomial" to "C",
    "perm" to "P",
)

/**
 * 显示别名。`log` 只在单参数（自然对数 `log(x)`）时显示成 `ln`；
 * `log(x, 10)` 这类双参数对数不是自然对数，保持 `log` 原样。
 */
fun displayFunctionName(name: String, argCount: Int = -1): String {
    if (name == "log" && argCount >= 2) return "log"
    val internal = LEGACY_DISPLAY_ALIASES[name] ?: name
    return DISPLAY_ALIASES[internal] ?: internal
}

private val SUPERSCRIPTS = mapOf(
    '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
    '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
    '-' to '⁻', '+' to '⁺', 'n' to 'ⁿ', 'i' to 'ⁱ', 'x' to 'ˣ',
)

private fun superscriptOf(text: String): String =
    text.map { SUPERSCRIPTS[it]?.toString() ?: it.toString() }.joinToString("")

private fun isIdentPart(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

private fun isSimpleTextArg(s: String): Boolean = Regex("^[A-Za-z0-9.]+$").matches(s)

private fun matchingDelimiter(text: String, openIndex: Int): Int {
    val open = text[openIndex]
    val close = when (open) {
        '[' -> ']'
        '(' -> ')'
        '{' -> '}'
        else -> return -1
    }
    var depth = 0
    for (k in openIndex until text.length) {
        val c = text[k]
        if (c == open) {
            depth++
        } else if (c == close) {
            depth--
            if (depth == 0) return k
        }
    }
    return -1
}

private fun splitDisplayArgs(inner: String): List<String> {
    val out = mutableListOf<String>()
    var depth = 0
    var start = 0
    for (i in inner.indices) {
        when (inner[i]) {
            '(', '[', '{' -> depth++
            ')', ']', '}' -> depth--
            ',' -> if (depth == 0) {
                out.add(inner.substring(start, i))
                start = i + 1
            }
        }
    }
    out.add(inner.substring(start))
    return out
}

/**
 * 纯文本显示层：按 Giac 圆括号调用改写成键面标签
 * （`sqrt(2)` → `√2`、`surd(8, 3)` → `³√8`、`abs(-3)` → `|-3|`）。
 */
private fun rewriteFunctionCalls(text: String, rewriteSymbols: Boolean = true): String {
    val sb = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c.isLetter() && (i == 0 || !isIdentPart(text[i - 1]))) {
            var j = i + 1
            while (j < text.length && isIdentPart(text[j])) j++
            val name = text.substring(i, j)
            val internal = LEGACY_DISPLAY_ALIASES[name] ?: name
            val isAliasCall = DISPLAY_ALIASES.containsKey(internal) || LEGACY_DISPLAY_ALIASES.containsKey(name)
            val isSqrt = rewriteSymbols && name == "sqrt"
            val isAbs = rewriteSymbols && name == "abs"
            val isSurd = rewriteSymbols && name == "surd"
            if (isAliasCall || isSqrt || isAbs || isSurd) {
                var k = j
                while (k < text.length && text[k] == ' ') k++
                if (k < text.length && text[k] == '(') {
                    val close = matchingDelimiter(text, k)
                    if (close > k) {
                        val args = splitDisplayArgs(text.substring(k + 1, close))
                            .map { rewriteFunctionCalls(it, rewriteSymbols).trim() }
                        val display = displayFunctionName(name, args.size)
                        when {
                            isSurd && args.size >= 2 -> {
                                val rad = args[0]
                                sb.append(superscriptOf(args[1])).append('√')
                                if (isSimpleTextArg(rad)) {
                                    sb.append(rad)
                                } else {
                                    sb.append('(').append(rad).append(')')
                                }
                            }
                            isSqrt && args.size == 1 -> {
                                val rad = args[0]
                                sb.append('√')
                                if (isSimpleTextArg(rad)) {
                                    sb.append(rad)
                                } else {
                                    sb.append('(').append(rad).append(')')
                                }
                            }
                            isAbs && args.size == 1 -> {
                                sb.append('|').append(args[0]).append('|')
                            }
                            isAliasCall && display != name -> {
                                sb.append(display).append('(')
                                    .append(args.joinToString(", ")).append(')')
                            }
                            else -> {
                                sb.append(text, i, k).append(text[k])
                                    .append(args.joinToString(", ")).append(text[close])
                            }
                        }
                        i = close + 1
                        continue
                    }
                }
            }
            sb.append(text, i, j)
            i = j
            continue
        }
        sb.append(c)
        i++
    }
    return sb.toString()
}

/**
 * 纯文本显示别名（结果区等只需要函数名别名的场景）：`log→ln`、`log10→lg`、
 * `binomial→C`、`perm→P`；不改 `sqrt`/`abs`/`surd` 等根式/绝对值写法。
 * `log(x, 10)` 双参数保持原样。
 */
fun displayFunctionAliases(text: String): String = rewriteFunctionCalls(text, rewriteSymbols = false)

private val LEGACY_ANS_TOKEN = Regex("(?<![A-Za-z0-9_])%(?![A-Za-z0-9_])")

fun displayMathText(text: String): String =
    displayImaginaryUnit(
        MUL_DISPLAY_TOKEN.replace(rewriteFunctionCalls(text)) { " × " }
            .replace(LEGACY_ANS_TOKEN, "ans"),
    )

/** 一段文字在水平流里的原子类别。 */
fun atomOfText(raw: String): MathAtom {
    val t = raw.trim()
    if (t.isEmpty()) return MathAtom.ORD
    if (isWordChar(t[0])) return MathAtom.ORD
    if (t.startsWith("<=") || t.startsWith(">=")) return MathAtom.REL
    return when (t) {
        "+", "-", "−", "*", "×", "÷" -> MathAtom.BIN
        "=", ":=", "<", ">", "≤", "≥" -> MathAtom.REL
        "," -> MathAtom.PUNCT
        "(", "[", "{" -> MathAtom.OPEN
        ")", "]", "}" -> MathAtom.CLOSE
        else -> MathAtom.ORD
    }
}

private fun isWordChar(c: Char): Boolean =
    c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '_'

private val LETTERS = Regex("^[A-Za-z]+$")

/** 把 ExprDoc 的树排成盒子，并给槽 / 节点 / 光标打标签供命中测试用。 */
class ExprLayout(
    private val doc: ExprDoc,
    private val measurer: GlyphMeasurer,
    private val baseSize: Float,
    private val colors: MathColors,
) {
    private val scriptScale = 0.72f
    private val fractionScale = 0.78f
    private val minScale = 0.56f
    private val caretThickness = 2.5f
    private val caretMargin = 1.5f

    /** 光标闪烁：关掉时排版照旧（槽的最小可点尺寸不变），只是不画竖线。 */
    var showCaret: Boolean = true

    private fun shrink(s: Float): Float = max(s * scriptScale, baseSize * minScale)
    private fun fracShrink(s: Float): Float = max(s * fractionScale, baseSize * minScale)

    /**
     * 批次 83：空槽最小可点尺寸按字号缩放。原值（26/30）是 20px 测试字号下的像素数，
     * 真机 28sp≈80px 时仍是 26px≈5dp，ⁿ√ 的被开方数/根指数槽几乎点不中。基准 20f 下倍率=1，
     * 单测几何不变。
     */
    private val targetScale = max(1f, baseSize / 20f)

    fun layout(): MathBox = slot(doc.root, SlotPath.ROOT, baseSize, pad = 3f)

    // ------------------------------------------------------------------ 槽

    fun slot(
        seq: Seq,
        path: SlotPath,
        s: Float,
        pad: Float = 3f,
        compact: Boolean = false,
        hug: Boolean = false,
    ): MathBox {
        val focused = doc.cursor.sameSlotAs(path)

        val minW = if (focused && seq.children.isEmpty()) {
            targetScale * (if (hug) 8f else if (compact) 22f else 26f)
        } else 0f
        val minH = if (focused && seq.children.isEmpty()) {
            targetScale * (if (hug) 12f else if (compact) 24f else 30f)
        } else 0f

        val items = ArrayList<FlowItem>(seq.children.size * 2 + 2)
        for (i in seq.children.indices) {
            if (focused && showCaret && doc.cursor.offset == i) items.add(caretItem(s))
            val node = seq.children[i]
            items.add(FlowItem(selectionWrapped(nodeBox(node, path, i, s), path, i), atomOfNode(node)))
        }
        if (focused && showCaret && doc.cursor.offset >= seq.children.size) items.add(caretItem(s))
        if (seq.children.isEmpty() && !focused) items.add(placeholderItem(s, compact))

        val inner = flowOf(items, s)
        return boxed(
            inner,
            pad = pad,
            focused = focused,
            minWidth = minW,
            minHeight = minH,
            horizontalPad = if (hug) 0.5f else 2f,
            tag = SlotTag(path, seq),
        )
    }

    private fun boxed(
        inner: MathBox,
        pad: Float,
        focused: Boolean,
        minWidth: Float,
        minHeight: Float,
        horizontalPad: Float,
        tag: Any?,
    ): MathBox {
        var width = inner.metrics.width + horizontalPad * 2f
        var ascent = inner.metrics.ascent + pad
        var descent = inner.metrics.descent + pad

        val extraH = max(0f, minWidth - width)
        val extraV = max(0f, minHeight - (ascent + descent))
        width += extraH
        ascent += extraV / 2f
        descent += extraV / 2f

        val dx = horizontalPad + extraH / 2f
        val dy = pad + extraV / 2f
        val bg = if (focused) {
            Ink.FillRect(0f, 0f, width, ascent + descent, colors.focusedBackground)
        } else null
        return MathBox(
            MathMetrics(width, ascent, descent),
            bg,
            listOf(Placed(dx, dy, inner)),
            tag,
        )
    }

    /** 选区高亮：在节点盒子底下垫一层底色。 */
    private fun selectionWrapped(box: MathBox, path: SlotPath, index: Int): MathBox {
        val sel = doc.selection ?: return box
        if (sel.isEmpty || !sel.path.sameSlotAs(path)) return box
        if (index < sel.start || index >= sel.end) return box
        return MathBox(
            box.metrics,
            Ink.FillRect(0f, 0f, box.metrics.width, box.metrics.height, colors.selection),
            listOf(Placed(0f, 0f, box)),
            box.tag,
        )
    }

    private fun caretItem(s: Float): FlowItem = FlowItem(
        MathBox(
            MathMetrics(caretThickness + caretMargin * 2f, s * 0.72f, s * 0.20f),
            Ink.FillRect(caretMargin, 0f, caretThickness, s * 0.92f, colors.primary),
            tag = CaretTag,
        ),
        atom = null,
    )

    private fun placeholderItem(s: Float, compact: Boolean): FlowItem {
        val ascent = s * (if (compact) 0.5f else 0.72f)
        val descent = s * (if (compact) 0.12f else 0.20f)
        val width = s * (if (compact) 0.42f else 0.55f)
        return FlowItem(
            placeholderBox(ascent, descent, width, colors.outlineVariant),
            atom = null,
        )
    }

    // ------------------------------------------------------------------ 节点

    fun nodeBox(n: Node, parent: SlotPath, index: Int, s: Float): MathBox {
        val box = when (n) {
            is Lit -> literal(n, s)
            is Func -> function(n, parent, index, s)
            is Frac -> fraction(n, parent, index, s)
            is Pow -> power(n, parent, index, s)
            is Group -> group(n, parent, index, s)
            is Brace -> brace(n, parent, index, s)
            is BigOp -> bigOp(n, parent, index, s)
            is Postfix -> postfix(n, parent, index, s)
            else -> MathBox(MathMetrics.space(0f))
        }
        return MathBox(box.metrics, box.ink, box.children, NodeTag(parent, index))
    }

    private fun literal(l: Lit, s: Float): MathBox {
        val isLetter = l.display == null && LETTERS.matches(l.text)
        val text = displayMultiplication(l.display ?: l.text)
        val m = measurer.measure(text, s, italic = isLetter, serif = true)
        val w = max(m.width, baseSize * 0.55f)
        return MathBox(
            MathMetrics(w, m.ascent, m.descent),
            Ink.Text(text, s, isLetter, true, colors.onSurface, m.ascent),
        )
    }

    private fun textOf(text: String, s: Float, italic: Boolean, serif: Boolean, color: Int): MathBox {
        val m = measurer.measure(text, s, italic, serif)
        return MathBox(
            m,
            Ink.Text(text, s, italic, serif, color, m.ascent),
        )
    }

    private fun argFlow(f: Func, parent: SlotPath, index: Int, s: Float): MathBox {
        val items = ArrayList<FlowItem>(f.args.size * 2)
        for (i in f.args.indices) {
            if (i > 0) {
                items.add(FlowItem(textOf(",", s, false, false, colors.onSurface), MathAtom.PUNCT))
            }
            items.add(FlowItem(slot(f.args[i], parent.push(index, i), s, pad = 1f), MathAtom.ORD))
        }
        if (items.isEmpty()) {
            items.add(FlowItem(slot(Seq(), parent.push(index, 0), s, pad = 1f), MathAtom.ORD))
        }
        return flowOf(items, s)
    }

    private fun function(f: Func, parent: SlotPath, index: Int, s: Float): MathBox {
        val isSqrt = f.name == "sqrt"
        val isAbs = f.name == "abs"
        val isSurd = f.name == "surd"
        val isDiff = f.name == "diff"
        val isIntegrate = f.name == "integrate"
        if (f.args.size == 1) {
            if (isSqrt) return radical(f, parent, index, s)
            if (isAbs) return bars(f, parent, index, s)
        }
        if (isSurd && f.args.isNotEmpty()) return surd(f, parent, index, s)
        if (isDiff && f.args.size == 2) return derivative(f, parent, index, s)
        if (isIntegrate && f.args.size == 2) return integral(f, parent, index, s)

        val args = argFlow(f, parent, index, s)
        return flowOf(
            listOf(
                FlowItem(
                    textOf(displayFunctionName(f.name, f.args.size), s * 0.9f, false, false, colors.primary),
                    spaceAfter = 0.04f,
                ),
                FlowItem(delimited(args, "(", ")", s), MathAtom.ORD),
            ),
            s,
        )
    }

    private fun radical(f: Func, parent: SlotPath, index: Int, s: Float): MathBox =
        radicalBox(
            slot(f.args.first(), parent.push(index, 0), s, pad = 1f),
            s,
            colors.onSurface,
        )

    /** `Surd(x, n)` 显示成带指数的 n 次根号；指数槽可编辑。 */
    private fun surd(f: Func, parent: SlotPath, index: Int, s: Float): MathBox {
        val body = radicalBox(
            slot(f.args[0], parent.push(index, 0), s, pad = 1f),
            s,
            colors.onSurface,
        )
        if (f.args.size < 2) return body
        val idx = slot(f.args[1], parent.push(index, 1), shrink(s), pad = 1f, compact = true, hug = true)
        if (idx.metrics.width <= 0f) return body
        // 批次 83：根指数放在根号钩子左上方，0.85 留出钩子起点，避免折线穿过指数数字；
        // 指数后画，叠在根号笔画之上（命中区也无重叠，见 Batch83Test）。
        val dx = idx.metrics.width * 0.85f
        val dy = idx.metrics.height * 0.30f
        val width = dx + body.metrics.width
        val ascent = dy + body.metrics.ascent
        val descent = body.metrics.descent
        return MathBox(
            MathMetrics(width, ascent, descent),
            children = listOf(
                Placed(dx, dy, body),
                Placed(0f, 0f, idx),
            ),
        )
    }

    private fun bars(f: Func, parent: SlotPath, index: Int, s: Float): MathBox = flowOf(
        listOf(
            FlowItem(textOf("|", s * 1.1f, false, false, colors.onSurface), MathAtom.OPEN),
            FlowItem(slot(f.args.first(), parent.push(index, 0), s, pad = 1f)),
            FlowItem(textOf("|", s * 1.1f, false, false, colors.onSurface), MathAtom.CLOSE),
        ),
        s,
    )

    private fun derivative(f: Func, parent: SlotPath, index: Int, s: Float): MathBox {
        val childSize = fracShrink(s)
        fun side(i: Int): MathBox = flowOf(
            listOf(
                FlowItem(textOf("d", childSize, false, false, colors.onSurface)),
                FlowItem(
                    slot(f.args[i], parent.push(index, i), childSize, pad = 1f, hug = true),
                    spaceBefore = 0.02f,
                ),
            ),
            childSize,
        )
        return fractionBox(side(0), side(1), s, colors.onSurface)
    }

    private fun integral(f: Func, parent: SlotPath, index: Int, s: Float): MathBox = flowOf(
        listOf(
            FlowItem(textOf("∫", s * 1.5f, false, false, colors.onSurface), MathAtom.BIG_OP),
            FlowItem(slot(f.args[0], parent.push(index, 0), s, pad = 1f), spaceBefore = 0.1f),
            FlowItem(textOf("d", s * 0.9f, false, false, colors.onSurface), spaceBefore = 0.08f),
            FlowItem(slot(f.args[1], parent.push(index, 1), s, pad = 1f)),
        ),
        s,
    )

    private fun delimited(content: MathBox, left: String, right: String, s: Float): MathBox {
        if (!delimiterNeedsStretch(content.metrics, s)) {
            return flowOf(
                listOf(
                    FlowItem(textOf(left, s, false, false, colors.onSurface), MathAtom.OPEN),
                    FlowItem(content),
                    FlowItem(textOf(right, s, false, false, colors.onSurface), MathAtom.CLOSE),
                ),
                s,
            )
        }
        return flowOf(
            listOf(
                FlowItem(
                    stretchDelimiter(content.metrics, left, true, s, colors.onSurface),
                    MathAtom.OPEN,
                ),
                FlowItem(content),
                FlowItem(
                    stretchDelimiter(content.metrics, right, false, s, colors.onSurface),
                    MathAtom.CLOSE,
                ),
            ),
            s,
        )
    }

    private fun group(g: Group, parent: SlotPath, index: Int, s: Float): MathBox =
        delimited(slot(g.inner, parent.push(index, 0), s, pad = 1f), "(", ")", s)

    private fun brace(b: Brace, parent: SlotPath, index: Int, s: Float): MathBox =
        delimited(slot(b.inner, parent.push(index, 0), s, pad = 1f), "{", "}", s)

    private fun fraction(f: Frac, parent: SlotPath, index: Int, s: Float): MathBox {
        val childSize = fracShrink(s)
        return fractionBox(
            slot(f.num, parent.push(index, 0), childSize, pad = 1f),
            slot(f.den, parent.push(index, 1), childSize, pad = 1f),
            s,
            colors.onSurface,
        )
    }

    private fun power(p: Pow, parent: SlotPath, index: Int, s: Float): MathBox {
        val b = slot(p.base, parent.push(index, 0), s, pad = 1f, hug = true)
        val e = slot(p.exp, parent.push(index, 1), shrink(s), pad = 1f, hug = true)
        val raise = max(s * 0.45f, b.metrics.ascent - s * 0.386f)
        return flowOf(
            listOf(
                FlowItem(b, MathAtom.ORD),
                FlowItem(e, MathAtom.ORD, raise = raise),
            ),
            s,
        )
    }

    private fun postfix(p: Postfix, parent: SlotPath, index: Int, s: Float): MathBox = flowOf(
        listOf(
            FlowItem(slot(p.operand, parent.push(index, 0), s, pad = 1f), MathAtom.ORD),
            FlowItem(textOf(p.op, s, false, false, colors.onSurface), spaceBefore = 0.02f),
        ),
        s,
    )

    private fun bigOp(b: BigOp, parent: SlotPath, index: Int, s: Float): MathBox {
        val kind = bigOpKind(b.kind)
        val body = slot(b.body, parent.push(index, 0), s, pad = 2f)
        val variable = slot(b.variable, parent.push(index, 1), s, pad = 2f)
        val limitSize = max(s * 0.55f, baseSize * 0.40f)
        val lower = slot(b.lower, parent.push(index, 2), limitSize, pad = 0f, compact = true)

        if (kind == "limit") {
            val under = flowOf(
                listOf(
                    FlowItem(variable, MathAtom.ORD),
                    FlowItem(textOf("→", limitSize, false, false, colors.onSurface), MathAtom.REL),
                    FlowItem(lower, MathAtom.ORD),
                ),
                limitSize,
            )
            return flowOf(
                listOf(
                    FlowItem(
                        stackedOf(
                            listOf(textOf("lim", s * 0.95f, false, false, colors.onSurface)),
                            listOf(under),
                            s,
                            gap = MathSpace.LIMIT_GAP,
                        ),
                        MathAtom.BIG_OP,
                        spaceAfter = 0.16f,
                    ),
                    FlowItem(body, MathAtom.ORD),
                ),
                s,
            )
        }

        val upper = slot(b.upper, parent.push(index, 3), limitSize, pad = 0f, compact = true)
        val op = textOf(bigOpGlyph(kind), s * 1.55f, false, false, colors.onSurface)
        val stack = axisStackedOf(upper, lower, op, s)

        if (kind == "integrate") {
            return flowOf(
                listOf(
                    FlowItem(stack, MathAtom.BIG_OP),
                    FlowItem(body, MathAtom.ORD, spaceBefore = 0.12f),
                    FlowItem(textOf("d", s * 0.9f, false, false, colors.onSurface), spaceBefore = 0.08f),
                    FlowItem(variable, MathAtom.ORD),
                ),
                s,
            )
        }
        return flowOf(
            listOf(
                FlowItem(stack, MathAtom.BIG_OP),
                FlowItem(body, MathAtom.ORD, spaceBefore = 0.12f),
            ),
            s,
        )
    }

    private fun atomOfNode(n: Node): MathAtom =
        if (n is Lit) atomOfText(displayMultiplication(n.display ?: n.text))
        else if (n is BigOp) MathAtom.BIG_OP
        else MathAtom.ORD

    // -------------------------------------------------------------- 命中测试

    /**
     * 把相对布局摊平成相对画布左上角的矩形。
     *
     * 后序遍历：孩子的标签先入表，父节点在后 —— 点击落在某个槽里时优先命中更深的槽，
     * 而不是外层的整个节点。
     */
    fun flatten(root: MathBox): MathLayoutResult {
        var caret: FlatRect? = null
        var focusedSlot: FlatRect? = null
        val hits = ArrayList<HitRegion>()

        fun walk(box: MathBox, x: Float, y: Float) {
            val rect = FlatRect(x, y, box.metrics.width, box.metrics.height)
            for (p in box.children) walk(p.box, x + p.dx, y + p.dy)
            when (val tag = box.tag) {
                null -> Unit
                CaretTag -> caret = rect
                is NodeTag -> hits.add(HitRegion(rect, HitKind.NODE, tag))
                is SlotTag -> {
                    hits.add(HitRegion(rect, HitKind.SLOT, tag))
                    if (doc.cursor.sameSlotAs(tag.path)) focusedSlot = rect
                }
                else -> Unit
            }
        }

        walk(root, 0f, 0f)
        return MathLayoutResult(root, caret, focusedSlot, hits)
    }
}

data class FlatRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right: Float get() = x + w
    val bottom: Float get() = y + h

    fun contains(px: Float, py: Float): Boolean =
        px >= x && px <= right && py >= y && py <= bottom
}

enum class HitKind { NODE, SLOT }

class HitRegion(val rect: FlatRect, val kind: HitKind, val tag: Any)

class MathLayoutResult(
    val root: MathBox,
    val caret: FlatRect?,
    val focusedSlot: FlatRect?,
    val hits: List<HitRegion>,
) {
    /** 最深（后序靠前）且包含该点的区域。 */
    fun hitAt(x: Float, y: Float): HitRegion? = hits.firstOrNull { it.rect.contains(x, y) }
}

/**
 * 点击命中 → 光标。纯逻辑，JVM 可测：
 *  · 槽里只有一个字面量（如预置根指数 2、指数 3）时整段选中，键入即替换（批次 83）；
 *  · 其余节点左半边 = 光标放它前面，右半边 = 放它后面；
 *  · 槽的空白处 = 光标落到槽尾。
 *
 * 返回命中的节点标签（拖动选区要用），槽命中返回 null。
 */
fun applyHit(doc: ExprDoc, region: HitRegion, x: Float): NodeTag? = when (val tag = region.tag) {
    is NodeTag -> {
        val slotSeq = doc.slotAt(tag.parent)
        if (slotSeq.children.size == 1) {
            // 点根指数/被开方数这类单字面量槽：选中内容，随后按键直接替换。
            doc.cursor = SlotPath(tag.parent.steps, tag.index)
            doc.selection = SlotRange(tag.parent, tag.index, tag.index + 1)
        } else {
            val before = x < region.rect.x + region.rect.w / 2f
            doc.cursor = SlotPath(tag.parent.steps, if (before) tag.index else tag.index + 1)
            doc.clearSelection()
        }
        tag
    }
    is SlotTag -> {
        doc.cursor = SlotPath(tag.path.steps, tag.seq.children.size)
        doc.clearSelection()
        null
    }
    else -> null
}
