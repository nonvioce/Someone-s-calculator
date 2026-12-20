package com.nonvioce.cal.parity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `test/symja_approx_fallback_test.dart` 与 symja_mode 语义的 Kotlin 侧断言。 */
class SymjaModeTest {

    @Test
    fun assignmentExpressionsSkipApproximation() {
        assertFalse(SymjaMode.shouldApplyApproximation("a = 1/3", true))
        assertFalse(SymjaMode.shouldApplyApproximation("a=1/3", true))
        assertFalse(SymjaMode.shouldApplyApproximation("f[x_] := x^2", true))
        assertFalse(SymjaMode.shouldApplyApproximation("", true))
        assertFalse(SymjaMode.shouldApplyApproximation("1/3", false))
    }

    @Test
    fun equationsAreNotMistakenForAssignments() {
        // 旧实现 (?!=) 只挡住 == 的第一个等号；这里必须放行。
        assertTrue(SymjaMode.shouldApplyApproximation("Solve[x^2-1==0, x]", true))
        assertTrue(SymjaMode.shouldApplyApproximation("x!=1", true))
        assertTrue(SymjaMode.shouldApplyApproximation("1/3", true))
    }

    @Test
    fun onlyNumericResultsAreApproximated() {
        assertTrue(SymjaMode.isNumericResultText("0.5"))
        assertTrue(SymjaMode.isNumericResultText("-3"))
        assertTrue(SymjaMode.isNumericResultText("1/3"))
        assertTrue(SymjaMode.isNumericResultText("1.0*10^-20"))
        assertFalse(SymjaMode.isNumericResultText("x^2+2*x+1"))
        assertFalse(SymjaMode.isNumericResultText("Sqrt[2]"))
        assertFalse(SymjaMode.isNumericResultText("{1,2}"))
        assertFalse(SymjaMode.isNumericResultText("Infinity"))
        assertFalse(SymjaMode.isNumericResultText("2*I"))
        assertFalse(SymjaMode.isNumericResultText(""))
        // 批次 45：Symja 复数数值 toString() 带外层括号 `(0.20788)`。
        assertTrue(SymjaMode.isNumericResultText("(0.20788)"))
        assertTrue(SymjaMode.isNumericResultText("((1/3))"))
        assertFalse(SymjaMode.isNumericResultText("(1)+(2)"))
        assertFalse(SymjaMode.isNumericResultText("(2*I)"))
    }

    @Test
    fun numericFunctionResultsAreApproximable() {
        // 批次 11b 根因回归：ln(9) 的精确结果 Log[9] 必须允许进入近似第二段。
        assertTrue(SymjaMode.isApproximableResultText("Log[9]"))
        assertTrue(SymjaMode.isApproximableResultText("2*Log[3]"))
        assertTrue(SymjaMode.isApproximableResultText("Sin[1]"))
        assertTrue(SymjaMode.isApproximableResultText("Sqrt[2]"))
        assertTrue(SymjaMode.isApproximableResultText("Sqrt[2]/2"))
        assertTrue(SymjaMode.isApproximableResultText("Pi/2"))
        assertTrue(SymjaMode.isApproximableResultText("1/3"))
        assertTrue(SymjaMode.isApproximableResultText("-3"))
        // 批次 45：I 进入白名单，`I^I` 的精确结果可进第二段近似。
        assertTrue(SymjaMode.isApproximableResultText("I^I"))
        assertTrue(SymjaMode.isApproximableResultText("2*I"))
        assertFalse(SymjaMode.isApproximableResultText("x^2+2*x+1"))
        assertFalse(SymjaMode.isApproximableResultText("Log[x]"))
        assertFalse(SymjaMode.isApproximableResultText("{1,2}"))
        assertFalse(SymjaMode.isApproximableResultText("Infinity"))
        assertFalse(SymjaMode.isApproximableResultText("Solve[x^2-1==0, x]"))
        assertFalse(SymjaMode.isApproximableResultText(""))
    }

    @Test
    fun numericFunctionResultTriggersSecondStage() {
        var asked = ""
        val result = SymjaMode.twoStage(
            expr = "Log[9]",
            approximate = true,
            digits = 10,
            evalExact = { "Log[9]" },
            evalApprox = {
                asked = it
                "2.1972245773"
            },
            textOf = { it },
        )
        assertEquals("N[Round[Log[9], 1/10^10]]", asked)
        assertEquals("2.1972245773", result)
    }

    @Test
    fun secondStageSymbolicResultStillKeepsExact() {
        val result = SymjaMode.twoStage(
            expr = "Log[9]",
            approximate = true,
            digits = 10,
            evalExact = { "Log[9]" },
            evalApprox = { "Log[9]" },
            textOf = { it },
        )
        assertEquals("Log[9]", result)
    }

    @Test
    fun approximateWrapperUsesRoundNotN() {
        assertEquals(
            "N[Round[0.3333333333333333, 1/10^15]]",
            SymjaMode.approximateResultExpr("0.3333333333333333", 15),
        )
        assertEquals(
            "N[Round[1/3, 1/10^5]]",
            SymjaMode.approximateResultExpr("1/3", 5),
        )
        // 含 I 的结果用 N[...]（Round 对复数按逐部取整，不保留设置位数）。
        assertEquals("N[I^I]", SymjaMode.approximateResultExpr("I^I", 10))
    }

    @Test
    fun secondStageFailureKeepsExactResult() {
        var secondCalled = false
        val result = SymjaMode.twoStage(
            expr = "1/3",
            approximate = true,
            digits = 15,
            evalExact = { "0.3333333333333333" },
            evalApprox = {
                secondCalled = true
                throw IllegalStateException("第二段通道错误")
            },
            textOf = { it },
        )
        assertTrue("第二段应当发起过", secondCalled)
        assertEquals("0.3333333333333333", result)
    }

    @Test
    fun secondStageSuccessWins() {
        val result = SymjaMode.twoStage(
            expr = "1/3",
            approximate = true,
            digits = 15,
            evalExact = { "1/3" },
            evalApprox = { "0.333333333333333" },
            textOf = { it },
        )
        assertEquals("0.333333333333333", result)
    }

    @Test
    fun symbolicResultDoesNotTriggerSecondStage() {
        var secondCalled = false
        val result = SymjaMode.twoStage(
            expr = "Expand[(x+1)^2]",
            approximate = true,
            digits = 15,
            evalExact = { "x^2+2*x+1" },
            evalApprox = {
                secondCalled = true
                "should-not-happen"
            },
            textOf = { it },
        )
        assertFalse("符号结果不该取近似", secondCalled)
        assertEquals("x^2+2*x+1", result)
    }

    @Test
    fun exactModeNeverCallsSecondStage() {
        var secondCalled = false
        val result = SymjaMode.twoStage(
            expr = "1/3",
            approximate = false,
            digits = 15,
            evalExact = { "1/3" },
            evalApprox = {
                secondCalled = true
                "0.333"
            },
            textOf = { it },
        )
        assertFalse(secondCalled)
        assertEquals("1/3", result)
    }
}
