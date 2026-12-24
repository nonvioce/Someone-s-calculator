package com.nonvioce.cal

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.Lit
import com.nonvioce.cal.parity.SymjaMode
import com.nonvioce.cal.parity.SymjaParser
import com.nonvioce.cal.parity.SymjaSerializer
import com.nonvioce.cal.parity.displayMathText
import com.nonvioce.cal.tools.CONSOLE_HELP_SECTIONS
import com.nonvioce.cal.tools.ConsoleHelpCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 73：函数面板滚动 / Giac 语法键位（=、:=、ans）回归。 */
class Batch73Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    @Test
    fun functionPaletteListUsesWeightedScrollAndBottomRoom() {
        val src = source("java/com/nonvioce/cal/FunctionPaletteDialog.kt")
        assertFalse("不再用固定 360dp 列表高度", src.contains("dp(360)"))
        assertFalse("不再嵌套在 MaterialAlertDialog 外层滚动里", src.contains("MaterialAlertDialogBuilder"))
        assertTrue("自建 Dialog 约束窗口高度", src.contains("Dialog(activity)") && src.contains("setLayout(width, height)"))
        assertTrue(
            "列表 ScrollView height=0 + weight=1 吃掉剩余高度",
            src.contains("LinearLayout.LayoutParams(") &&
                src.contains("ViewGroup.LayoutParams.MATCH_PARENT,") &&
                src.contains("                0,") &&
                src.contains("                1f,"),
        )
        assertTrue("列表底部留白 16dp", src.contains("LIST_BOTTOM_PADDING_DP = 16"))
        assertTrue("处理 IME inset", src.contains("WindowInsetsCompat.Type.ime()"))
        assertTrue("窗口随软键盘调整", src.contains("SOFT_INPUT_ADJUST_RESIZE"))
    }

    @Test
    fun keypadUsesGiacEquationAndAssignmentSyntax() {
        val allKeys = CalcKeypad.pages.flatMap { p -> p.sections.flatMap { s -> s.slots.map { it.key } } }
        assertEquals("=", CalcKeypad.SOLVE.longPress?.label)
        assertEquals("=", CalcKeypad.SOLVE.longPress?.payload)
        assertEquals("solve", CalcKeypad.SOLVE.payload)
        assertEquals(":=", CalcKeypad.SUBST.label)
        assertEquals(KeyAction.SUBST, CalcKeypad.SUBST.action)
        assertEquals("purge", CalcKeypad.SUBST.longPress?.label)
        assertEquals(KeyAction.FUNCTION_PREFIXED, CalcKeypad.SUBST.longPress?.action)
        assertEquals("purge", CalcKeypad.SUBST.longPress?.payload)
        assertEquals(listOf(""), CalcKeypad.SUBST.longPress?.prefill)
        assertFalse("键面不再出现 /.→", allKeys.any { it.label == "/.→" })
        assertFalse("solve 长按不再出现 ==", allKeys.any { it.longPress?.payload == "==" })
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("SUBST 插入 := ", calc.contains("KeyAction.SUBST -> input.insertLiteral(\":=\")"))
        assertFalse("不再插入替换规则骨架", calc.contains("/. x -> "))
    }

    @Test
    fun solveEquationSerializesWithSingleEquals() {
        val doc = ExprDoc()
        doc.makeFunction("solve", listOf("", "x"))
        for (c in "x+5") doc.insertChar(c.toString())
        doc.insert(Lit("="))
        doc.insertChar("7")
        assertEquals("solve(x+5=7, x)", doc.toSymja())

        val doc2 = ExprDoc()
        doc2.makeFunction("solve", listOf("", "x"))
        for (c in "x^2-1=0") doc2.insertChar(c.toString())
        assertEquals("solve(x^2-1=0, x)", doc2.toSymja())
    }

    @Test
    fun ansReplacesLegacyPercentEverywhere() {
        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("ANS 键插入 ans", calc.contains("KeyAction.ANS -> input.insertLiteral(\"ans\")"))
        assertFalse("不再插入 %", calc.contains("input.insertLiteral(\"%\""))

        assertEquals("ans", SymjaSerializer.serializeSeq(SymjaParser.parse("%")))
        assertEquals("ans+1", SymjaSerializer.serializeSeq(SymjaParser.parse("%+1")))
        assertEquals("ans", displayMathText("%"))
        assertEquals("2+ans", displayMathText("2+%"))

        val help = CONSOLE_HELP_SECTIONS
            .flatMap { it.items }
            .filterIsInstance<ConsoleHelpCommand>()
            .map { it.syntax }
        assertTrue("控制台帮助有 ans", help.contains("ans"))
        assertFalse("控制台帮助不再写 %", help.contains("%"))

        val engine = source("java/com/nonvioce/cal/SymjaEngine.kt")
        assertTrue("引擎调用宿主 ans 注入", engine.contains("SymjaMode.substituteAns(expr, lastOutput)"))
        assertFalse("旧 % 正则已移出引擎", engine.contains("private val percent"))
    }

    @Test
    fun substituteAnsInjectsLastOutputSafely() {
        assertEquals("(42)+1", SymjaMode.substituteAns("ans+1", "42"))
        assertEquals("2*(x+1)", SymjaMode.substituteAns("2*ans", "x+1"))
        assertEquals("(list[2])", SymjaMode.substituteAns("ans", "list[2]"))
        // 旧历史里的 % 也兼容替换
        assertEquals("(42)*3", SymjaMode.substituteAns("%*3", "42"))
        // 隐式乘法：2 后按 ANS 序列化成 2ans，同样要替换；数字字面量后允许
        assertEquals("2(42)", SymjaMode.substituteAns("2ans", "42"))
        assertEquals("2.5(42)", SymjaMode.substituteAns("2.5ans", "42"))
        // 变量名里的 ans 不误伤
        assertEquals("status+ansVar", SymjaMode.substituteAns("status+ansVar", "42"))
        assertEquals("x2ans", SymjaMode.substituteAns("x2ans", "42"))
        // 没有上次结果时原样交给 Giac
        assertEquals("ans+1", SymjaMode.substituteAns("ans+1", null))
    }
}
