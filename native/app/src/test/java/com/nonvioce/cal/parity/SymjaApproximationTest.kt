package com.nonvioce.cal.parity

import com.nonvioce.cal.tools.SymjaEvalPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 批次 11b/60 根因回归：近似模式下函数结果必须落成小数（Giac evalf 路径）。
 */
class SymjaApproximationTest {

    private val decimal = Regex("^-?\\d+(\\.\\d+)?$")

    private fun eval(expr: String): String = SymjaEvalPool.evaluate(expr).trim()

    private fun evalFormatted(command: String, digits: Int): String {
        val text = SymjaEvalPool.evaluate(command)
        return SymjaApproxFormatter.format(text, digits) ?: text.trim()
    }

    private fun run(expr: String, approximate: Boolean, digits: Int = 10): String =
        SymjaMode.twoStage(
            expr = expr,
            approximate = approximate,
            digits = digits,
            evalExact = { eval(it) },
            evalApprox = { evalFormatted(it, digits) },
            textOf = { it },
        )

    private fun assertDecimal(value: String, prefix: String) {
        assertTrue("近似结果应是纯小数：$value", decimal.matches(value))
        assertTrue("近似结果应以 $prefix 开头：$value", value.startsWith(prefix))
    }

    @Test
    fun logNineApproximatesButExactModeKeepsSymbolic() {
        val exact = run("log(9)", approximate = false)
        assertTrue("精确模式应保留对数式：$exact", (exact.contains("log") || exact.contains("ln")) && exact.contains("9"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(run("log(9)", approximate = true), "2.197224577")
    }

    @Test
    fun sinOneApproximatesButExactModeKeepsSymbolic() {
        val exact = run("sin(1)", approximate = false)
        assertTrue("精确模式应保留 sin：$exact", exact.contains("sin("))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(run("sin(1)", approximate = true), "0.841470984")
    }

    @Test
    fun sqrtTwoApproximatesButExactModeKeepsSymbolic() {
        val exact = run("sqrt(2)", approximate = false)
        assertTrue("精确模式应保留根式：$exact", exact.contains("sqrt") || exact.contains("√"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(run("sqrt(2)", approximate = true), "1.414213562")
    }

    @Test
    fun oneThirdApproximatesButExactModeKeepsRational() {
        assertEquals("1/3", run("1/3", approximate = false))
        assertDecimal(run("1/3", approximate = true), "0.333333333")
    }

    @Test
    fun symbolicExpressionNeverApproximated() {
        val expr = "expand((x+1)^2)"
        assertEquals(run(expr, approximate = false), run(expr, approximate = true))
    }

    @Test
    fun imaginarySquareIsUnaffectedByApproximation() {
        assertEquals("-1", run("i*i", approximate = false))
        assertEquals("-1", run("i*i", approximate = true))
    }

    @Test
    fun formatterHonorsApproxDigits() {
        val wrapper = SymjaMode.approximateResultExpr("log(9)", 10)
        assertEquals("evalf(log(9), 10)", wrapper)
        val formatted = evalFormatted(wrapper.replace("log(9)", "log(9)"), 10)
        // evalFormatted 收到的命令是 evalf(...)，需直接求值：
        val direct = eval(wrapper)
        val out = SymjaApproxFormatter.format(direct, 10) ?: direct
        assertTrue("格式化结果不能为空：$direct", out.isNotEmpty())
        assertDecimal(out, "2.197224577")
        assertTrue("应按 10 位小数格式化：$out", out.substringAfter('.').length <= 10)
        assertTrue(formatted.isNotEmpty())
    }
}
