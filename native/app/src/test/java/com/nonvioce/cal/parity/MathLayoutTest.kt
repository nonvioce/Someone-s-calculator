package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 排版几何 + 命中映射的 JVM 断言（不依赖 Android 框架）。
 *
 * 文字度量用固定比例的假实现：`宽 = 0.5em/字符`，上升 0.8em，下降 0.2em。
 * 这样所有断言的数字都能手算出来，回归时一眼能看出差在哪。
 */
class MathLayoutTest {

    private val measurer = object : GlyphMeasurer {
        override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics =
            MathMetrics(text.length * size * 0.5f, size * 0.8f, size * 0.2f)
    }

    private val colors = MathColors(
        onSurface = 0xFF000000.toInt(),
        primary = 0xFF000000.toInt(),
        outlineVariant = 0xFF888888.toInt(),
        selection = 0,
        focusedBackground = 0,
    )

    private fun textBox(text: String, size: Float, ascent: Float, descent: Float): MathBox =
        MathBox(MathMetrics(text.length * size * 0.5f, ascent, descent))

    // ------------------------------------------------------------------ 间距

    @Test
    fun atomSpacingFollowsTexRules() {
        assertEquals(0f, spaceBetween(MathAtom.OPEN, MathAtom.ORD), 0f)
        assertEquals(0f, spaceBetween(MathAtom.ORD, MathAtom.CLOSE), 0f)
        assertEquals(MathSpace.THIN, spaceBetween(MathAtom.PUNCT, MathAtom.ORD), 0f)
        assertEquals(MathSpace.MEDIUM, spaceBetween(MathAtom.ORD, MathAtom.BIN), 0f)
        assertEquals(MathSpace.THICK, spaceBetween(MathAtom.ORD, MathAtom.REL), 0f)
        assertEquals(0f, spaceBetween(MathAtom.BIN, MathAtom.REL), 0f)
        assertEquals(MathSpace.THICK, spaceBetween(MathAtom.CLOSE, MathAtom.REL), 0f)
    }

    @Test
    fun leadingBinaryOperatorBecomesUnary() {
        assertEquals(MathAtom.ORD, effectiveAtom(MathAtom.BIN, null))
        assertEquals(MathAtom.ORD, effectiveAtom(MathAtom.BIN, MathAtom.REL))
        assertEquals(MathAtom.ORD, effectiveAtom(MathAtom.BIN, MathAtom.OPEN))
        assertEquals(MathAtom.BIN, effectiveAtom(MathAtom.BIN, MathAtom.ORD))
    }

    // ------------------------------------------------------------------ 水平流

    @Test
    fun flowUsesCommonBaselineAndRaise() {
        val a = MathBox(MathMetrics(10f, 8f, 2f))
        val b = MathBox(MathMetrics(6f, 12f, 4f))
        val box = flowOf(
            listOf(
                FlowItem(a, MathAtom.ORD),
                FlowItem(b, MathAtom.ORD, raise = 3f),
            ),
            20f,
        )
        assertEquals(15f, box.metrics.ascent, 1e-4f)
        assertEquals(2f, box.metrics.descent, 1e-4f)
        assertEquals(16f, box.metrics.width, 1e-4f)
        assertEquals(7f, box.children[0].dy, 1e-4f)
        assertEquals(0f, box.children[1].dy, 1e-4f)
    }

    @Test
    fun caretIsTransparentToSpacing() {
        val x = textBox("x", 20f, 16f, 4f)
        val caret = caretBox(14.4f, 4f, 2.5f, 1.5f, 0)
        val plus = textBox("+", 20f, 16f, 4f)

        val box = flowOf(
            listOf(
                FlowItem(x, MathAtom.ORD),
                FlowItem(caret, atom = null),
                FlowItem(plus, MathAtom.BIN),
            ),
            20f,
        )

        // 空隙落在透明串的头上：x 与 + 之间仍然是 ORD→BIN 的 medium。
        val expected = x.metrics.width + MathSpace.MEDIUM * 20f + caret.metrics.width + plus.metrics.width
        assertEquals(expected, box.metrics.width, 1e-4f)
        // 光标不会把行顶高。
        assertEquals(16f, box.metrics.ascent, 1e-4f)
    }

    // ------------------------------------------------------------------ 结构

    @Test
    fun fractionBarSitsOnMathAxis() {
        val num = MathBox(MathMetrics(10f, 8f, 2f))
        val den = MathBox(MathMetrics(10f, 8f, 2f))
        val em = 20f
        val box = fractionBox(num, den, em, 0)
        val gap = MathSpace.FRACTION_GAP * em
        val barCenterFromTop = num.metrics.height + gap + 1.4f / 2f
        assertEquals(MathSpace.AXIS * em, box.metrics.ascent - barCenterFromTop, 1e-3f)
        assertEquals(num.metrics.height + gap + 1.4f + gap + den.metrics.height, box.metrics.height, 1e-3f)
    }

    @Test
    fun radicalMetricsCoverContent() {
        val content = MathBox(MathMetrics(10f, 8f, 2f))
        val em = 20f
        val box = radicalBox(content, em, 0)
        assertEquals(10f + em * 0.45f, box.metrics.width, 1e-4f)
        assertEquals(8f + em * 0.28f, box.metrics.ascent, 1e-4f)
        assertEquals(2f, box.metrics.descent, 1e-4f)
    }

    @Test
    fun delimitersStretchAboveThreshold() {
        val em = 20f
        assertFalse(delimiterNeedsStretch(MathMetrics(10f, 20f, 6f), em))
        assertTrue(delimiterNeedsStretch(MathMetrics(10f, 24f, 4f), em))
        val tall = stretchDelimiter(MathMetrics(10f, 24f, 4f), "(", true, em, 0)
        assertEquals(24f + em * 0.06f, tall.metrics.ascent, 1e-4f)
        assertEquals(4f + em * 0.06f, tall.metrics.descent, 1e-4f)
    }

    // ------------------------------------------------------------------ 编辑器

    @Test
    fun hitTestMapsNodeHalvesToCursor() {
        val doc = ExprDoc()
        doc.insertChar("x")
        doc.insertChar("+")
        doc.insertChar("1")

        val layout = ExprLayout(doc, measurer, 20f, colors)
        val result = layout.flatten(layout.layout())

        val nodes = result.hits.filter { it.kind == HitKind.NODE }
        assertEquals(3, nodes.size)
        val plus = nodes.first { (it.tag as NodeTag).index == 1 }

        val tag = applyHit(doc, plus, plus.rect.x + 1f)
        assertNotNull(tag)
        assertEquals(1, doc.cursor.offset)

        applyHit(doc, plus, plus.rect.right - 1f)
        assertEquals(2, doc.cursor.offset)
    }

    @Test
    fun slotHitPutsCursorAtSlotEnd() {
        val doc = ExprDoc()
        doc.insertChar("1")
        doc.insertChar("+")

        val layout = ExprLayout(doc, measurer, 20f, colors)
        val result = layout.flatten(layout.layout())
        val rootSlot = result.hits.last {
            it.kind == HitKind.SLOT && (it.tag as SlotTag).path.steps.isEmpty()
        }
        applyHit(doc, rootSlot, rootSlot.rect.x + 1f)
        assertEquals(2, doc.cursor.offset)
    }

    @Test
    fun emptyFocusedSlotKeepsTapTarget() {
        val doc = ExprDoc()
        val layout = ExprLayout(doc, measurer, 20f, colors)
        val result = layout.flatten(layout.layout())
        assertNotNull(result.caret)
        val rootSlot = result.hits.first {
            it.kind == HitKind.SLOT && (it.tag as SlotTag).path.steps.isEmpty()
        }
        assertTrue(rootSlot.rect.w >= 26f)
        assertTrue(rootSlot.rect.h >= 30f)
    }

    @Test
    fun nestedFractionLaysOutWithoutCrash() {
        val doc = ExprDoc()
        doc.insertChar("1")
        doc.makeFraction()
        doc.insertChar("2")

        val layout = ExprLayout(doc, measurer, 20f, colors)
        val box = layout.layout()
        assertTrue(box.metrics.width > 0f)
        assertTrue(box.metrics.ascent > 0f)
        assertTrue(box.metrics.descent > 0f)
    }
}
