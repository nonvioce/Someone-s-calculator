package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 批次 3 回归：Dart / Kotlin 对 1/3、sqrt(2)/2 这类输入都必须同时给出
 * 精确串与近似串，不能只剩 12 位小数。
 *
 * Dart 侧断言在 `test/exact_approx_regression_test.dart`；这里用原生直连的
 * Symja 本体校验两条字符串。
 */
class ExactApproxRegressionTest {
    init {
        TestEngineBridge.install()
    }


    @Test
    fun oneThirdGivesExactAndApprox() {
        val r = ExactApproxFormatter.evaluate("1/3")
        assertEquals("1/3", r.exact)
        val n = r.approx.toDoubleOrNull()
        assertTrue("近似串应为小数：${r.approx}", n != null)
        assertTrue("近似串偏差过大：${r.approx}", abs(n!! - 1.0 / 3.0) < 1e-9)
        assertNotEquals(r.exact, r.approx)
    }

    @Test
    fun sqrtTwoOverTwoGivesExactAndApprox() {
        val r = ExactApproxFormatter.evaluate("Sqrt[2]/2")
        assertTrue("精确串不能为空", r.exact.isNotEmpty())
        assertTrue("精确串必须保留根式/符号，实际：${r.exact}", r.exact.contains("sqrt") || r.exact.contains("√") || r.exact.contains("^"))
        assertTrue("精确串不能是纯小数：${r.exact}", !Regex("^-?\\d+(\\.\\d+)?$").matches(r.exact))
        val n = r.approx.toDoubleOrNull()
        assertTrue("近似串应为小数：${r.approx}", n != null)
        assertTrue("近似串偏差过大：${r.approx}", abs(n!! - 0.7071067811865476) < 1e-9)
        assertNotEquals(r.exact, r.approx)
    }

    @Test
    fun rowsForOneThirdGivesExactAndApproxLines() {
        val rows = ExactApproxFormatter.rowsFor("均值", "1/3", 6)
        assertEquals(2, rows.size)
        assertEquals("均值", rows[0].first)
        assertEquals("1/3", rows[0].second)
        assertEquals("均值（近似）", rows[1].first)
        assertEquals("0.333333", rows[1].second)
    }

    @Test
    fun rowsForSqrtTwoOverTwoGivesExactAndApproxLines() {
        val rows = ExactApproxFormatter.rowsFor("半径", "Sqrt[2]/2", 6)
        assertEquals(2, rows.size)
        assertEquals("半径", rows[0].first)
        assertTrue(rows[0].second.contains("√") || rows[0].second.contains("sqrt"))
        assertEquals("半径（近似）", rows[1].first)
        assertEquals("0.707107", rows[1].second)
    }

    @Test
    fun rowsForIntegerResultOnlyOneLine() {
        val rows = ExactApproxFormatter.rowsFor("方案数", "5", 10)
        assertEquals(1, rows.size)
        assertEquals("方案数" to "5", rows[0])
    }
}
