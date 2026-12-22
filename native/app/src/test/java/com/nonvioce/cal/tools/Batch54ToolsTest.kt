package com.nonvioce.cal.tools

import com.nonvioce.cal.SymjaEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 批次 54：17 个工具逐个跑通（SymEngine 适配层补齐 With/Module/Table/Total/
 * Mean/Round/Rationalize 列表/StirlingS2/Cross/While 后，工具页实际口径不再报错）。
 *
 * 断言统一检查：结果行非空、不出现「暂不支持 / ERROR / Error」，并核对代表性数学值。
 */
class Batch54ToolsTest {

    private fun rows(label: String, rows: List<ToolRow>): List<ToolRow> {
        assertTrue("$label 应至少有 1 行结果", rows.isNotEmpty())
        for (r in rows) {
            val text = r.text
            assertFalse("$label/${r.label} 出现暂不支持：$text", text.contains("暂不支持"))
            assertFalse("$label/${r.label} 出现 ERROR：$text", text.contains("ERROR"))
            assertFalse("$label/${r.label} 出现 Error：$text", text.startsWith("Error"))
        }
        return rows
    }

    private fun row(rows: List<ToolRow>, label: String): ToolRow =
        rows.firstOrNull { it.label == label } ?: error("找不到结果行「$label」，实际：${rows.map { it.label }}")

    @Test
    fun engineAdapterSupportsMissingMathematicaForms() {
        assertEquals("4", SymjaEngine.evaluateSync("With[{x=2}, x^2]"))
        assertEquals("3", SymjaEngine.evaluateSync("Module[{x=2}, x+1]"))
        assertEquals("{1, 4, 9}", SymjaEngine.evaluateSync("Table[i^2, {i,1,3}]"))
        assertEquals("6", SymjaEngine.evaluateSync("Total[{1,2,3}]"))
        assertEquals("2", SymjaEngine.evaluateSync("Mean[{1,2,3}]"))
        assertEquals("0.33", SymjaEngine.evaluateSync("Round[1/3, 1/100]"))
        assertEquals("{1/2, 1/4}", SymjaEngine.evaluateSync("Rationalize[{0.5, 0.25}]"))
        assertEquals("7", SymjaEngine.evaluateSync("StirlingS2[4,2]"))
        assertEquals("14", SymjaEngine.evaluateSync("Factorial[2]*StirlingS2[4, 2]"))
        assertEquals("{0, 0, 1}", SymjaEngine.evaluateSync("Cross[{1,0,0},{0,1,0}]"))
        assertEquals(
            "3",
            SymjaEngine.evaluateSync("Module[{i=0,s=0}, While[i<3, s=s+i; i++]; s]"),
        )
        assertEquals("True", SymjaEngine.evaluateSync("Total[{1/2, 1/2}] == 1"))
        assertEquals("True", SymjaEngine.evaluateSync("With[{p=3/4}, And[Greater[p,0], Less[p,1]]]"))
        assertEquals("False", SymjaEngine.evaluateSync("With[{p=2}, And[Greater[p,0], Less[p,1]]]"))
    }

    @Test
    fun consoleAssignmentsAndFunctionDefinitionsStaySupported() {
        try {
            assertEquals("3", SymjaEngine.evaluateSync("a = 3"))
            assertEquals("6", SymjaEngine.evaluateSync("a + 3"))
            assertEquals("Null", SymjaEngine.evaluateSync("f(x) = x^2"))
            assertEquals("9", SymjaEngine.evaluateSync("f(3)"))
            assertEquals("5", SymjaEngine.evaluateSync("2 + 3"))
        } finally {
            SymjaEngine.evaluateSync("ClearAll[]")
        }
    }

    @Test
    fun cuoWeiXiangJianToolProducesExactAndApproxRows() {
        val r = rows("错位相减法", computeCuoWeiRows(listOf("1", "0", "2", "1"), 6))
        assertEquals("4", row(r, "A").text)
        assertEquals("-4", row(r, "B").text)
        assertTrue(r.any { it.label.startsWith("结果 S") && it.text.contains("S(n)") })
    }

    @Test
    fun binomialDistributionTool() {
        val r = rows("二项分布", computeBinomialRows(listOf("4", "1/2"), 6).rows)
        assertEquals("2", row(r, "期望 EX").text)
        assertEquals("1", row(r, "方差 DX").text)
        assertTrue(row(r, "P(X = 2)").text.contains("3/8"))
        assertTrue(row(r, "P(X = 0)").text.contains("1/16"))
    }

    @Test
    fun hypergeometricDistributionTool() {
        val r = rows("超几何分布", computeHypergeometricRows(listOf("10", "4", "3"), 6).rows)
        val p0 = row(r, "P(X = 0)").text
        assertTrue("P(X = 0) 应为 1/6 或近似：$p0", p0.contains("1/6") || p0.contains("0.166"))
        assertTrue(row(r, "期望 EX").text.contains("6/5") || row(r, "期望 EX").text.contains("1.2"))
    }

    @Test
    fun convolutionTool() {
        val r = rows(
            "卷积分布列",
            computeConvolutionRowsFlat(
                listOf("1", "1/2", "2", "1/2", "1", "1/2", "2", "1/2"),
                xRowCount = 2,
                digits = 6,
            ),
        )
        val middle = row(r, "X + Y = 3").text
        assertTrue("X+Y=3 概率应为 1/2：$middle", middle.contains("1/2") || middle.contains("0.5"))
        assertTrue("概率总和应为 1：${row(r, "概率总和").text}", row(r, "概率总和").text.contains("1"))
        val edge = row(r, "X + Y = 2").text
        assertTrue("X+Y=2 概率应为 1/4：$edge", edge.contains("1/4") || edge.contains("0.25"))
    }

    @Test
    fun chiSquareTool() {
        val r = rows("卡方检验", computeChiSquareRows(listOf("10", "20", "30", "40"), 6))
        val k2 = row(r, "K²").text
        assertTrue("K² 应为 50/63 或 0.79365：$k2", k2.contains("50/63") || k2.contains("0.79365"))
    }

    @Test
    fun regressionTool() {
        val r = rows("线性回归", computeRegressionRows(listOf("1 2 3", "2 4 6"), 6))
        assertEquals(10, r.size)
        assertEquals("2", row(r, "斜率 b").text)
        assertEquals("0", row(r, "截距 a").text)
        assertEquals("1", row(r, "相关系数 r").text)
        assertEquals("1", row(r, "决定系数 R²").text)
    }

    @Test
    fun mixedVarianceTool() {
        val r = rows("混合方差", computeMixedVarianceRows(listOf("1 1", "1 3", "1 5"), 6))
        assertEquals("2", row(r, "总均值 μ").text)
        assertEquals("4", row(r, "混合方差").text)
    }

    @Test
    fun histogramTool() {
        val page = computeHistogramRows(listOf("0", "1", "1/2 1/2", "3/4"), 6)
        val r = rows("直方图统计", page.rows)
        assertEquals("均值", r[0].label)
        assertEquals("1", row(r, "均值").text)
        assertEquals("1/4", row(r, "方差").text)
        assertEquals("1", row(r, "中位数").text)
        assertEquals(listOf("0", "1", "2"), page.edgeLabels)
    }

    @Test
    fun statisticalChartsTool() {
        val r = computeStatisticalCharts(
            "bar",
            listOf(listOf("A", "1"), listOf("B", "2"), listOf("C", "3")),
        )
        assertEquals(listOf("A", "B", "C"), r.labels)
        assertEquals(listOf(1.0, 2.0, 3.0), r.values)
    }

    @Test
    fun groupAllocationTool() {
        val r = rows("分组分配", computeGroupAllocationRows(listOf("4", "2"), 6))
        assertTrue("方案数应为 14：${r.first().text}", r.first().text.contains("14"))
        assertEquals("7", row(r, "斯特林数 S(4,2)").text)
    }

    @Test
    fun cycleColoringTool() {
        val r = rows("n 边形染色", computeCycleColoringRows(listOf("5", "3"), 6))
        assertTrue("染色方案数应为 30：${r.first().text}", r.first().text.contains("30"))
    }

    @Test
    fun symmetryToolAllModes() {
        val point = rows(
            "对称变换/点关于直线",
            computeSymmetryRows(listOf("1", "2", "0", "1", "0"), 0, 6),
        )
        val p = row(point, "对称点").text
        assertTrue("(1,2) 关于 x 轴对称应得 (1,-2)：$p", p.contains("1") && p.contains("-2"))

        val linePoint = rows(
            "对称变换/直线关于点",
            computeSymmetryRows(listOf("1", "0", "5", "1", "2"), 1, 6),
        )
        val lp = row(linePoint, "对称直线方程").text
        assertTrue("直线关于点对称方程应可读：$lp", lp.contains("x") && lp.contains("= 0"))

        val lineLine = rows(
            "对称变换/直线关于直线",
            computeSymmetryRows(listOf("1", "0", "0", "0", "1", "0"), 2, 6),
        )
        val ll = row(lineLine, "对称直线方程").text
        assertTrue("直线关于轴对称方程应可读：$ll", ll.contains("x") && ll.contains("= 0"))
    }

    @Test
    fun circleEquationTool() {
        val r = rows(
            "圆的方程",
            computeCircleEquationRows(listOf("1", "0", "0", "1", "-1", "0"), 6),
        )
        assertEquals("0", row(r, "D").text)
        assertEquals("0", row(r, "E").text)
        assertEquals("-1", row(r, "F").text)
        assertTrue(row(r, "圆心").text.contains("0"))
        assertEquals("1", row(r, "半径").text)
    }

    @Test
    fun vectorNormalTool() {
        val r = rows(
            "三点法向量",
            computeVectorNormalRows(
                listOf("1", "0", "0", "0", "1", "0", "0", "0", "1"),
            ),
        )
        val n = row(r, "法向量 AB × AC").text
        assertEquals("{1, 1, 1}", n)
    }

    @Test
    fun bisectionTool() {
        val r = rows(
            "二分法求根",
            computeBisectionRows(listOf("x^3 - x - 2", "1", "2", "0.0001", "100")),
        )
        val root = row(r, "近似解").text
        // 真根 x^3-x-2=0 为 1.5213797068；tol=1e-4，1.521423 误差 4.33e-5 < 1e-4。
        val approx = root.toDoubleOrNull()
        assertTrue("根应可解析：$root", approx != null)
        assertEquals("根应约 1.52138（容差 1e-4）：$root", 1.5213797068045674, approx!!, 1e-4)
        assertTrue(row(r, "迭代次数").text.toInt() > 0)
        assertTrue(row(r, "迭代过程").text.contains("迭代 1:"))
    }

    @Test
    fun plotToolsSampleFinitePoints() {
        val ys = PlotSampler.sampleExplicit("x^2", "x", -2.0, 2.0, 5)
        assertEquals(5, ys.size)
        assertEquals(4.0, ys.first(), 1e-9)
        assertEquals(0.0, ys[2], 1e-9)
        assertEquals(4.0, ys.last(), 1e-9)

        val xs = PlotSampler.sampleExplicit("2*Cos[t]", "t", 0.0, Math.PI, 3)
        val yt = PlotSampler.sampleExplicit("Sin[t]", "t", 0.0, Math.PI, 3)
        assertEquals(3, xs.size)
        assertEquals(2.0, xs.first(), 1e-9)
        assertEquals(0.0, yt.first(), 1e-9)
        assertTrue(xs.all { it.isFinite() } && yt.all { it.isFinite() })
    }

    @Test
    fun toolChartDataQueriesWork() {
        val hist = ToolChartData.histogramChartData(
            "0", "1", "{1/2, 1/2}",
            fallbackEdges = listOf(-1.0),
            fallbackHeights = listOf(-1.0),
        )
        assertTrue("直方图图表应走 SymEngine 表达式", hist.fromSymja)
        assertEquals(listOf(0.0, 1.0, 2.0), hist.edges)
        assertEquals(listOf(0.5, 0.5), hist.heights)

        val propsRaw = ToolChartData.chiSquareProportions("10", "20", "30", "40")
        assertTrue(propsRaw != null && propsRaw.size == 4)
        val props = propsRaw!!
        assertEquals(1.0 / 3.0, props[0], 1e-9)
        assertEquals(4.0 / 7.0, props[3], 1e-9)

        val regRaw = ToolChartData.regressionChartData("{1, 2, 3}", "{2, 4, 6}", 6)
        assertTrue(regRaw != null)
        val reg = regRaw!!
        assertEquals(3, reg.points.size)
        assertEquals(1.0 to 2.0, reg.points.first())
        assertEquals(3.0 to 6.0, reg.points.last())
        assertEquals(2, reg.line.size)
        assertEquals(1.0, reg.line.first().first, 1e-9)
        assertEquals(2.0, reg.line.first().second, 1e-9)
        assertEquals(3.0, reg.line.last().first, 1e-9)
        assertEquals(6.0, reg.line.last().second, 1e-9)
    }
}
