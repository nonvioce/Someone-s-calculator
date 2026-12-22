package com.nonvioce.cal.parity

import com.nonvioce.cal.SymjaEngine
import com.nonvioce.cal.tools.SymjaEvalPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 批次 52：近似模式回归（SymEngine 后端）。
 * 精确模式保留符号串；近似模式输出按位数格式化的小数。
 */
class SymjaApproximationTest {

    private val decimal = Regex("^-?\\d+(\\.\\d+)?$")

    private fun eval(expr: String): String = SymjaEngine.evaluateSync(expr).trim()

    private fun approx(expr: String, digits: Int): String =
        SymjaEvalPool.evaluateApprox(expr, digits)

    private fun assertDecimal(value: String, prefix: String) {
        assertTrue("近似结果应是纯小数：$value", decimal.matches(value))
        assertTrue("近似结果应以 $prefix 开头：$value", value.startsWith(prefix))
    }

    @Test
    fun lnNineApproximatesButExactModeKeepsSymbolic() {
        val exact = eval("Log[9]")
        assertTrue("精确模式应保留对数式：$exact", exact.contains("log"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(approx("Log[9]", 10), "2.197224577")
    }

    @Test
    fun sinOneApproximatesButExactModeKeepsSymbolic() {
        val exact = eval("Sin[1]")
        assertTrue("精确模式应保留 Sin：$exact", exact.contains("sin"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(approx("Sin[1]", 10), "0.841470984")
    }

    @Test
    fun sqrtTwoApproximatesButExactModeKeepsSymbolic() {
        val exact = eval("Sqrt[2]")
        assertTrue("精确模式应保留根式：$exact", exact.contains("sqrt"))
        assertFalse("精确模式不能变成小数：$exact", decimal.matches(exact))
        assertDecimal(approx("Sqrt[2]", 10), "1.414213562")
    }

    @Test
    fun oneThirdApproximatesButExactModeKeepsRational() {
        assertEquals("1/3", eval("1/3"))
        assertDecimal(approx("1/3", 10), "0.333333333")
    }

    @Test
    fun symbolicExpressionNeverApproximated() {
        var result: SymjaEngine.Result? = null
        val latch = java.util.concurrent.CountDownLatch(1)
        SymjaEngine.evaluateAsync("x+x", approximate = true, preview = false, approxDigits = 10) {
            result = it
            latch.countDown()
        }
        assertTrue(latch.await(15, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(result!!.ok)
        assertEquals("2*x", result!!.text)
    }

    @Test
    fun imaginarySquareIsUnaffectedByApproximation() {
        assertEquals("-1", eval("I*I"))
        assertEquals("-1", eval("I^2"))
    }

    @Test
    fun nonNumericTextIsNotFormattedAsReal() {
        assertNull("非数值文本应交回精确结果", SymjaApproxFormatter.format("2*I", 10))
    }

    @Test
    fun formatterHonorsApproxDigits() {
        val formatted = SymjaApproxFormatter.format("2.1972245773362196", 10)
        assertTrue("格式化结果不能为空", formatted != null)
        assertDecimal(formatted!!, "2.1972245773")
        assertTrue("应按 10 位小数格式化：$formatted", formatted.substringAfter('.').length == 10)
    }
}
