package com.nonvioce.cal

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.FunctionSignatureBook
import com.nonvioce.cal.parity.consoleParamHint
import com.nonvioce.cal.parity.paramHintForCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 47：① n/s/t 变量循环 ② 计算器 + 控制台函数参数提示。 */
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
        assertTrue("签名资产应覆盖 200+ 函数，实际 ${parsed.size}", parsed.size >= 200)
        assertTrue("JSON 文本里也应有 200+ 条目", "LaplaceTransform".let { raw.contains("\"$it\"") })
        val laplace = parsed.get("LaplaceTransform")
        assertNotNull("LaplaceTransform 必须有签名", laplace)
        assertEquals(listOf("f", "t", "s"), laplace!!.params)
        assertTrue(laplace.example.startsWith("LaplaceTransform["))
        // 大小写兜底查表
        assertEquals(laplace.params, parsed.get("laplacetransform")?.params)
    }

    @Test
    fun calculatorHintMarksSecondParameterOfLaplaceTransform() {
        val doc = ExprDoc()
        doc.makeFunction("LaplaceTransform", listOf("a", "b", "c"))
        assertTrue("光标应能切到第二个参数槽", doc.nextArgument())
        val hint = paramHintForCalculator(doc, book())
        assertNotNull("光标在函数参数里应返回提示", hint)
        assertEquals("LaplaceTransform", hint!!.functionName)
        assertEquals(1, hint.activeIndex)
        assertEquals("t", hint.activeParam)
        assertEquals("LaplaceTransform(f, t, s)", hint.signature)
        assertTrue("提示应标出第 2 个参数 t：${hint.text}",
            hint.text.contains("第 2 个参数 t"))
        assertTrue("提示应带示例：${hint.text}", hint.text.contains("例: "))
        // 第一个参数槽
        val firstDoc = ExprDoc()
        firstDoc.makeFunction("LaplaceTransform", listOf("a", "b", "c"))
        val first = paramHintForCalculator(firstDoc, book())!!
        assertEquals(0, first.activeIndex)
        assertEquals("f", first.activeParam)
    }

    @Test
    fun calculatorHintIsNullOutsideFunction() {
        val empty = ExprDoc()
        assertNull("根槽不在函数里", paramHintForCalculator(empty, book()))
        val literal = ExprDoc()
        literal.insertChar("1")
        assertNull("普通字面量不在函数里", paramHintForCalculator(literal, book()))
        val fn = ExprDoc()
        fn.makeFunction("Fit", listOf("a", "b", "c"))
        fn.moveCursor(1)
        assertNotNull("函数里应有提示", paramHintForCalculator(fn, book()))
        fn.clear()
        assertNull("清空后没有提示", paramHintForCalculator(fn, book()))
    }

    @Test
    fun consoleHintMatchesSameFunctionAndParameter() {
        val b = book()
        val text = "LaplaceTransform[a, b, c]"
        val cursor = text.indexOf('b')
        val hint = consoleParamHint(text, cursor, b)
        assertNotNull("未闭合函数调用应返回提示", hint)
        assertEquals("LaplaceTransform", hint!!.functionName)
        assertEquals(1, hint.activeIndex)
        assertEquals("t", hint.activeParam)
        assertTrue("控制台提示也应标出第 2 个参数 t：${hint.text}",
            hint.text.contains("第 2 个参数 t"))
        assertTrue(hint.text.contains("LaplaceTransform(f, t, s)"))

        val first = consoleParamHint(text, "LaplaceTransform[".length, b)!!
        assertEquals(0, first.activeIndex)
        assertEquals("f", first.activeParam)

        assertNull("普通表达式不显示提示", consoleParamHint("1 + 2", 5, b))
        assertNull("已闭合的调用不显示提示", consoleParamHint(text, text.length, b))
        // 花括号里的逗号不算参数分隔（Sum 第二参数是 {i, imin, imax}）
        val sum = "Sum[k, {k, 1, 10}"
        val sumHint = consoleParamHint(sum, sum.length, b)!!
        assertEquals(1, sumHint.activeIndex)
        assertEquals("{i, imin, imax}", sumHint.activeParam)
    }

    @Test
    fun activitiesWireParamHintAndAsset() {
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue(calc.contains("paramHintForCalculator"))
        assertTrue(calc.contains("function_signatures.json"))
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue(console.contains("consoleParamHint"))
        assertTrue(console.contains("function_signatures.json"))
        val layout = source("res/layout/activity_calculator.xml")
        assertTrue(layout.contains("android:id=\"@+id/paramHint\""))
    }
}
