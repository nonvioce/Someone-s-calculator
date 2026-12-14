package com.nonvioce.cal.parity

import kotlin.math.max
import kotlin.math.min

/**
 * TeX 显示子集 → 排版盒子（结果区用，不是编辑器）。
 *
 * 和 [ExprLayout] 共用 [MathLayout] 的度量与间距规则，但没有槽位、光标和占位框：
 * 结果是只读的，所有结构都按"怎么好看怎么摆"处理。
 */
class TexLayout(
    private val measurer: GlyphMeasurer,
    private val baseSize: Float,
    private val colors: MathColors,
) {
    private val scriptScale = 0.72f
    private val fractionScale = 0.78f
    private val minScale = 0.56f

    private fun shrink(s: Float): Float = max(s * scriptScale, baseSize * minScale)
    private fun fracShrink(s: Float): Float = max(s * fractionScale, baseSize * minScale)

    fun layout(seq: TexSeq): MathBox = seqBox(seq, baseSize)

    private fun seqBox(seq: TexSeq, s: Float): MathBox {
        val items = ArrayList<FlowItem>(seq.children.size)
        for (n in seq.children) {
            val atom = when (n) {
                is TexText -> if (n.function) MathAtom.ORD else atomOfText(n.text)
                is TexBigOp -> MathAtom.BIG_OP
                else -> MathAtom.ORD
            }
            val spaceAfter = if (n is TexText && n.function) 0.04f else 0f
            items.add(FlowItem(nodeBox(n, s), atom, spaceAfter = spaceAfter))
        }
        return flowOf(items, s)
    }

    private fun nodeBox(n: TexNode, s: Float): MathBox = when (n) {
        is TexSeq -> seqBox(n, s)
        is TexText -> textBox(n.text, s, n.italic, !n.function, if (n.function) colors.primary else colors.onSurface)
        is TexFrac -> {
            val child = fracShrink(s)
            fractionBox(seqBox(n.num, child), seqBox(n.den, child), s, colors.onSurface)
        }
        is TexRoot -> rootBox(n, s)
        is TexScript -> scriptBox(n, s)
        is TexDelim -> delimBox(n, s)
        is TexBigOp -> bigOpBox(n, s)
    }

    private fun textBox(text: String, s: Float, italic: Boolean, serif: Boolean, color: Int): MathBox {
        if (text.isEmpty()) return MathBox(MathMetrics.space(0f))
        val m = measurer.measure(text, s, italic, serif)
        return MathBox(m, Ink.Text(text, s, italic, serif, color, m.ascent))
    }

    private fun rootBox(n: TexRoot, s: Float): MathBox {
        val body = radicalBox(seqBox(n.body, s), s, colors.onSurface)
        val index = n.index ?: return body
        val idx = seqBox(index, shrink(s))
        if (idx.metrics.width <= 0f) return body

        val dx = idx.metrics.width * 0.55f
        val dy = idx.metrics.height * 0.30f
        val width = dx + body.metrics.width
        val ascent = dy + body.metrics.ascent
        val descent = body.metrics.descent
        return MathBox(
            MathMetrics(width, ascent, descent),
            children = listOf(
                Placed(0f, 0f, idx),
                Placed(dx, dy, body),
            ),
        )
    }

    private fun scriptBox(n: TexScript, s: Float): MathBox {
        val base = nodeBox(n.base, s)
        val sup = n.sup?.let { seqBox(it, shrink(s)) }
        val sub = n.sub?.let { seqBox(it, shrink(s)) }

        val supRaise = sup?.let { max(s * 0.45f, base.metrics.ascent - s * 0.386f) } ?: 0f
        val subDrop = sub?.let { max(s * 0.18f, base.metrics.descent * 0.5f) } ?: 0f

        val scriptAscent = if (sup != null) supRaise + sup.metrics.ascent else 0f
        val scriptDescent = if (sub != null) subDrop + sub.metrics.descent else 0f
        val scriptWidth = max(sup?.metrics?.width ?: 0f, sub?.metrics?.width ?: 0f)

        val scripts = if (scriptWidth <= 0f) null else {
            val children = ArrayList<Placed>(2)
            if (sup != null) {
                children.add(Placed((scriptWidth - sup.metrics.width) / 2f, 0f, sup))
            }
            if (sub != null) {
                val subTop = scriptAscent + subDrop - sub.metrics.ascent
                children.add(Placed((scriptWidth - sub.metrics.width) / 2f, subTop, sub))
            }
            MathBox(MathMetrics(scriptWidth, scriptAscent, scriptDescent), children = children)
        }

        val items = ArrayList<FlowItem>(2)
        items.add(FlowItem(base, MathAtom.ORD))
        if (scripts != null) items.add(FlowItem(scripts, MathAtom.ORD))
        return flowOf(items, s)
    }

    private fun delimBox(n: TexDelim, s: Float): MathBox {
        val content = seqBox(n.body, s)
        val left = if (n.open.isEmpty()) null else textBox(n.open, s, false, false, colors.onSurface)
        val right = if (n.close.isEmpty()) null else textBox(n.close, s, false, false, colors.onSurface)

        if (!delimiterNeedsStretch(content.metrics, s)) {
            val items = ArrayList<FlowItem>(3)
            if (left != null) items.add(FlowItem(left, MathAtom.OPEN))
            items.add(FlowItem(content))
            if (right != null) items.add(FlowItem(right, MathAtom.CLOSE))
            return flowOf(items, s)
        }

        val items = ArrayList<FlowItem>(3)
        if (n.open.isNotEmpty()) {
            items.add(
                FlowItem(stretchDelimiter(content.metrics, n.open, true, s, colors.onSurface), MathAtom.OPEN),
            )
        }
        items.add(FlowItem(content))
        if (n.close.isNotEmpty()) {
            items.add(
                FlowItem(stretchDelimiter(content.metrics, n.close, false, s, colors.onSurface), MathAtom.CLOSE),
            )
        }
        return flowOf(items, s)
    }

    private fun bigOpBox(n: TexBigOp, s: Float): MathBox {
        val body = seqBox(n.body, s)
        val limitSize = max(s * 0.55f, baseSize * 0.40f)
        val lower = n.lower?.let { seqBox(it, limitSize) }
        val upper = n.upper?.let { seqBox(it, limitSize) }

        if (n.kind == "Limit") {
            val under = lower ?: MathBox(MathMetrics.space(0f))
            val stack = stackedOf(
                listOf(textBox("lim", s * 0.95f, false, false, colors.onSurface)),
                listOf(under),
                s,
                gap = MathSpace.LIMIT_GAP,
            )
            return flowOf(
                listOf(
                    FlowItem(stack, MathAtom.BIG_OP, spaceAfter = 0.16f),
                    FlowItem(body, MathAtom.ORD, spaceBefore = 0.06f),
                ),
                s,
            )
        }

        val glyph = when (n.kind) {
            "Integrate" -> "∫"
            "Sum" -> "∑"
            "Product" -> "∏"
            else -> "∑"
        }
        val op = textBox(glyph, s * 1.55f, false, false, colors.onSurface)
        val stack = axisStackedOf(upper, lower, op, s)
        return flowOf(
            listOf(
                FlowItem(stack, MathAtom.BIG_OP),
                FlowItem(body, MathAtom.ORD, spaceBefore = 0.12f),
            ),
            s,
        )
    }
}
