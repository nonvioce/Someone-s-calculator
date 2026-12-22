package com.nonvioce.cal.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 绘图采样器回归（批次 52：SymEngine 后端）。 */
class PlotSamplerTest {

    @Test
    fun sampleAtEvaluatesExplicitPoints() {
        val ys = PlotSampler.sampleAt("x^2", "x", listOf(0.0, 1.0, 2.0))
        assertEquals(listOf(0.0, 1.0, 4.0), ys)
    }

    @Test
    fun sampleAtMarksPoleAsNaN() {
        val ys = PlotSampler.sampleAt("1/x", "x", listOf(-1.0, 0.0, 1.0))
        assertEquals(-1.0, ys[0], 1e-12)
        assertTrue("x=0 处应为 NaN", ys[1].isNaN())
        assertEquals(1.0, ys[2], 1e-12)
    }
}
