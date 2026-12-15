package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.matheclipse.core.eval.ExprEvaluator

/**
 * 绘图采样器回归：Table 结果必须确认是 List[...]，
 * 不能只因元素个数凑巧匹配就把未求值表达式的参数当成采样值。
 */
class PlotSamplerTest {

    @Test
    fun sampleAtEvaluatesExplicitPoints() {
        val ys = PlotSampler.sampleAt("x^2", "x", listOf(0.0, 1.0, 2.0))
        assertEquals(listOf(0.0, 1.0, 4.0), ys)
    }

    @Test
    fun listResultRequiresListHeadAndExactSize() {
        val evaluator = ExprEvaluator(false, 100.toShort())
        val list = evaluator.evaluate("{1, 2}")
        assertTrue(PlotSampler.isListResult(list, 2))

        // Hold[1, 2] 也是 IAST 且 size == 3（同 xs.size == 2 时的期望），但 head 不是 List。
        val hold = evaluator.evaluate("Hold[1, 2]")
        assertFalse(PlotSampler.isListResult(hold, 2))
        assertFalse(PlotSampler.isListResult(list, 3))
    }
}
