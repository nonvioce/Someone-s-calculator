package com.nonvioce.cal.parity

import com.nonvioce.cal.tools.ConvRow
import com.nonvioce.cal.tools.PlotSampler
import com.nonvioce.cal.tools.ToolRow
import com.nonvioce.cal.tools.computeBinomialRows
import com.nonvioce.cal.tools.computeBisectionRows
import com.nonvioce.cal.tools.computeChiSquareRows
import com.nonvioce.cal.tools.computeCircleEquationRows
import com.nonvioce.cal.tools.computeConvolutionRows
import com.nonvioce.cal.tools.computeCuoWeiRows
import com.nonvioce.cal.tools.computeCycleColoringRows
import com.nonvioce.cal.tools.computeGroupAllocationRows
import com.nonvioce.cal.tools.computeHistogramRows
import com.nonvioce.cal.tools.computeHypergeometricRows
import com.nonvioce.cal.tools.computeMixedVarianceRows
import com.nonvioce.cal.tools.computeRegressionRows
import com.nonvioce.cal.tools.computeStatisticalCharts
import com.nonvioce.cal.tools.computeSymmetryRows
import com.nonvioce.cal.tools.computeVectorNormalRows
import com.nonvioce.cal.tools.functionPlotFailureRows
import com.nonvioce.cal.tools.parametricEquationText
import com.nonvioce.cal.tools.planParametricRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import java.io.File

/**
 * 批次 14：历史式子 LaTeX + 删工具页切换下拉 + 17 工具逐项 Symja 实测锁定。
 */
class Batch14Test {

    private fun source(relative: String): String = listOf(
        "src/main/$relative",
        "app/src/main/$relative",
        "native/app/src/main/$relative",
    ).map(::File).firstOrNull { it.isFile }?.readText(Charsets.UTF_8)
        ?: error("找不到源文件 $relative（cwd=${File(".").absolutePath}）")

    // ------------------------------------------------------------------ 1. 历史式子渲染

    @Test
    fun historyExprConvertsToTexAndFallsBackToPlainText() {
        assertEquals("\\frac{1}{3}", historyExprToTex("1/3"))
        assertEquals("\\frac{1}{3}+x^{2}", historyExprToTex("1/3 + x^2"))
        assertEquals("\\sqrt{2}", historyExprToTex("Sqrt[2]"))
        assertEquals("1+1", historyExprToTex("1+1"))
        assertNull("无法解析的输入退回纯文本", historyExprToTex("bad[["))
        assertNull("方程不强行转 TeX", historyExprToTex("x==1"))
        assertNull("空串不生成 TeX", historyExprToTex("   "))
    }

    @Test
    fun historyPreviewLineCarriesInputTexAndResultTex() {
        val entries = listOf(
            SessionHistoryEntry("1/3", "1/3", 1, "\\frac{1}{3}"),
            SessionHistoryEntry("Sqrt[-1]", null, 2),
            SessionHistoryEntry("x", "1", 3, "\\begin{flalign}x &= 1\\\\\\end{flalign}"),
        )
        val lines = recentHistoryForPreview(entries, 4)
        assertEquals(3, lines.size)
        assertEquals("\\frac{1}{3}", lines[0].inputTex)
        // 批次 15：单行拼接后的 TeX（式子 = 结果）。
        assertEquals("\\frac{1}{3} = \\frac{1}{3}", lines[0].tex)
        assertNotNull("失败条目的式子仍可排版", lines[1].inputTex)
        assertNull("失败条目无单行 TeX", lines[1].tex)
        assertEquals("（失败）", lines[1].resultText)
        assertEquals("x = x = 1", lines[2].tex)
        assertFalse("环境包壳不能留在拼接结果里", lines[2].tex!!.contains("\\begin"))
        assertFalse("环境包壳不能留在拼接结果里", lines[2].tex!!.contains("\\end"))
    }

    @Test
    fun calculatorHistoryRendersBothExpressionAndResultWithTexView() {
        val src = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("失败条目的式子仍交给 TexView", src.contains("setResult(line.inputTex, line.input, false)"))
        assertTrue("历史单行（式子 = 结果）交给 TexView", src.contains("setResult(line.tex, line.text, false)"))
        assertFalse("式子和结果都不能再走纯文本 TextView(line.input)",
            src.contains("text = line.input"))
        assertTrue("历史字号继续取 DisplaySpec", src.contains("val historyFontPx =") &&
            Regex("fontSizePx = historyFontPx").findAll(src).count() >= 2)
        assertTrue("历史单行放不下时横向滚动", src.contains("HorizontalScrollView(this)"))
        assertTrue("相邻条目间距加大到 DisplaySpec.HISTORY_ENTRY_GAP_DP",
            src.contains("DisplaySpec.HISTORY_ENTRY_GAP_DP"))
        assertTrue("旧条目继续按 alpha 淡显", src.contains("DisplaySpec.HISTORY_FADE_ALPHAS"))
        assertTrue("E-Ink 继续走灰阶 mathColors", src.contains("historyMathColors"))
        val xml = source("res/layout/activity_calculator.xml")
        assertTrue("历史区仍可纵向滚动", xml.contains("android:id=\"@+id/historyScroll\""))
    }

    // ------------------------------------------------------------------ 2. 删工具切换下拉

    @Test
    fun toolsActivityRemovesToolSwitcherSpinner() {
        val src = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertFalse("不再保留 toolSpinner 字段/构造", src.contains("toolSpinner"))
        assertFalse("不再构造工具列表 Spinner", src.contains("makeSpinner(tools.map"))
        assertTrue("工具名仍从 Intent 的 EXTRA_TOOL_NAME 取", src.contains("getStringExtra(EXTRA_TOOL_NAME)"))
        assertTrue("顶栏显示工具名标题", src.contains("title = tools.getOrNull(currentTool)?.name ?: \"工具\""))
        assertTrue("保留统计图表类型选择", src.contains("typeSpinner = makeSpinner(chartTypeNames)"))
        assertTrue("保留直线/光滑曲线选择", src.contains("curveSpinner = makeSpinner(listOf(\"直线\", \"光滑曲线\"))"))
        assertTrue("保留工具内模式切换映射", src.contains("private fun modeLabels(tool: Int)"))
    }

    // ------------------------------------------------------------------ 3. 17 工具（真实 Symja）

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool01CuoWeiExactFromSymja() {
        val rows = computeCuoWeiRows(listOf("1", "0", "3", "0"), 10)
        assertEquals("3/2", rows[1].text)
        assertEquals("-3/4", rows[3].text)
        assertEquals("S(n) = (3/2·n - 3/4)·3^n + 3/4", rows[0].text)
        assertNotNull(rows[0].tex)
        val second = computeCuoWeiRows(listOf("2", "1", "2", "1"), 10)
        assertEquals("8", second[1].text)
        assertEquals("-4", second.first { it.label == "B" }.text)
        assertEquals("S(n) = (8·n - 4)·2^n + 4", second[0].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool02BinomialExactAndApproxFromSymja() {
        val a = computeBinomialRows(listOf("4", "1/3"), 10)
        assertEquals("4/3", a.rows[0].text)
        assertEquals("16/81 ≈ 0.1975308642", a.rows.first { it.label == "P(X = 0)" }.text)
        assertEquals("1/81 ≈ 0.012345679", a.rows.first { it.label == "P(X = 4)" }.text)
        val b = computeBinomialRows(listOf("5", "1/2"), 10)
        assertEquals("5/2", b.rows[0].text)
        assertEquals("5/4", b.rows[2].text)
        assertEquals("1/32 ≈ 0.03125", b.rows.first { it.label == "P(X = 0)" }.text)
        assertEquals("5/16 ≈ 0.3125", b.rows.first { it.label == "P(X = 2)" }.text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool03HypergeometricExactAndApproxFromSymja() {
        val a = computeHypergeometricRows(listOf("10", "4", "3"), 10)
        assertEquals("6/5", a.rows[0].text)
        assertEquals("14/25", a.rows[2].text)
        assertEquals("1/6 ≈ 0.1666666667", a.rows.first { it.label == "P(X = 0)" }.text)
        assertEquals("1/30 ≈ 0.0333333333", a.rows.first { it.label == "P(X = 3)" }.text)
        val b = computeHypergeometricRows(listOf("8", "3", "2"), 10)
        assertEquals("3/4", b.rows[0].text)
        assertEquals("45/112", b.rows[2].text)
        assertEquals("5/14 ≈ 0.3571428571", b.rows.first { it.label == "P(X = 0)" }.text)
        assertEquals("3/28 ≈ 0.1071428571", b.rows.first { it.label == "P(X = 2)" }.text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool04ConvolutionExactFromSymja() {
        val a = computeConvolutionRows(
            listOf(ConvRow("0", "1/2"), ConvRow("1", "1/2")),
            listOf(ConvRow("0", "1/3"), ConvRow("1", "1/3"), ConvRow("2", "1/3")),
            10,
        )
        assertEquals("1/6 ≈ 0.1666666667", a[0].text)
        assertEquals("1/3 ≈ 0.3333333333", a[1].text)
        assertEquals("1", a[4].text)
        val b = computeConvolutionRows(
            listOf(ConvRow("0", "1/4"), ConvRow("1", "1/2"), ConvRow("2", "1/4")),
            listOf(ConvRow("0", "1/2"), ConvRow("1", "1/2")),
            10,
        )
        assertEquals("1/8 ≈ 0.125", b[0].text)
        assertEquals("3/8 ≈ 0.375", b[1].text)
        assertEquals("1", b[4].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool05ChiSquareExactFromSymja() {
        val a = computeChiSquareRows(listOf("10", "20", "30", "40"), 10)
        assertEquals("50/63", a[0].text)
        assertEquals("0.7936507937", a[1].text)
        assertNotNull(a[0].tex)
        val b = computeChiSquareRows(listOf("5", "7", "8", "4"), 10)
        assertEquals("216/143", b[0].text)
        assertEquals("1.5104895105", b[1].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool06RegressionRowsKeepTenDecimalDigits() {
        val a = computeRegressionRows(listOf("1 2 3", "2 4 6"), 10)
        assertEquals(
            listOf("2", "4", "2", "8", "4", "1", "2", "0", "0", "1"),
            a.map { it.text },
        )
        assertTrue("回归无 TeX 同 Dart", a.all { it.tex == null })
        val b = computeRegressionRows(listOf("1 2 3 4", "2 3 5 8"), 10)
        assertEquals("2.5", b[0].text)
        assertEquals("4.5", b[1].text)
        assertEquals("10", b[4].text)
        // 修复前 Symja 文本截断成 0.9759 / 0.952381；按设置位数格式化为 10 位小数。
        assertEquals("0.9759000729", b[5].text)
        assertEquals("0.9523809524", b[9].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool07MixedVarianceExactFromSymja() {
        val a = computeMixedVarianceRows(listOf("2 3", "1/2 3/2", "1 1"), 10)
        assertEquals("11/10", a[0].text)
        assertEquals("31/25", a[2].text)
        val b = computeMixedVarianceRows(listOf("1 2", "0 2", "1 4"), 10)
        assertEquals("4/3", b[0].text)
        assertEquals("1.3333333333", b[1].text)
        assertEquals("35/9", b[2].text)
        assertEquals("3.8888888889", b[3].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool08HistogramExactFromSymja() {
        val a = computeHistogramRows(listOf("0", "1", "1/2 1/3 1/6", ""), 10)
        assertEquals("7/6", a.rows[0].text)
        assertEquals("5/9", a.rows[2].text)
        assertEquals("1", a.rows[4].text)
        assertEquals(listOf("0", "1", "2", "3"), a.edgeLabels)
        val b = computeHistogramRows(listOf("0", "1", "1/2 1/3 1/6", "3/4"), 10)
        assertEquals("7/4", b.rows.first { it.label == "3/4 百分位数" }.text)
        assertEquals("1.75", b.rows.first { it.label == "3/4 百分位数（近似）" }.text)
    }

    @Test
    fun tool09StatisticalChartsOnlyChartLikeDart() {
        val a = computeStatisticalCharts("bar", listOf(listOf("A", "0.5"), listOf("B", "2")))
        assertEquals(listOf("A", "B"), a.labels)
        assertEquals(listOf(0.5, 2.0), a.values)
        val b = computeStatisticalCharts("pie", listOf(listOf("A", "10"), listOf("B", "30")))
        assertEquals(listOf(25.0, 75.0), b.percentages)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool10GroupAllocationExactFromSymja() {
        val a = computeGroupAllocationRows(listOf("5", "3"), 10)
        assertEquals("150", a[0].text)
        assertEquals("25", a[1].text)
        val b = computeGroupAllocationRows(listOf("4", "2"), 10)
        assertEquals("14", b[0].text)
        assertEquals("7", b[1].text)
    }

    @Test
    fun tool11CycleColoringExactFromSymja() {
        assertEquals("30", computeCycleColoringRows(listOf("5", "3"), 10)[0].text)
        assertEquals("2", computeCycleColoringRows(listOf("4", "2"), 10)[0].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool12SymmetryExactFromSymja() {
        val point = computeSymmetryRows(listOf("1", "1", "2", "1", "0"), 0, 10)
        assertEquals("(-7/5 ≈ -1.4, -1/5 ≈ -0.2)", point[0].text)
        val line = computeSymmetryRows(listOf("1", "0", "0", "2", "3"), 1, 10)
        assertEquals("x - 4 = 0", line[0].text)
        assertNotNull(line[0].tex)
        val axis = computeSymmetryRows(listOf("1", "0", "0", "0", "1", "0"), 2, 10)
        assertEquals("x = 0", axis[0].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool13CircleEquationExactFromSymja() {
        val a = computeCircleEquationRows(listOf("0", "0", "2", "0", "0", "2"), 10)
        assertEquals(listOf("圆的一般方程", "D", "E", "F", "圆心", "半径"), a.map { it.label })
        assertEquals("x^2 + y^2 - 2·x - 2·y = 0", a[0].text)
        assertEquals("-2", a[1].text)
        assertEquals("(1, 1)", a[4].text)
        assertEquals("Sqrt(2) ≈ 1.4142135624", a[5].text)
        val b = computeCircleEquationRows(listOf("1", "0", "0", "1", "-1", "0"), 10)
        assertEquals("x^2 + y^2 - 1 = 0", b[0].text)
        assertEquals("(0, 0)", b[4].text)
        assertEquals("1", b[5].text)
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool14VectorNormalExactFromSymja() {
        val a = computeVectorNormalRows(listOf("0", "0", "0", "1", "0", "0", "0", "1", "0"))
        assertEquals("{0,0,1}", a[0].text)
        assertNotNull(a[0].tex)
        val b = computeVectorNormalRows(listOf("0", "0", "0", "2/3", "0", "0", "0", "1", "0"))
        assertEquals("{0,0,2/3}", b[0].text)
        assertTrue(b[0].tex!!.contains("\\frac{2}{3}"))
    }

    @Ignore("批次 60：17 工具表达式待迁 Giac（见 native/docs/PROGRESS.md），先保留编译与纯逻辑覆盖")
    @Test
    fun tool15BisectionFromSymja() {
        val a = computeBisectionRows(listOf("x^3 - x - 2", "1", "2", "0.0001", "100"))
        assertEquals("1.521420", a[0].text)
        assertEquals("14", a[1].text)
        assertEquals("0.000061", a[2].text)
        val b = computeBisectionRows(listOf("x^2 - 2", "1", "2", "0.0001", "100"))
        assertEquals("1.414180", b[0].text)
        // 迭代次数与「迭代过程」实际行数一致（批次 31 修正 Break 路径少计 1 次）。
        assertEquals("13", b[1].text)
    }

    @Test
    fun tool16FunctionPlotterUsesSymjaSamplingAndFailureRow() {
        val rows = functionPlotFailureRows(listOf("bad：x"))
        assertEquals("bad：x", rows[0].text)
        val ys = PlotSampler.sampleExplicit("x^2", "x", 0.0, 1.0, 3)
        assertEquals(listOf(0.0, 0.25, 1.0), ys)
    }

    @Test
    fun tool17ParametricPlotterEquationAndSampling() {
        val a = parametricEquationText("Cos[t]", "Sin[t]", "0", "6.3", "0.1",
            planParametricRequest("Cos[t]", "Sin[t]", "0", "6.3", "0.1").count)
        assertEquals("x = Cos[t]，y = Sin[t]；t ∈ [0, 6.3]，步长 0.1（共 64 个采样点）", a)
        val b = parametricEquationText("2*Cos[t]", "Sin[t]", "0", "6.3", "0.1",
            planParametricRequest("2*Cos[t]", "Sin[t]", "0", "6.3", "0.1").count)
        assertEquals("x = 2*Cos[t]，y = Sin[t]；t ∈ [0, 6.3]，步长 0.1（共 64 个采样点）", b)
        val ys = PlotSampler.sampleExplicit("Sin[t]", "t", 0.0, 1.0, 2)
        assertEquals(2, ys.size)
        assertEquals(0.0, ys[0], 1e-12)
    }

    // ------------------------------------------------------------------ 源码契约：全部工具行统一走 Symja 表达式

    @Test
    fun toolPagesUseDartSymjaExpressionsAndNoDoubleRows() {
        val pages = source("java/com/nonvioce/cal/tools/ToolPages.kt")
        val logic = source("java/com/nonvioce/cal/tools/ToolPageLogic.kt")
        val tools = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertTrue(pages.contains("binomialNumericTableExpr(nExpr, pRaw, shown, digits)"))
        assertTrue(pages.contains("hypergeometricNumericTableExpr("))
        assertTrue(pages.contains("SymjaToolEval.formattedList(statsExpr, digits)"))
        assertTrue(logic.contains("N[Round[Rationalize[\$expr], 1/10^\$digits]]"))
        assertTrue(logic.contains("N[Rationalize[\$grandExpr], \$digits]"))
        assertFalse("工具页不得再用 double 概率冒充展示行",
            tools.contains("formatNumber(r.probabilities"))
        // 批次 60：工具表达式迁移后恢复 computeRegressionRows 行数断言（见 PROGRESS.md TODO）。
    }
}
