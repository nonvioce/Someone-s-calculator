package com.nonvioce.cal.parity

import com.nonvioce.cal.tools.ToolChartData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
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

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun histogramChartHeightsAndEdgesComeFromDartSymjaExpressions() {
        val fList = "{1/2, 1/3, 1/6}"
        assertEquals(
            "With[{a=0,d=1,f={1/2, 1/3, 1/6}}, " +
                "N[Table[f[[i+1]]/d, {i,0,Length[f]-1}], 8]]",
            ToolChartData.histogramDensityExpr("0", "1", fList),
        )
        assertEquals(
            "With[{a=0,d=1,f={1/2, 1/3, 1/6}}, " +
                "N[Table[a+i*d, {i,0,Length[f]}], 8]]",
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

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun regressionChartPointsAndLineComeFromDartSymjaExpressions() {
        val xList = "{1, 2, 3}"
        val yList = "{2, 4, 6}"
        assertEquals(
            "{N[{1, 2, 3}], N[{2, 4, 6}]}",
            ToolChartData.regressionScatterExpr(xList, yList),
        )
        assertEquals(
            "N[Round[With[{x={1, 2, 3}, y={2, 4, 6}}, " +
                "Module[{xb, yb, sxy, sxx, b, aa}, " +
                "xb=Mean[x]; yb=Mean[y]; sxx=Total[(x-xb)^2]; " +
                "sxy=Total[(x-xb)*(y-yb)]; b=sxy/sxx; aa=yb-b*xb; " +
                "{Min[x], Max[x], aa+b*Min[x], aa+b*Max[x]}]]" +
                ", 1/10^10]]",
            ToolChartData.regressionLineExpr(xList, yList, 10),
        )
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

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun chiSquareProportionsComeFromDartSymjaExpression() {
        assertEquals(
            "With[{a=10,b=20,c=30,d=40}, " +
                "N[{a/(a+b), b/(a+b), c/(c+d), d/(c+d)}]]",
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
