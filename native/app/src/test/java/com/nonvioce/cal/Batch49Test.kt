package com.nonvioce.cal

import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.Func
import com.nonvioce.cal.parity.FunctionSignatureBook
import com.nonvioce.cal.parity.SlotStep
import com.nonvioce.cal.parity.consoleFunctionTemplate
import com.nonvioce.cal.parity.consoleFunctionTemplateCursorOffset
import com.nonvioce.cal.parity.functionTemplatePrefill
import com.nonvioce.cal.tools.ConsoleSuggestion
import com.nonvioce.cal.tools.applyConsoleSuggestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 49：函数选中后插空槽模板（计算器 + 控制台），撤掉大段文字提示。 */
class Batch49Test {

    private fun asset(name: String): File = listOf(
        File("src/main/assets/$name"),
        File("app/src/main/assets/$name"),
        File("native/app/src/main/assets/$name"),
    ).firstOrNull { it.isFile } ?: error("找不到 assets/$name：${File(".").absolutePath}")

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun book(): FunctionSignatureBook =
        FunctionSignatureBook.parse(asset("function_signatures.json").readText(Charsets.UTF_8))

    @Test
    fun makeFunctionWithThreeEmptySlotsLeavesCursorOnFirstSlot() {
        val doc = ExprDoc()
        doc.makeFunction("laplace", List(3) { "" })
        val func = doc.root.children.single() as Func
        assertEquals("laplace", func.name)
        assertEquals(3, func.args.size)
        assertTrue("三个参数槽都为空", func.args.all { it.children.isEmpty() })
        assertEquals(listOf(SlotStep(0, 0)), doc.cursor.steps)
        assertEquals(0, doc.cursor.offset)
    }

    @Test
    fun signatureAssetGivesTemplateArity() {
        val b = book()
        assertEquals(3, functionTemplatePrefill("laplace", b)!!.size)
        assertEquals(1, functionTemplatePrefill("sin", b)!!.size)
        assertEquals(2, functionTemplatePrefill("solve", b)!!.size)
        assertNull(functionTemplatePrefill("NoSuchFunction", b))
    }

    @Test
    fun calculatorPickUsesSignatureArity() {
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue(
            "函数面板选中按签名生成空槽 prefill",
            calc.contains("functionTemplatePrefill(name, signatureBook)"),
        )
        assertFalse(
            "不再只插单个槽的裸 makeFunction(name)",
            Regex("input\\.makeFunction\\(name\\)").containsMatchIn(calc),
        )
        assertTrue(
            "函数键也按签名个数插空槽",
            calc.contains("functionTemplatePrefill(key.payload, signatureBook)"),
        )
        // 已移除文字提示渲染与布局接线
        val layout = source("res/layout/activity_calculator.xml")
        assertFalse(layout.contains("paramHint"))
        val renderer = listOf(
            File("src/main/java/com/nonvioce/cal/ui/ParamHintRenderer.kt"),
            File("app/src/main/java/com/nonvioce/cal/ui/ParamHintRenderer.kt"),
            File("native/app/src/main/java/com/nonvioce/cal/ui/ParamHintRenderer.kt"),
        ).firstOrNull { it.isFile }?.readText(Charsets.UTF_8).orEmpty()
        assertFalse(renderer.contains("buildParamHintSpannable"))
    }

    @Test
    fun consoleTemplateLeavesEmptySlotsAndCursorAfterBracket() {
        val b = book()
        assertEquals("laplace(, , )", consoleFunctionTemplate("laplace", b))
        assertEquals("solve(, )", consoleFunctionTemplate("solve", b))
        assertEquals("sin()", consoleFunctionTemplate("sin", b))
        assertEquals(
            "光标落在 `(` 后第一个参数位置",
            "laplace(, , )".indexOf('(') + 1,
            consoleFunctionTemplateCursorOffset("laplace"),
        )
        assertEquals(8, consoleFunctionTemplateCursorOffset("laplace"))
        val suggestion = ConsoleSuggestion(
            name = "laplace",
            desc = "",
            template = consoleFunctionTemplate("laplace", b),
            cursorOffset = consoleFunctionTemplateCursorOffset("laplace"),
            ignoreCase = true,
        )
        val picked = applyConsoleSuggestion("lapl", 4, suggestion)
        assertEquals("laplace(, , )", picked.text)
        assertEquals(8, picked.cursor)
        assertEquals(picked.text.indexOf('(') + 1, picked.cursor)
        assertEquals('(', picked.text[picked.cursor - 1])

        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue(console.contains("consoleFunctionTemplate(s.name, signatureBook)"))
        assertTrue(console.contains("consoleFunctionTemplateCursorOffset(s.name)"))
        assertFalse("控制台常驻文字提示已撤", console.contains("consoleParamHint"))
    }
}
