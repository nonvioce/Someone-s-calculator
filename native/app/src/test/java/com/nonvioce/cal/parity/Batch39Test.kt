package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 39/60：显示层按 Giac 小写函数名与圆括号调用渲染。 */
class Batch39Test {

    private val measurer = object : GlyphMeasurer {
        override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics =
            MathMetrics(text.length * size * 0.5f, size * 0.8f, size * 0.2f)
    }

    private val colors = MathColors(0, 0, 0, 0, 0)

    private fun inkTexts(box: MathBox): List<String> {
        val out = mutableListOf<String>()
        fun walk(b: MathBox) {
            (b.ink as? Ink.Text)?.let { out.add(it.text) }
            for (p in b.children) walk(p.box)
        }
        walk(box)
        return out
    }

    private fun hasStroke(box: MathBox): Boolean {
        if (box.ink is Ink.StrokePath) return true
        return box.children.any { hasStroke(it.box) }
    }

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun layoutTexts(name: String, prefill: List<String>): List<String> {
        val doc = ExprDoc()
        doc.makeFunction(name, prefill)
        return inkTexts(ExprLayout(doc, measurer, 20f, colors).layout())
    }

    @Test
    fun functionNamesDisplayGiacNamesAndSerializeGiacSyntax() {
        assertEquals("log", displayFunctionName("Log"))
        assertEquals("log10", displayFunctionName("Log10"))
        assertEquals("binomial", displayFunctionName("Binomial"))
        assertEquals("factorial", displayFunctionName("FactorialPower"))
        assertEquals("asin", displayFunctionName("ArcSin"))
        assertEquals("acos", displayFunctionName("ArcCos"))
        assertEquals("atan", displayFunctionName("ArcTan"))
        assertEquals("solve", displayFunctionName("Solve"))
        assertEquals("sin", displayFunctionName("Sin"))
        assertEquals("原始名字不变", "UnknownFn", displayFunctionName("UnknownFn"))

        assertTrue(layoutTexts("Log", listOf("9")).contains("log"))
        assertTrue(layoutTexts("ArcSin", listOf("1")).contains("asin"))
        assertTrue(layoutTexts("Sin", listOf("1")).contains("sin"))

        val doc = ExprDoc()
        doc.makeFunction("Log", listOf("9"))
        assertEquals("log(9)", doc.toGiac())
        val binom = ExprDoc()
        binom.makeFunction("Binomial", listOf("5", "2"))
        assertEquals("binomial(5, 2)", binom.toGiac())
        val arc = ExprDoc()
        arc.makeFunction("ArcSin", listOf("1"))
        assertEquals("asin(1)", arc.toGiac())
        assertFalse("显示文本不能泄漏旧函数名", layoutTexts("Binomial", listOf("5", "2")).contains("Binomial"))
    }

    @Test
    fun surdRendersRadicalWithEditableIndexOfRoot() {
        val doc = ExprDoc()
        doc.makeFunction("Surd", listOf("8", "3"))
        val box = ExprLayout(doc, measurer, 20f, colors).layout()
        val texts = inkTexts(box)
        assertTrue("根号折线要画出来", hasStroke(box))
        assertTrue("被开方数 8 要显示：$texts", texts.contains("8"))
        assertTrue("根指数 3 要显示：$texts", texts.contains("3"))
        assertFalse("不能显示 Surd 函数名：$texts", texts.any { it.contains("Surd") })
    }

    @Test
    fun plainTextDisplayMatchesGiacSyntaxInHistoryAndConsole() {
        assertEquals("log(9)", displayMathText("Log[9]"))
        assertEquals("log(9)", displayMathText("log(9)"))
        assertEquals("log10(100)", displayMathText("Log10[100]"))
        assertEquals("binomial(5, 2)", displayMathText("Binomial[5, 2]"))
        assertEquals("factorial(5, 2)", displayMathText("FactorialPower[5, 2]"))
        assertEquals("asin(1)", displayMathText("ArcSin[1]"))
        assertEquals("acos(1)", displayMathText("ArcCos[1]"))
        assertEquals("atan(1)", displayMathText("ArcTan[1]"))
        assertEquals("³√8", displayMathText("Surd[8, 3]"))
        assertEquals("³√8", displayMathText("surd(8, 3)"))
        assertEquals("ⁿ√x", displayMathText("Surd[x, n]"))
        assertEquals("solve(x = 1, x)", displayMathText("Solve[x==1, x]"))
        assertEquals("log(sin(1))", displayMathText("Log[Sin[1]]"))
        assertEquals("2 × log(9)", displayMathText("2*Log[9]"))

        val entries = listOf(
            SessionHistoryEntry("log(9)", "log(9)", 1, null),
            SessionHistoryEntry("surd(8, 3)", "2", 1, null),
        )
        val lines = recentHistoryForPreview(entries, 4)
        assertEquals("log(9)  = log(9)", lines[0].text)
        assertEquals("log(9)", lines[0].input)
        assertEquals("³√8  = 2", lines[1].text)
        assertEquals("³√8", lines[1].input)

        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue(calc.contains("displayMathText(e.input)"))
        assertTrue(calc.contains("displayMathText(it)"))
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue(console.contains("displayMathText(input)"))
        assertTrue(console.contains("displayMathText(body)"))
        val edit = source("java/com/nonvioce/cal/ui/EditView.kt")
        assertTrue(edit.contains("displayMathText(giacText)"))
    }

    @Test
    fun imaginaryUnitDisplayAndNegativeTexFallback() {
        assertEquals("-1", displayImaginaryUnit("-1"))
        assertEquals("i^i", displayImaginaryUnit("i^i"))
        val doc = ExprDoc()
        doc.insert(Lit("I", "i"))
        doc.insert(Lit("I", "i"))
        assertEquals("i*i", doc.toGiac())
        assertEquals(listOf("i", "i"), inkTexts(ExprLayout(doc, measurer, 20f, colors).layout()))
        assertEquals("-1", preserveNegativeSignInTex("-1", "1"))
        assertEquals("-1", preserveNegativeSignInTex("-1", "-1"))
        assertEquals("x-1", preserveNegativeSignInTex("x-1", "x-1"))
    }
}
