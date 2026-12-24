package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 绘图采样器（Giac 版）：逐点求值 + 列表形状判定。 */
class PlotSamplerTest {

    @Test
    fun sampleAtEvaluatesExplicitPoints() {
        val ys = PlotSampler.sampleAt("x^2", "x", listOf(0.0, 1.0, 2.0))
        assertEquals(listOf(0.0, 1.0, 4.0), ys)
    }

    @Test
    fun listResultRequiresListShapeAndExactSize() {
        assertTrue(PlotSampler.isListResult("[1, 2]", 2))
        assertTrue(PlotSampler.isListResult("list[1,2]", 2))
        assertFalse(PlotSampler.isListResult("Hold[1, 2]", 2))
        assertFalse(PlotSampler.isListResult("[1, 2]", 3))
        // Giac 的 `{...}` 是集合，不是列表。
        assertFalse(PlotSampler.isListResult("{1, 2}", 2))
    }
}
