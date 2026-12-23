package com.nonvioce.cal

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.parity.FunctionSignatureBook
import com.nonvioce.cal.parity.functionTemplatePrefill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 47：① n/s/t 变量循环 ② 静态函数签名资产（批次 49 起用于模板空槽个数）。 */
class Batch47Test {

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
    fun varNKeyCyclesThroughNST() {
        val key = CalcKeypad.VAR_N
        assertEquals("n", key.label)
        assertEquals("n", key.payload)
        assertEquals(KeyAction.CHAR, key.action)
        assertTrue("n 键保持数学变量样式", key.mathVar)
        assertEquals(listOf("n", "s", "t"), key.choices.map { it.label })
        assertEquals(listOf("n", "s", "t"), key.choices.map { it.payload })
        assertTrue(key.choices.all { it.action == KeyAction.CHAR })
        assertEquals(1, CalcKeypad.nextCycleIndex(0, key.choices.size))
        assertEquals(2, CalcKeypad.nextCycleIndex(1, key.choices.size))
        assertEquals(0, CalcKeypad.nextCycleIndex(2, key.choices.size))
    }

    @Test
    fun signatureAssetCoversFunctionsAndLaplaceTransform() {
        val raw = asset("function_signatures.json").readText(Charsets.UTF_8)
        val parsed = book()
        assertTrue("签名资产应覆盖 100+ 函数，实际 ${parsed.size}", parsed.size >= 100)
        assertTrue("JSON 文本里也应有小写 laplace 条目", raw.contains("\"laplace\""))
        val laplace = parsed.get("laplace")
        assertNotNull("laplace 必须有签名", laplace)
        assertEquals(listOf("expr", "t", "s"), laplace!!.params)
        assertTrue(laplace.example.startsWith("laplace("))
        // 大小写兜底查表
        assertEquals(laplace.params, parsed.get("Laplace")?.params)
    }

    @Test
    fun calculatorTemplateParamCountMatchesSignature() {
        val b = book()
        assertEquals(
            "laplace 模板应有 3 个空槽",
            listOf("", "", ""),
            functionTemplatePrefill("laplace", b),
        )
        assertEquals("sin 模板应有 1 个空槽", listOf(""), functionTemplatePrefill("sin", b))
        assertEquals(
            "solve 模板应有 2 个空槽",
            listOf("", ""),
            functionTemplatePrefill("solve", b),
        )
        assertNull("未收录签名退回默认 1 槽", functionTemplatePrefill("NoSuchFunction", b))
    }

    @Test
    fun activitiesWireTemplateAssetInsteadOfHints() {
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue(calc.contains("functionTemplatePrefill"))
        assertTrue(calc.contains("function_signatures.json"))
        assertFalse("大段文字提示的接线已撤", calc.contains("paramHint"))
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue(console.contains("consoleFunctionTemplate"))
        assertTrue(console.contains("function_signatures.json"))
        assertFalse("控制台常驻文字提示已撤", console.contains("paramHint"))
        val layout = source("res/layout/activity_calculator.xml")
        assertFalse(layout.contains("android:id=\"@+id/paramHint\""))
    }
}
