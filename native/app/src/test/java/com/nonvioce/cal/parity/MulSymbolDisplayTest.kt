package com.nonvioce.cal.parity

import com.nonvioce.cal.keypad.CalcKeypad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 37：表达式输入区显示乘号 `×`，内部 payload / Symja 仍是 `*`。 */
class MulSymbolDisplayTest {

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

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    @Test
    fun exprDocKeepsStarPayloadWhileLayoutDisplaysTimes() {
        val doc = ExprDoc()
        doc.insertChar("2")
        doc.insertChar("*")
        doc.insertChar("3")
        assertEquals("内部 symja 仍是 2*3", "2*3", doc.toSymja())

        val texts = inkTexts(ExprLayout(doc, measurer, 20f, colors).layout())
        assertEquals(listOf("2", "×", "3"), texts)
        assertFalse("显示串不能露出裸 *", texts.joinToString("").contains('*'))
        assertEquals("2×3", texts.joinToString(""))

        // 解析器产出的 Lit("*")（软键盘/外接键盘输入 '*' 走同一路径）也显示 ×
        val parsed = SymjaParser.parse("2*3")
        assertEquals("2*3", SymjaSerializer.symjaOf(parsed))
        val parsedDoc = ExprDoc().apply { replaceWith(parsed) }
        val parsedTexts = inkTexts(ExprLayout(parsedDoc, measurer, 20f, colors).layout())
        assertEquals(listOf("2", "×", "3"), parsedTexts)
    }

    @Test
    fun explicitKeypadDisplayKeepsInternalStar() {
        val doc = ExprDoc()
        doc.insert(Lit("*", "×"))
        assertEquals("显式 display 不改内部 payload", "*", doc.toSymja())
        assertEquals(listOf("×"), inkTexts(ExprLayout(doc, measurer, 20f, colors).layout()))

        assertEquals("*", CalcKeypad.MULTIPLY.payload)
        assertEquals("×", CalcKeypad.MULTIPLY.label)

        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("键面 × 键显式显示为 ×", calc.contains("\"*\" -> \"×\""))
        val edit = source("java/com/nonvioce/cal/ui/EditView.kt")
        assertTrue("无障碍描述同样使用显示符号", edit.contains("displayMathText(giacText)"))
    }

    @Test
    fun historyPreviewAndConsoleHideRawStarInDisplayOnly() {
        val entries = listOf(SessionHistoryEntry("2*3", "6", 1, "6"))
        val lines = recentHistoryForPreview(entries, 4)
        assertEquals(1, lines.size)
        assertEquals("2 × 3  = 6", lines[0].text)
        assertEquals("2 × 3", lines[0].input)
        assertFalse("历史预览显示串不能有裸 *", lines[0].text.contains('*'))
        assertFalse("历史预览 input 显示串不能有裸 *", lines[0].input.contains('*'))
        // 内部 TeX 仍由 `*` 生成，不受显示映射影响
        assertEquals("2 \\cdot 3", lines[0].inputTex)

        // TeX 显示层把 \cdot 统一成 ×（golden 里的 TeX 字符串本身不变）
        val seq = TexParser("2 \\cdot 3").parse()
        val texTexts = seq.children.filterIsInstance<TexText>().map { it.text }
        assertEquals(listOf("2", "×", "3"), texTexts)

        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue("控制台输入框提交前还原 *", console.contains("replace('×', '*')"))
        assertTrue("控制台输入框显示 ×", console.contains("displayMultiplication(shown)"))
        assertTrue("控制台条目头显示 ×", console.contains("displayMathText(input)"))
        assertTrue("控制台结果行显示 ×", console.contains("text = displayMathText(body)"))
        assertEquals("2 × 3", displayMathText("2*3"))
        assertEquals("2 × 3", displayMathText("2 * 3"))
    }
}
