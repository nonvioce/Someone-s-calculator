package com.nonvioce.cal

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeypadState
import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.SymjaMode
import com.nonvioce.cal.parity.TexParser
import com.nonvioce.cal.parity.formatCalculatorResult
import com.nonvioce.cal.tools.ToolInputException
import com.nonvioce.cal.tools.computeChiSquareRows
import com.nonvioce.cal.tools.computeHypergeometricRows
import com.nonvioce.cal.tools.computeRegressionRows
import com.nonvioce.cal.tools.TestEngineBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 23：ocr2 medium（bug/security/performance）回归。 */
class Ocr2MediumFixesTest {
    init {
        TestEngineBridge.install()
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

    private inline fun expectMsg(block: () -> Unit): String {
        val e = runCatching(block).exceptionOrNull()
        assertTrue("应抛 ToolInputException，实际 $e", e is ToolInputException)
        return e!!.message.orEmpty()
    }

    @Test
    fun symjaModeWhitelistCoversHyperbolicAndInverseFunctions() {
        for (expr in listOf("sinh(1)", "cosh(1)", "tanh(1)", "asinh(1)", "acosh(2)", "log2(8)")) {
            assertTrue("应允许近似：$expr", SymjaMode.isApproximableResultText(expr))
        }
    }

    @Test
    fun exprDocBoundsAndCodecClampAndTexStrayClose() {
        val doc = ExprDoc()
        doc.insertChar("1")
        val bad = """{"root":{"children":[{"t":"lit","text":"1"}]},"cursor":{"steps":[],"offset":99}}"""
        com.nonvioce.cal.parity.ExprDocCodec.decodeInto(doc, bad)
        assertEquals("超范围光标应被夹到槽内", 1, doc.cursor.offset)
        doc.clear()
        assertNull("clear 清掉选区", doc.selection)
        val texErr = runCatching { TexParser("a}").parse() }.exceptionOrNull()
        assertTrue("错配结束符应抛出以便回退纯文本：$texErr", texErr is UnsupportedOperationException)
        val src = source("java/com/nonvioce/cal/parity/ExprDoc.kt")
        assertTrue(src.contains("if (cursor.offset > 0 && cursor.offset <= seq.children.size)"))
        assertTrue(src.contains("if (node.needsUpper)"))
        val codec = source("java/com/nonvioce/cal/parity/ExprDocCodec.kt")
        assertTrue(codec.contains("coerceIn(0, doc.slotAt(restored).children.size)"))
    }

    @Test
    fun emptyKeypadStateDoesNotCrash() {
        val empty = KeypadState(emptyList())
        assertNull(empty.page)
        assertEquals("scientific", CalcKeypad.pages.single().id)
    }

    @Test
    fun regressionAndChiSquareValidateBadInput() {
        assertTrue(
            expectMsg { computeRegressionRows(listOf("1 2", "3 3"), 10) }
                .startsWith("y 的取值不能全部相同"),
        )
        assertEquals(
            "列联表计数不能为负数",
            expectMsg { computeChiSquareRows(listOf("-1", "1", "2", "3"), 10) },
        )
        assertTrue(
            expectMsg { computeChiSquareRows(listOf("0", "0", "5", "5"), 10) }
                .contains("行和与列和都不能为 0"),
        )
    }

    @Test
    fun hypergeometricSkipsExactColumnForHugeTotal() {
        val r = computeHypergeometricRows(listOf("2001", "1", "1"), 6)
        val p = r.rows.first { it.label.startsWith("P(X = ") }
        assertTrue("超过上限不再输出精确分数：${p.text}", !p.text.contains("≈"))
        val pages = source("java/com/nonvioce/cal/tools/ToolPages.kt")
        assertTrue(pages.contains("HYPERGEOMETRIC_EXACT_MAX_N"))
    }

    @Test
    fun mediumUiAndCoreContracts() {
        val settings = source("java/com/nonvioce/cal/SettingsActivity.kt")
        assertTrue(settings.contains("setNavigationIconTint(primaryText())"))
        val tools = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(tools.contains("colorOnSurface()") && tools.contains("colorSurface()"))
        assertTrue(tools.contains("curveSpinner.setSelection(1)"))
        assertTrue(tools.contains("KEY_CURVED"))
        assertTrue(tools.contains("showToolFailure"))
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertFalse("MCP 弹窗已移除", calc.contains("showMcpDialog"))
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue(console.contains("activeDialog?.dismiss()"))
        val catalog = source("java/com/nonvioce/cal/tools/FunctionCatalog.kt")
        assertTrue(catalog.contains("@Volatile") && catalog.contains("cached"))
        assertTrue(source("res/drawable/ic_tool_casino.xml").contains("fillType=\"evenOdd\""))
        assertTrue(source("res/drawable/ic_tool_swap_horiz.xml").contains("M4,6h13v2H4z"))
        assertTrue(formatCalculatorResult("{{x->-1},{x->1}}", null).first.contains("\n"))
    }
}
