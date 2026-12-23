package com.nonvioce.cal.parity

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 批次 26：键位微调（n / dx 长按 ∫ / lim / i）+ CLR 长按 reset。
 * 覆盖 lim、n 与 Dart 版一致的输入/TeX 渲染，以及 reset 的落盘语义。
 */
class Batch26Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")

    private fun dartSource(relative: String): String = listOf(
        relative,
        "../$relative",
        "../../$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到 Dart 源文件 $relative（cwd=${File(".").absolutePath}）")

    private val measurer = object : GlyphMeasurer {
        override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics =
            MathMetrics(text.length * size * 0.5f, size * 0.8f, size * 0.2f)
    }

    private val colors = MathColors(0, 0, 0, 0, 0)

    @Test
    fun nKeyInsertsVariableNSameAsDart() {
        // Dart 版 `_Key('n', _Act.char, payload: 'n', mathVar: true)`：插入字面量 n。
        val key = CalcKeypad.secondarySection.keyAt(1, 0)!!
        assertEquals("n", key.label)
        assertEquals(KeyAction.CHAR, key.action)
        assertEquals("n", key.payload)
        assertTrue(key.mathVar)

        val doc = ExprDoc()
        doc.insertChar(key.payload)
        assertEquals("n", doc.toSymja())

        val seq = TexParser("n").parse()
        assertEquals(1, seq.children.size)
        assertEquals("n", (seq.children[0] as TexText).text)
        val box = TexLayout(measurer, 22f, colors).layout(seq)
        assertTrue("n 必须能排版出正宽度", box.metrics.width > 0f)
    }

    @Test
    fun limKeyMatchesDartBigOpAndRenders() {
        // Dart 版 `_Key('lim', _Act.bigOp, payload: 'Limit', prefill: ['x', '0'])`。
        val key = CalcKeypad.secondarySection.keyAt(1, 3)!!
        assertEquals("lim", key.label)
        assertEquals(KeyAction.BIG_OP, key.action)
        assertEquals("Limit", key.payload)
        assertEquals(listOf("x", "0"), key.prefill)

        val doc = ExprDoc()
        doc.makeBigOp(
            key.payload,
            variable = key.prefill[0],
            lower = key.prefill[1],
            upper = key.prefill.getOrNull(2).orEmpty(),
        )
        doc.insertChar("x")
        assertEquals("limit(x, x, 0)", doc.toSymja())

        val seq = TexParser("\\lim_{x \\to 0} x").parse()
        val op = seq.children[0] as TexBigOp
        assertEquals("Limit", op.kind)
        assertNotNull("lim 下方条件必须解析", op.lower)
        val box = TexLayout(measurer, 22f, colors).layout(seq)
        assertTrue("lim 排版宽度必须 > 0", box.metrics.width > 0f)
    }

    @Test
    fun nAndLimKeyPayloadsMatchDartKeypad() {
        val dart = dartSource("lib/calculator_page.dart")
        assertTrue("Dart lim 键动作", dart.contains("_Key('lim', _Act.bigOp,"))
        assertTrue("Dart lim payload/prefill", dart.contains("payload: 'Limit', prefill: ['x', '0']"))
        assertTrue("Dart n 变量键", dart.contains("_Key('n', _Act.char, payload: 'n', mathVar: true,"))
        assertTrue("Dart d/dx 动作", dart.contains("_Key('d/dx', _Act.fnPrefixed,"))
        assertTrue("Dart d/dx payload/prefill", dart.contains("payload: 'D', prefill: ['', 'x'],"))
        assertTrue("Dart d/dx shift ∫", dart.contains("_Key('∫', _Act.bigOp,"))
        assertTrue("Dart ∫ payload/prefill", dart.contains("payload: 'Integrate', prefill: ['x']"))
    }

    @Test
    fun clrLongPressResetIsWiredToFullSessionReset() {
        val clr = CalcKeypad.primarySection.keyAt(0, 6)!!
        assertEquals("CLR", clr.label)
        assertEquals("reset", clr.longPress?.label)
        assertEquals(KeyAction.RESET, clr.longPress?.action)
        assertFalse("长按 reset 不能复用 CLEAR 短按动作", clr.longPress?.action == KeyAction.CLEAR)

        val src = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("onKey 必须处理 RESET", src.contains("KeyAction.RESET ->"))
        assertTrue("reset 要清当前表达式", src.contains("input.clearAll()"))
        assertTrue("reset 要清结果区", src.contains("result.clearResult()"))
        assertTrue("reset 要清历史", src.contains("historyStore.clearHistory()"))
        assertTrue("reset 要落盘空 defs/历史", src.contains("historyStore.save(defs = emptyList())"))
        assertTrue("reset 要刷新历史预览", src.contains("updateHistoryPreview()"))
        assertTrue("reset 要清变量与 %", src.contains("SymjaEngine.clearAllAsync"))
        assertTrue("reset 要取消待执行预览", src.contains("handler.removeCallbacks(previewRunnable)"))
    }

    @Test
    fun clearHistoryAndSaveEmptyDefsProducesEmptySession() {
        val dir = Files.createTempDirectory("batch26-reset").toFile()
        try {
            val store = SessionHistoryStore(SessionStore(dir, "session.json"))
            store.record("1+1", "2")
            store.clearHistory()
            store.save(defs = emptyList())
            assertTrue("内存历史应为空", store.history().isEmpty())
            val data = SessionStore(dir, "session.json").load()!!
            assertEquals(0, data.getJSONArray("history").length())
            assertEquals(0, data.getJSONArray("defs").length())
        } finally {
            dir.deleteRecursively()
        }
    }
}
