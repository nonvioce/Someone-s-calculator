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
import org.matheclipse.core.eval.ExprEvaluator
import org.matheclipse.core.form.tex.TeXFormFactory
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
        val evaluator = ExprEvaluator(false, 100.toShort())
        val texFactory = TeXFormFactory()
        val value = evaluator.evaluate("I^I")
        val rawText = value.toString()
        val sb = StringBuilder()
        val converted = texFactory.convert(sb, value)
        val rawTex = sb.toString()
        println("BATCH41 I^I Symja.toString=$rawText TeXFormFactory=$rawTex converted=$converted")

        assertEquals("Symja 精确模式应原样保留 I^I", "I^I", rawText.trim())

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

    @Test
    fun symjaEngineResultForImaginaryPowerKeepsExponent() {
        val sync = SymjaEngine.evaluateSync("I^I")
        println("BATCH41 SymjaEngine.evaluateSync I^I=$sync")
        assertEquals("I^I", sync)

        val latch = CountDownLatch(1)
        var result: SymjaEngine.Result? = null
        SymjaEngine.evaluateAsync("I^I", approximate = false, preview = false) { r ->
            result = r
            latch.countDown()
        }
        assertTrue("evaluateAsync 应在 15s 内回调", latch.await(15, TimeUnit.SECONDS))
        val r = result!!
        println("BATCH41 SymjaEngine I^I ok=${r.ok} text=${r.text} tex=${r.tex} error=${r.error}")
        assertTrue("求值应成功：${r.error}", r.ok)
        assertEquals("I^I", r.text!!.trim())
        assertNotNull("结果 TeX 不能为空", r.tex)
        val shown = inkTexts(TexLayout(measurer, 20f, colors).layout(TexParser(r.tex!!).parse()))
        println("BATCH41 SymjaEngine I^I layoutInkTexts=$shown")
        assertEquals("结果区应排出两个 i", 2, shown.count { it == "i" })
    }

    @Test
    fun imaginaryUnitPowerNumericPathAndApproxModeReport() {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val numeric = evaluator.evaluate("N[I^I]").toString()
        println("BATCH41 N[I^I]=$numeric")
        val parsed = numeric.trim().trim('(', ')').toDoubleOrNull()
        assertTrue("N[I^I] 应能解析为数值：$numeric", parsed != null)
        assertTrue(
            "N[I^I] 应给出 0.207879576… 附近数值：$numeric",
            kotlin.math.abs(parsed!! - 0.20787957635076193) < 1e-4,
        )

        // 批次 45：实测对比 Round 与 N 对复数的输出（CI 日志可见），并放行 I^I 进近似第二段。
        val roundText = evaluator.evaluate("N[Round[I^I, 1/10^10]]").toString()
        println("BATCH45 N[Round[I^I, 1/10^10]]=$roundText")
        println("BATCH45 N[I^I]=$numeric")
        assertTrue("isApproximableResultText 应放行 I^I", SymjaMode.isApproximableResultText("I^I"))
    }

    @Test
    fun symjaEngineApproxModeFormatsImaginaryPower() {
        val latch = CountDownLatch(1)
        var result: SymjaEngine.Result? = null
        SymjaEngine.evaluateAsync(
            "I^I",
            approximate = true,
            preview = false,
            approxDigits = 12,
        ) { r ->
            result = r
            latch.countDown()
        }
        assertTrue("evaluateAsync 应在 15s 内回调", latch.await(15, TimeUnit.SECONDS))
        val r = result!!
        println("BATCH45 SymjaEngine approx I^I ok=${r.ok} text=${r.text} error=${r.error}")
        assertTrue("求值应成功：${r.error}", r.ok)
        val text = r.text!!.trim()
        assertTrue("近似结果应是 0.2078795763… 小数：$text", text.matches(Regex("^0\\.2078795763\\d+$")))
        assertEquals("应按 12 位小数格式化：$text", 12, text.substringAfter('.').length)
    }
}
