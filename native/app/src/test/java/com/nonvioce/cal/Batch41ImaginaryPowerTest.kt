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

/** 批次 41/60：`i^i` 显示完整指数 + Giac 精确/近似路径。 */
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
        val rawText = "i^i"
        val rawTex = "i^{i}"
        val (text, displayTex) = formatCalculatorResult(rawText, rawTex)
        assertEquals("纯文本显示为 i^i", "i^i", text)
        assertNotNull("显示 TeX 不能为空", displayTex)
        val seq = TexParser(displayTex!!).parse()
        val shown = inkTexts(TexLayout(measurer, 20f, colors).layout(seq))
        assertEquals("底数与指数两个 i 都要排出来", 2, shown.count { it == "i" })
        assertTrue("排版树应带上标节点", hasSuperscript(seq))

        val entries = listOf(SessionHistoryEntry("i^i", rawText, 1, rawTex))
        val preview: HistoryPreviewLine = recentHistoryForPreview(entries, 4).single()
        assertEquals("i^i  = i^i", preview.text)
        assertEquals("i^i", displayMathText("i^i"))
        assertEquals("i^i", displayImaginaryUnit("i^i"))
        assertTrue(preserveImaginaryPowerInTex("i^i", "i")!!.contains("^"))
    }

    @Test
    fun giacEngineResultForImaginaryPowerKeepsExponent() {
        val sync = SymjaEngine.evaluateSync("i^i")
        println("BATCH41 Giac evaluateSync i^i=$sync")
        assertTrue("不应返回 Error：$sync", !sync.startsWith("Error"))
        assertTrue("应保留复指数/指数形式：$sync", sync.contains("i") && (sync.contains("^") || sync.contains("exp(")))

        val latch = CountDownLatch(1)
        var result: SymjaEngine.Result? = null
        SymjaEngine.evaluateAsync("i^i", approximate = false, preview = false) { r ->
            result = r
            latch.countDown()
        }
        assertTrue("evaluateAsync 应在 15s 内回调", latch.await(15, TimeUnit.SECONDS))
        val r = result!!
        println("BATCH41 Giac i^i ok=${r.ok} text=${r.text} tex=${r.tex} error=${r.error}")
        assertTrue("求值应成功：${r.error}", r.ok)
        assertNotNull("结果 TeX 不能为空", r.tex)
    }

    @Test
    fun imaginaryUnitPowerApproximationPathIsAllowed() {
        assertTrue("isApproximableResultText 应放行 i^i", SymjaMode.isApproximableResultText("i^i"))
        val latch = CountDownLatch(1)
        var result: SymjaEngine.Result? = null
        SymjaEngine.evaluateAsync(
            "i^i",
            approximate = true,
            preview = false,
            approxDigits = 12,
        ) { r ->
            result = r
            latch.countDown()
        }
        assertTrue("evaluateAsync 应在 15s 内回调", latch.await(15, TimeUnit.SECONDS))
        val r = result!!
        println("BATCH45 Giac approx i^i ok=${r.ok} text=${r.text} error=${r.error}")
        assertTrue("求值应成功：${r.error}", r.ok)
        assertTrue("应返回数值：${r.text}", r.text!!.contains("0.207"))
    }
}
