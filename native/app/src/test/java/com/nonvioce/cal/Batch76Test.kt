package com.nonvioce.cal

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.parity.ExprDoc
import com.nonvioce.cal.parity.Lit
import com.nonvioce.cal.parity.SymjaSerializer
import com.nonvioce.cal.parity.atomOfText
import com.nonvioce.cal.parity.displayFunctionName
import com.nonvioce.cal.parity.displayMathText
import com.nonvioce.cal.parity.formatCalculatorResult
import com.nonvioce.cal.parity.parseSolutionRules
import com.nonvioce.cal.parity.solutionLineTex
import com.nonvioce.cal.parity.solutionPlainLine
import com.nonvioce.cal.tools.CONSOLE_COMMANDS
import com.nonvioce.cal.tools.CONSOLE_HELP_SECTIONS
import com.nonvioce.cal.tools.ConsoleHelpCommand
import com.nonvioce.cal.tools.PlotSampler
import com.nonvioce.cal.tools.planConsoleCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 批次 76：:= 长按 purge / FactorialPower→perm / 函数实测 / 审计清单 1–10。 */
class Batch76Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative")

    private fun repoFile(relative: String): File = listOf(
        File(relative),
        File("../$relative"),
        File("../../$relative"),
    ).firstOrNull { it.isFile } ?: error("找不到仓库文件 $relative")

    @Test
    fun substLongPressIsGiacPurgeTemplate() {
        assertEquals(":=", CalcKeypad.SUBST.label)
        assertEquals(KeyAction.SUBST, CalcKeypad.SUBST.action)
        val long = CalcKeypad.SUBST.longPress
        assertNotNull(":= 长按必须有动作", long)
        assertEquals("purge", long!!.label)
        assertEquals(KeyAction.FUNCTION_PREFIXED, long.action)
        assertEquals("purge", long.payload)
        assertEquals("purge 插一个空槽", listOf(""), long.prefill)

        // 与 solve/dx 同一条 FUNCTION_PREFIXED 路径：打 x 得到 purge(x)。
        val doc = ExprDoc()
        doc.makeFunction(long.payload, long.prefill)
        doc.insertChar("x")
        assertEquals("purge(x)", doc.toGiac())
    }

    @Test
    fun keypadUsesGiacLowercaseNamesAndConstants() {
        assertEquals("solve", CalcKeypad.SOLVE.payload)
        assertEquals("diff", CalcKeypad.DIFFERENTIAL.payload)
        assertEquals("integrate", CalcKeypad.DIFFERENTIAL.longPress?.payload)
        assertEquals("sum", CalcKeypad.SUM.payload)
        assertEquals("product", CalcKeypad.SUM.longPress?.payload)
        assertEquals(listOf("n", "1", "infinity"), CalcKeypad.SUM.prefill)
        assertEquals("limit", CalcKeypad.LIMIT.payload)
        assertEquals("i", CalcKeypad.IMAGINARY.payload)
        assertEquals("sin", CalcKeypad.SIN.payload)
        assertEquals("asin", CalcKeypad.SIN.longPress?.payload)
        assertEquals("cos", CalcKeypad.COS.payload)
        assertEquals("acos", CalcKeypad.COS.longPress?.payload)
        assertEquals("tan", CalcKeypad.TAN.payload)
        assertEquals("atan", CalcKeypad.TAN.longPress?.payload)
        assertEquals("log", CalcKeypad.LN.payload)
        assertEquals("log10", CalcKeypad.LN.longPress?.payload)
        assertEquals("infinity", CalcKeypad.INFINITY.payload)
        assertEquals("binomial", CalcKeypad.C.payload)
        assertEquals("perm", CalcKeypad.C.longPress?.payload)
        assertEquals("pi", CalcKeypad.PI.payload)
        assertEquals("e", CalcKeypad.PI.longPress?.payload)
        assertEquals("surd", CalcKeypad.SQRT.longPress?.payload)

        val allKeys = CalcKeypad.pages.flatMap { p -> p.sections.flatMap { s -> s.slots.map { it.key } } }
        val payloads = allKeys.flatMap { k ->
            listOf(k.payload) + listOfNotNull(k.longPress?.payload) + k.choices.map { it.payload }
        }
        assertFalse("键面不再出现 FactorialPower", payloads.any { it == "FactorialPower" })
        assertFalse("键面不再出现 Mathematica 大写函数名", payloads.any {
            it in setOf("Solve", "D", "Integrate", "Sum", "Product", "Limit", "Sin", "Cos", "Tan", "Log", "Log10", "ArcSin", "ArcCos", "ArcTan", "Binomial", "Surd", "Sqrt")
        })
        assertFalse("键面常量不再用大写", payloads.any { it in setOf("Pi", "E", "I", "Infinity") })
    }

    @Test
    fun factorialPowerMappedToPermNotFactorial() {
        assertEquals("perm", displayFunctionName("FactorialPower"))
        assertEquals("perm", displayFunctionName("perm"))
        val doc = ExprDoc()
        doc.makeFunction("FactorialPower", listOf("5", "2"))
        assertEquals("perm(5, 2)", doc.toGiac())
        assertEquals("perm(5, 2)", displayMathText("perm(5, 2)"))
        // 显示层只认 Giac 语法，旧方括号写法不再被改写（仍原样显示）。
        assertEquals("FactorialPower[5, 2]", displayMathText("FactorialPower[5, 2]"))
        assertFalse(displayMathText("perm(5, 2)").contains("factorial"))

        val calc = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("√ 键用 Giac sqrt", calc.contains("\"sqrt\""))
        assertFalse("不再插 Sqrt 大写名", calc.contains("\"Sqrt\""))
        assertTrue("常量显示映射用 Giac 小写名", calc.contains("\"pi\" -> \"π\"") && calc.contains("\"infinity\" -> \"∞\""))
    }

    @Test
    fun bracesSerializeAsGiacListAndMatrix() {
        val single = ExprDoc()
        single.makeBrace()
        single.insertChar("1")
        single.insert(Lit(","))
        single.insertChar("2")
        assertEquals("[1,2]", single.toGiac())

        val matrix = ExprDoc()
        matrix.makeMatrix2x2()
        assertEquals("[[1,2],[3,4]]", SymjaSerializer.serializeSeq(matrix.root))
        assertFalse("矩阵序列化不得出现 Giac 集合花括号", matrix.toGiac().contains("{"))

        val lim = ExprDoc()
        lim.makeBigOp("limit", variable = "x", lower = "0", upper = "")
        lim.insertChar("x")
        assertEquals("limit(x, x, 0)", lim.toGiac())
    }

    @Test
    fun solutionRulesPreferGiacListAndAssignmentShapes() {
        val single = parseSolutionRules("list[x=1]")
        assertNotNull(single)
        assertEquals(1, single!!.size)
        assertEquals(listOf("x" to "1"), single[0].assigns)
        assertEquals("x = 1", solutionPlainLine(single, 0))

        val pair = parseSolutionRules("list[x=1,y=2]")!!
        assertEquals(listOf("x" to "1", "y" to "2"), pair[0].assigns)

        val nested = parseSolutionRules("list[list[x=1,y=2],list[x=3,y=4]]")!!
        assertEquals(2, nested.size)
        assertEquals(listOf("x" to "3", "y" to "4"), nested[1].assigns)
        assertEquals("x_{2}=3,\\;y_{2}=4", solutionLineTex(nested, 1))

        val bare = parseSolutionRules("x=1")!!
        assertEquals(listOf("x" to "1"), bare[0].assigns)
        assertTrue(parseSolutionRules("list[]")!!.isEmpty())
        assertNull("数值列表不是解", parseSolutionRules("list[-1,1]"))
        assertNull("矩阵不是解", parseSolutionRules("[[1,2],[3,4]]"))

        // 旧 -> 形状仅兜底
        val legacy = parseSolutionRules("{{x->-1},{x->1}}")!!
        assertEquals(2, legacy.size)
        assertEquals("-1", legacy[0].assigns[0].second)

        assertEquals("x = 1", formatCalculatorResult("list[x=1]", null).first)
        assertEquals("-1, 1", formatCalculatorResult("list[-1,1]", null).first)
    }

    @Test
    fun consoleHelpHasSingleAssignmentForm() {
        val syntaxes = CONSOLE_HELP_SECTIONS
            .flatMap { it.items }
            .filterIsInstance<ConsoleHelpCommand>()
            .map { it.syntax }
        assertTrue("帮助只留 Giac 赋值 a := 42：$syntaxes", syntaxes.contains("a := 42"))
        assertFalse("帮助不再写 a = 42：$syntaxes", syntaxes.any { it.contains("a = 42") })
        val dart = repoFile("lib/console_core.dart").readText(Charsets.UTF_8)
        assertTrue(dart.contains("'a := 42'"))
        assertFalse(dart.contains("a = 42"))
    }

    @Test
    fun plotSamplerRejectsGiacSetAndConsolePlotSubstitutesAns() {
        assertFalse(PlotSampler.isListResult("{1,2}", 2))
        assertTrue(PlotSampler.isListResult("[1,2]", 2))
        assertTrue(PlotSampler.isListResult("list[1,2]", 2))

        val engine = source("java/com/nonvioce/cal/SymjaEngine.kt")
        assertTrue(engine.contains("fun substituteAns(expr: String): String"))
        val console = source("java/com/nonvioce/cal/ui/ConsoleActivity.kt")
        assertTrue("plot 先做 ans 注入", console.contains("SymjaEngine.substituteAns(expr)"))
        assertTrue("采样用注入后的表达式", console.contains("PlotSampler.sampleExplicit(sampleExpr"))
    }

    @Test
    fun displayLayerOnlyRewritesGiacSyntax() {
        assertEquals("log(9)", displayMathText("log(9)"))
        assertEquals("³√8", displayMathText("surd(8, 3)"))
        assertEquals("√2", displayMathText("sqrt(2)"))
        assertEquals("|-3|", displayMathText("abs(-3)"))
        assertEquals("Log[9]", displayMathText("Log[9]"))
        assertEquals("Solve[x==1, x]", displayMathText("Solve[x==1, x]"))
        assertFalse("atomOfText 不再把 -> 当关系符", atomOfText("->").name == "REL")
    }

    @Test
    fun consoleCommandsAndHelpAllPlanCleanly() {
        val sample = mapOf(
            "help" to "help",
            "clear" to "clear",
            "vars" to "vars",
            "reset" to "reset",
            "del" to "del x",
            "approx" to "approx on",
            "history" to "history",
            "plot" to "plot ans",
            "settings" to "settings",
        )
        assertEquals(
            "命令表每个命令都要有控制台实测样例",
            CONSOLE_COMMANDS.map { it.name }.toSet(),
            sample.keys,
        )
        for (cmd in CONSOLE_COMMANDS) {
            val p = planConsoleCommand(sample.getValue(cmd.name))
            assertNotNull("控制台命令 ${cmd.name} 应可解析", p)
            val plan = p!!
            assertNull("控制台命令 ${cmd.name} 不应报错：${plan.error}", plan.error)
            assertEquals(cmd, plan.command)
        }
        assertEquals("help", planConsoleCommand("?")?.command?.name)
        assertEquals("clear", planConsoleCommand("cls")?.command?.name)
        val plotAns = planConsoleCommand("plot ans")!!
        assertEquals("ans", plotAns.expr)

        val helpSyntaxes = CONSOLE_HELP_SECTIONS
            .flatMap { it.items }
            .filterIsInstance<ConsoleHelpCommand>()
            .map { it.syntax }
        for (cmd in CONSOLE_COMMANDS) {
            assertTrue("help 应包含 ${cmd.usage}：$helpSyntaxes", helpSyntaxes.any { it.startsWith(cmd.usage.substringBefore(" / ")) })
        }
    }

    @Test
    fun readmeAndNativeReadmeDescribeAndroidNativeGiac() {
        val readme = repoFile("README.md").readText(Charsets.UTF_8)
        val native = repoFile("native/README.md").readText(Charsets.UTF_8)
        assertTrue(readme.contains("Android 原生"))
        assertTrue(readme.contains("Giac"))
        assertFalse("不再把 Symja 写成当前求值引擎", readme.contains("真正的数学运算交给\nJava 侧的"))
        assertFalse(readme.contains("SymjaBridge.kt"))
        assertTrue(native.contains("Giac"))
        assertFalse(native.contains("Symja 直连"))
    }
}
