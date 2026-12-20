package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory
import java.io.File

/** 批次 39：键面标签与编辑区/历史显示一致（只改显示，内部 Symja 名称/序列化不动）。 */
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
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun layoutTexts(name: String, prefill: List<String>): List<String> {
        val doc = ExprDoc()
        doc.makeFunction(name, prefill)
        return inkTexts(ExprLayout(doc, measurer, 20f, colors).layout())
    }

    @Test
    fun functionNamesDisplayKeypadLabelsButSerializeOriginalSymjaNames() {
        assertEquals("ln", displayFunctionName("Log"))
        assertEquals("lg", displayFunctionName("Log10"))
        assertEquals("C", displayFunctionName("Binomial"))
        assertEquals("P", displayFunctionName("FactorialPower"))
        assertEquals("asin", displayFunctionName("ArcSin"))
        assertEquals("acos", displayFunctionName("ArcCos"))
        assertEquals("atan", displayFunctionName("ArcTan"))
        assertEquals("solve", displayFunctionName("Solve"))
        assertEquals("sin", displayFunctionName("Sin"))
        assertEquals("原始名字不变", "UnknownFn", displayFunctionName("UnknownFn"))

        assertTrue(layoutTexts("Log", listOf("9")).contains("ln"))
        assertTrue(layoutTexts("Log10", listOf("100")).contains("lg"))
        assertTrue(layoutTexts("Binomial", listOf("5", "2")).contains("C"))
        assertTrue(layoutTexts("FactorialPower", listOf("5", "2")).contains("P"))
        assertTrue(layoutTexts("ArcSin", listOf("1")).contains("asin"))
        assertTrue(layoutTexts("ArcCos", listOf("1")).contains("acos"))
        assertTrue(layoutTexts("ArcTan", listOf("1")).contains("atan"))
        assertTrue(layoutTexts("Solve", listOf("x+1==0", "x")).contains("solve"))
        assertTrue(layoutTexts("Sin", listOf("1")).contains("sin"))
        assertTrue(layoutTexts("Cos", listOf("1")).contains("cos"))
        assertTrue(layoutTexts("Tan", listOf("1")).contains("tan"))

        // 内部 name / 序列化保持 Symja 原名
        val doc = ExprDoc()
        doc.makeFunction("Log", listOf("9"))
        assertEquals("Log[9]", doc.toSymja())
        val binom = ExprDoc()
        binom.makeFunction("Binomial", listOf("5", "2"))
        assertEquals("Binomial[5, 2]", binom.toSymja())
        val surd = ExprDoc()
        surd.makeFunction("Surd", listOf("8", "3"))
        assertEquals("Surd[8, 3]", surd.toSymja())
        val arc = ExprDoc()
        arc.makeFunction("ArcSin", listOf("1"))
        assertEquals("ArcSin[1]", arc.toSymja())
        assertFalse("显示文本不能泄漏 Symja 原名", layoutTexts("Binomial", listOf("5", "2")).contains("Binomial"))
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
    fun plainTextDisplayMatchesKeypadLabelsInHistoryAndConsole() {
        assertEquals("ln(9)", displayMathText("Log[9]"))
        assertEquals("ln(9)", displayMathText("Log(9)"))
        assertEquals("lg(100)", displayMathText("Log10[100]"))
        assertEquals("C(5, 2)", displayMathText("Binomial[5, 2]"))
        assertEquals("P(5, 2)", displayMathText("FactorialPower[5, 2]"))
        assertEquals("asin(1)", displayMathText("ArcSin[1]"))
        assertEquals("acos(1)", displayMathText("ArcCos[1]"))
        assertEquals("atan(1)", displayMathText("ArcTan[1]"))
        assertEquals("³√8", displayMathText("Surd[8, 3]"))
        assertEquals("ⁿ√x", displayMathText("Surd[x, n]"))
        assertEquals("solve(x==1, x)", displayMathText("Solve[x==1, x]"))
        assertEquals("ln(sin(1))", displayMathText("Log[Sin[1]]"))
        assertEquals("2 × ln(9)", displayMathText("2*Log[9]"))

        val entries = listOf(
            SessionHistoryEntry("Log[9]", "Log[9]", 1, null),
            SessionHistoryEntry("Surd[8, 3]", "2", 1, null),
        )
        val lines = recentHistoryForPreview(entries, 4)
        assertEquals("ln(9)  = ln(9)", lines[0].text)
        assertEquals("ln(9)", lines[0].input)
        assertEquals("³√8  = 2", lines[1].text)
        assertEquals("³√8", lines[1].input)

        // 控制台/历史对话框/无障碍描述都走 displayMathText。
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue(calc.contains("displayMathText(e.input)"))
        assertTrue(calc.contains("displayMathText(it)"))
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue(console.contains("[\$index]: \${displayMathText(input)}"))
        assertTrue(console.contains("text = displayMathText(body)"))
        val edit = source("java/com/nonvioce/cal/ui/EditView.kt")
        assertTrue(edit.contains("displayMathText(symjaText)"))
    }

    @Test
    fun imaginaryUnitSquaredDisplaysMinusOne() {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val texFactory = TeXFormFactory()

        fun rawTex(value: org.matheclipse.core.interfaces.IExpr): String {
            val sb = StringBuilder()
            texFactory.convert(sb, value)
            return sb.toString()
        }

        for (expr in listOf("I*I", "I^2")) {
            val value = evaluator.evaluate(expr)
            val rawText = value.toString()
            val tex = rawTex(value)
            println("BATCH39 $expr Symja.toString=$rawText TeXFormFactory=$tex")

            assertEquals("Symja 对 $expr 应给出 -1", "-1", rawText.trim())
            val (text, displayTex) = formatCalculatorResult(rawText, tex)
            println("BATCH39 $expr format=$text tex=$displayTex")
            assertEquals("$expr text 应为 -1", "-1", text)
            assertEquals("$expr tex 应为 -1", "-1", displayTex)
            val shown = inkTexts(
                TexLayout(measurer, 20f, colors).layout(TexParser(displayTex!!).parse()),
            ).joinToString("")
            assertEquals("$expr 显示应为 -1", "-1", shown)
        }

        // 键面 i 两次：内部 payload 是 I，序列化 I*I；显示仍为小写 i。
        val doc = ExprDoc()
        doc.insert(Lit("I", "i"))
        doc.insert(Lit("I", "i"))
        assertEquals("I*I", doc.toSymja())
        assertEquals(listOf("i", "i"), inkTexts(ExprLayout(doc, measurer, 20f, colors).layout()))

        // 普通负值链路正常。
        for ((expr, expected) in listOf("0-1" to "-1", "2-5" to "-3")) {
            val value = evaluator.evaluate(expr)
            val rawText = value.toString()
            val tex = rawTex(value)
            val (text, displayTex) = formatCalculatorResult(rawText, tex)
            assertEquals("$expr text", expected, text)
            assertEquals("$expr tex", expected, displayTex)
            val shown = inkTexts(
                TexLayout(measurer, 20f, colors).layout(TexParser(displayTex!!).parse()),
            ).joinToString("")
            assertEquals("$expr 显示", expected, shown)
        }
    }

    @Test
    fun displayTexRestoresLeadingMinusWhenSymjaTexDropsIt() {
        assertEquals("-1", preserveNegativeSignInTex("-1", "1"))
        assertEquals("-1", preserveNegativeSignInTex("-1", "-1"))
        assertNull(preserveNegativeSignInTex("-1", null))
        assertEquals("x-1", preserveNegativeSignInTex("x-1", "x-1"))
    }
}
