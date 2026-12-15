package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.matheclipse.core.eval.ExprEvaluator

/**
 * 批次 11b 根因回归：近似模式下函数结果必须落成小数。
 *
 * 走 `SymjaMode.twoStage` + 真实 Symja（与 `SymjaEngine.evaluateBlocking` 同一路径），
 * 钉死 ln(9)/sin(1)/sqrt(2)/1/3 的精确/近似对照。
 */
class SymjaApproximationTest {

    private val evaluator = ExprEvaluator(false, 100.toShort())
    private val decimal = Regex("^-?\\d+(\\.\\d+)?$")

    private fun eval(expr: String): String = evaluator.evaluate(expr).toString().trim()

    private fun run(expr: String, approximate: Boolean, digits: Int = 10): String =
        SymjaMode.twoStage(
            expr = expr,
            approximate = approximate,
            digits = digits,
            evalExact = { eval(it) },
            evalApprox = { eval(it) },
            textOf = { it },
        )

    private fun assertDecimal(value: String, prefix: String) {
        assertTrue("近似结果应是纯小数：$value", decimal.matches(value))
        assertTrue("近似结果应以 $prefix 开头：$value", value.startsWith(prefix))
    }

    @Test
    fun lnNineApproximatesButExactModeKeepsSymbolic() {
        val exact = run("Log[9]", approximate = false)
        assertTrue("精确模式应保留对数式：$exact", exact.contains("Log"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))

        val approx = run("Log[9]", approximate = true)
        assertDecimal(approx, "2.197224577")
    }

    @Test
    fun sinOneApproximatesButExactModeKeepsSymbolic() {
        val exact = run("Sin[1]", approximate = false)
        assertTrue("精确模式应保留 Sin：$exact", exact.contains("Sin"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(run("Sin[1]", approximate = true), "0.841470984")
    }

    @Test
    fun sqrtTwoApproximatesButExactModeKeepsSymbolic() {
        val exact = run("Sqrt[2]", approximate = false)
        assertTrue("精确模式应保留 Sqrt：$exact", exact.contains("Sqrt"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(run("Sqrt[2]", approximate = true), "1.414213562")
    }

    @Test
    fun oneThirdApproximatesButExactModeKeepsRational() {
        assertEquals("1/3", run("1/3", approximate = false))
        assertDecimal(run("1/3", approximate = true), "0.333333333")
    }

    @Test
    fun symbolicExpressionNeverApproximated() {
        val expr = "Expand[(x+1)^2]"
        assertEquals(run(expr, approximate = false), run(expr, approximate = true))
    }
}
