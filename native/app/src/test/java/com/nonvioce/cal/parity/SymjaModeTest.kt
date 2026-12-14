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
