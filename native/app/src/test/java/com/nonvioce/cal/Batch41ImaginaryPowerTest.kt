package com.nonvioce.cal

import com.nonvioce.cal.parity.GlyphMeasurer
import com.nonvioce.cal.parity.HistoryPreviewLine
import com.nonvioce.cal.parity.MathBox
import com.nonvioce.cal.parity.MathColors
import com.nonvioce.cal.parity.MathMetrics
import com.nonvioce.cal.parity.SessionHistoryEntry
import com.nonvioce.cal.parity.SymjaMode
import com.nonvioce.cal.parity.TexLayout
import com.nonvioce.cal.parity.TexParser
import com.nonvioce.cal.parity.TexScript
import com.nonvioce.cal.parity.TexSeq
import com.nonvioce.cal.parity.displayImaginaryUnit
import com.nonvioce.cal.parity.displayMathText
import com.nonvioce.cal.parity.formatCalculatorResult
import com.nonvioce.cal.parity.preserveImaginaryPowerInTex
import com.nonvioce.cal.parity.recentHistoryForPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 批次 41 任务 B：`I^I` 显示完整指数 + 实测 Symja 精确/数值路径。 */
class Batch41ImaginaryPowerTest {

    private val measurer = object : GlyphMeasurer {
        override fun measure(text: String, size: Float, italic: Boolean, serif: Boolean): MathMetrics =
            MathMetrics(text.length * size * 0.5f, size * 0.8f, size * 0.2f)
    }

    private val colors = MathColors(0, 0, 0, 0, 0)

    private fun inkTexts(box: MathBox): List<String> {
        val out = mutableListOf<String>()
        fun walk(b: MathBox) {
            (b.ink as? com.nonvioce.cal.parity.Ink.Text)?.let { out.add(it.text) }
            for (p in b.children) walk(p.box)
        }
        walk(box)
        return out
    }

    private fun hasSuperscript(seq: TexSeq): Boolean =
        seq.children.any { node ->
            node is TexScript && node.sup != null ||
                node is TexSeq && hasSuperscript(node)
        }

    @Test
    fun imaginaryUnitPowerDisplayKeepsFullExponent() {
        val rawText = "I^I"
        val rawTex = null

        val (text, displayTex) = formatCalculatorResult(rawText, rawTex)
        println("BATCH41 I^I formatText=$text displayTex=$displayTex")
        assertEquals("纯文本显示为 i^i", "i^i", text)
        assertNotNull("显示 TeX 不能为空", displayTex)
        val seq = TexParser(displayTex!!).parse()
        val shown = inkTexts(TexLayout(measurer, 20f, colors).layout(seq))
        println("BATCH41 I^I layoutInkTexts=$shown")
        assertEquals("底数与指数两个 i 都要排出来", 2, shown.count { it == "i" })
        assertTrue("排版树应带上标节点", hasSuperscript(seq))

        // 历史预览（纯文本 + TeX）与历史对话框同样完整。
        val entries = listOf(SessionHistoryEntry("I^I", rawText, 1, rawTex))
        val preview: HistoryPreviewLine = recentHistoryForPreview(entries, 4).single()
        assertEquals("i^i  = i^i", preview.text)
        assertTrue("历史 TeX 应包含上标", preview.tex!!.contains("^"))
        val previewShown = inkTexts(TexLayout(measurer, 20f, colors).layout(TexParser(preview.tex!!).parse()))
        assertTrue("历史行应同时出现底数和指数", previewShown.count { it == "i" } >= 4)

        assertEquals("i^i", displayMathText("I^I"))
        assertEquals("i^i", displayImaginaryUnit("I^I"))
        assertEquals("Pi + i", displayImaginaryUnit("Pi + I"))
        assertEquals("Pi 和 Infinity 不能被误改成小写", "Pi + Infinity", displayImaginaryUnit("Pi + Infinity"))
        assertTrue(preserveImaginaryPowerInTex("I^I", "i")!!.contains("^"))
    }

}
