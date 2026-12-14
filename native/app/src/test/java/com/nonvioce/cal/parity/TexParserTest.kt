package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * TeX 显示子集的解析与排版断言。
 *
 * 只覆盖结果区真正会遇到的构造：分式、根号、上下标、可伸缩定界符、
 * 大运算符，以及"不支持的环境必须抛异常 → 调用方退回纯文本"这条退路。
 */
class TexParserTest {

    private val measurer = object : GlyphMeasurer {
        override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics =
            MathMetrics(text.length * size * 0.5f, size * 0.8f, size * 0.2f)
    }

    private val colors = MathColors(0, 0, 0, 0, 0)

    private fun parse(src: String): TexSeq = TexParser(src).parse()

    @Test
    fun parsesFraction() {
        val seq = parse("\\frac{1}{2}")
        assertEquals(1, seq.children.size)
        val frac = seq.children[0] as TexFrac
        assertEquals("1", (frac.num.children[0] as TexText).text)
        assertEquals("2", (frac.den.children[0] as TexText).text)
    }

    @Test
    fun parsesSuperscript() {
        val seq = parse("x^2")
        val script = seq.children[0] as TexScript
        assertEquals("x", ((script.base as TexText).text))
        assertNull(script.sub)
        assertNotNull(script.sup)
        assertEquals("2", (script.sup!!.children[0] as TexText).text)
    }

    @Test
    fun mergesSubAndSuperscript() {
        val seq = parse("x_1^2")
        val script = seq.children[0] as TexScript
        assertNotNull(script.sub)
        assertNotNull(script.sup)
        assertEquals(1, seq.children.size)
    }

    @Test
    fun parsesNthRoot() {
        val seq = parse("\\sqrt[3]{x}")
        val root = seq.children[0] as TexRoot
        assertNotNull(root.index)
        assertEquals("3", (root.index!!.children[0] as TexText).text)
    }

    @Test
    fun parsesStretchableDelimiters() {
        val seq = parse("\\left(\\frac{1}{2}\\right)")
        val delim = seq.children[0] as TexDelim
        assertEquals("(", delim.open)
        assertEquals(")", delim.close)
        assertTrue(delim.body.children[0] is TexFrac)
    }

    @Test
    fun parsesIntegralWithLimits() {
        val seq = parse("\\int_0^1 x\\,dx")
        val op = seq.children[0] as TexBigOp
        assertEquals("Integrate", op.kind)
        assertNotNull(op.lower)
        assertNotNull(op.upper)
        assertTrue(op.body.children.isNotEmpty())
    }

    @Test
    fun parsesSumWithLimits() {
        val seq = parse("\\sum_{i=1}^{n} i")
        val op = seq.children[0] as TexBigOp
        assertEquals("Sum", op.kind)
        assertNotNull(op.lower)
        assertNotNull(op.upper)
    }

    @Test
    fun mapsSymbolsAndFunctions() {
        val seq = parse("\\pi + \\infty")
        assertEquals("π", (seq.children[0] as TexText).text)
        val fn = parse("\\sin x").children[0] as TexText
        assertEquals("sin", fn.text)
        assertTrue(fn.function)
    }

    @Test
    fun unknownCommandFallsBackToUprightText() {
        val seq = parse("\\foo")
        assertEquals("foo", (seq.children[0] as TexText).text)
    }

    @Test
    fun matrixEnvironmentIsRejected() {
        assertThrows(UnsupportedOperationException::class.java) {
            parse("\\begin{matrix}1&2\\\\3&4\\end{matrix}")
        }
    }

    // ------------------------------------------------------------------ 排版

    @Test
    fun fractionLaysOutWithPositiveMetrics() {
        val box = TexLayout(measurer, 22f, colors).layout(parse("\\frac{1}{2}"))
        assertTrue(box.metrics.width > 0f)
        assertTrue(box.metrics.ascent > 0f)
        assertTrue(box.metrics.descent > 0f)
    }

    @Test
    fun tallFractionStretchesParentheses() {
        val short = TexLayout(measurer, 22f, colors).layout(parse("\\left(a\\right)"))
        val tall = TexLayout(measurer, 22f, colors).layout(parse("\\left(\\frac{1}{2}\\right)"))
        assertTrue(tall.metrics.height > short.metrics.height)
    }

    @Test
    fun integralLaysOutWithLimits() {
        val box = TexLayout(measurer, 22f, colors).layout(parse("\\int_0^1 x"))
        assertTrue(box.metrics.width > 0f)
        assertTrue(box.metrics.ascent > 0f)
        assertTrue(box.metrics.descent > 0f)
    }
}
