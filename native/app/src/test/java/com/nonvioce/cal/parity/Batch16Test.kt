package com.nonvioce.cal.parity

import com.nonvioce.cal.tools.TestEngineBridge
import com.nonvioce.cal.tools.ToolChartData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 批次 16：图表专用数据也走 Symja（对齐 Dart 的图表表达式原文）。
 *
 * 直方图 densities/edges、回归散点与直线端点、卡方各组比例都与 Dart
 * `lib/tools/` 下各 `.dart` 的 `session.compute(...)` 表达式逐字符一致，并用真实
 * Symja 求值核对数值。
 */
class Batch16Test {
    init {
        TestEngineBridge.install()
    }

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
        "../plugin-math-tools/src/main/$relative",
        "plugin-math-tools/src/main/$relative",
        "native/plugin-math-tools/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")

    @Test
    fun histogramChartHeightsAndEdgesComeFromDartSymjaExpressions() {
        val fList = "{1/2, 1/3, 1/6}"
        assertEquals(
            "seq([1/2, 1/3, 1/6][i]/(1), i=0..size([1/2, 1/3, 1/6])-1)",
            ToolChartData.histogramDensityExpr("0", "1", fList),
        )
        assertEquals(
            "seq((0)+i*(1), i=0..size([1/2, 1/3, 1/6]))",
            ToolChartData.histogramEdgesExpr("0", "1", fList),
        )
        // 兜底传明显不同的值：结果若来自 Symja 就不会是兜底值。
        val data = ToolChartData.histogramChartData(
            "0", "1", fList,
            fallbackEdges = listOf(-99.0),
            fallbackHeights = listOf(-99.0),
        )
        assertTrue("直方图图表数据必须来自 Symja", data.fromSymja)
        assertEquals(4, data.edges.size)
        data.edges.forEachIndexed { i, v -> assertEquals(i.toDouble(), v, 1e-8) }
        assertEquals(3, data.heights.size)
        assertDoubleList(listOf(0.5, 1.0 / 3.0, 1.0 / 6.0), data.heights)

        val tools = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(tools.contains("ToolChartData.histogramChartData("))
    }

    @Test
    fun regressionChartPointsAndLineComeFromDartSymjaExpressions() {
        val xList = "{1, 2, 3}"
        val yList = "{2, 4, 6}"
        assertEquals(
            "[[1, 2, 3], [2, 4, 6]]",
            ToolChartData.regressionScatterExpr(xList, yList),
        )
        val lineExpr = ToolChartData.regressionLineExpr(xList, yList, 10)
        assertTrue(lineExpr.startsWith("evalf([min([1, 2, 3]), max([1, 2, 3]), "))
        assertTrue(lineExpr.endsWith(", 10)"))
        assertTrue(lineExpr.contains("mean([1, 2, 3])"))
        assertTrue(lineExpr.contains("mean([2, 4, 6])"))
        assertFalse("不得残留 Mathematica With[", lineExpr.contains("With["))
        val data = ToolChartData.regressionChartData(xList, yList, 10)
        assertNotNull("回归图表数据必须由 Symja 表达式解析出来", data)
        assertEquals(
            listOf(1.0 to 2.0, 2.0 to 4.0, 3.0 to 6.0),
            data!!.points,
        )
        assertEquals(listOf(1.0 to 2.0, 3.0 to 6.0), data.line)

        val data2 = ToolChartData.regressionChartData("{1, 2, 3, 4}", "{2, 3, 5, 8}", 10)
        assertNotNull(data2)
        assertEquals(1.0, data2!!.line[0].first, 1e-9)
        assertEquals(1.5, data2.line[0].second, 1e-9)
        assertEquals(4.0, data2.line[1].first, 1e-9)
        assertEquals(7.5, data2.line[1].second, 1e-9)

        val tools = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(tools.contains("ToolChartData.regressionChartData("))
    }

    @Test
    fun chiSquareProportionsComeFromDartSymjaExpression() {
        assertEquals(
            "evalf([(10)/((10)+(20)), (20)/((10)+(20)), " +
                "(30)/((30)+(40)), (40)/((30)+(40))])",
            ToolChartData.chiSquareProportionsExpr("10", "20", "30", "40"),
        )
        val p = ToolChartData.chiSquareProportions("10", "20", "30", "40")
        assertNotNull("卡方比例必须由 Symja 表达式解析出来", p)
        assertEquals(1.0 / 3.0, p!![0], 1e-9)
        assertEquals(2.0 / 3.0, p[1], 1e-9)
        assertEquals(3.0 / 7.0, p[2], 1e-9)
        assertEquals(4.0 / 7.0, p[3], 1e-9)

        val tools = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(tools.contains("ToolChartData.chiSquareProportions("))
    }

    private fun assertDoubleList(expected: List<Double>, actual: List<Double>) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("第 $i 项", expected[i], actual[i], 1e-7)
        }
    }
}
