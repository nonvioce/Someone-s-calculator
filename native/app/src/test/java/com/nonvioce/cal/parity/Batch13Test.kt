package com.nonvioce.cal.parity

import com.nonvioce.cal.keypad.CalcKeypad
import com.nonvioce.cal.keypad.KeyAction
import com.nonvioce.cal.tools.ConvRow
import com.nonvioce.cal.tools.ExactApproxFormatter
import com.nonvioce.cal.tools.SymjaToolEval
import com.nonvioce.cal.tools.binomialExactTableExpr
import com.nonvioce.cal.tools.computeBisectionRows
import com.nonvioce.cal.tools.computeBinomialRows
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
import com.nonvioce.cal.tools.computeRegressionStatsExpr
import com.nonvioce.cal.tools.computeStatisticalCharts
import com.nonvioce.cal.tools.computeSymmetryRows
import com.nonvioce.cal.tools.computeVectorNormalRows
import com.nonvioce.cal.tools.functionPlotFailureRows
import com.nonvioce.cal.tools.hypergeometricExactTableExpr
import com.nonvioce.cal.tools.parametricEquationText
import com.nonvioce.cal.ui.DisplaySpec
import com.nonvioce.cal.tools.TestEngineBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 批次 13：键位 }/, 换位 + 显示区间隙 + 历史 LaTeX + 17 工具精确值来自 Symja。
 */
class Batch13Test {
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

    // ------------------------------------------------------------------ 键位

    @Test
    fun bracketsAndBottomRowInKeypadTable() {
        val section = CalcKeypad.primarySection
        // 批次 78：短按 [ ]，花括号 { } 进长按；底行 ANS ] , 0 . ↵。
        assertEquals("[", section.keyAt(2, 1)?.label)
        assertEquals("[", section.keyAt(2, 1)?.payload)
        assertEquals("{", section.keyAt(2, 1)?.longPress?.payload)
        assertEquals("]", section.keyAt(3, 1)?.label)
        assertEquals("]", section.keyAt(3, 1)?.payload)
        assertEquals("}", section.keyAt(3, 1)?.longPress?.payload)
        assertEquals(",", section.keyAt(3, 2)?.label)
        assertEquals(KeyAction.COMMA, section.keyAt(3, 2)?.action)
        assertEquals("0", section.keyAt(3, 3)?.label)
        assertEquals(".", section.keyAt(3, 4)?.label)
        assertEquals(emptyList<String>(), CalcKeypad.validate())
    }

    // ------------------------------------------------------------------ 显示区间隙

    @Test
    fun displayStackHasNoSlackBetweenInputAndResult() {
        // 示例：显示区可用 274dp（手机 800dp 高：扣掉 44dp 顶栏与 1.6 倍键面后约 290dp 减 padding）
        // 单行表达式约 35dp、结果约 50dp；历史区吃掉剩余 185dp；输入/输出只隔 4dp。
        val h = DisplaySpec.stackHeights(274f, 35f, 50f)
        assertEquals(185f, h.historyDp, 0.001f)
        assertEquals(35f, h.inputDp, 0.001f)
        assertEquals(50f, h.resultDp, 0.001f)
        assertEquals(DisplaySpec.INPUT_RESULT_GAP_DP.toFloat(), h.gapDp, 0.001f)
        assertEquals("显示区必须被严丝合缝用完（无中间空档）", 274f, h.usedDp, 0.001f)
        // 旧版权重 1.1/1.0 会把 274dp 各分一半：表达式视口 ~143dp，内容 35dp → 中间空 ~108dp。
        val oldInputViewport = 274f * 1.1f / 2.1f
        val oldGap = oldInputViewport - 35f
        assertTrue("旧权重下中间空档应显著大于 0（根因数据）：$oldGap", oldGap > 100f)
    }

    @Test
    fun inputAndResultUseMinimalMd3SpacingNotHalfScreenWeights() {
        assertEquals(4, DisplaySpec.MIN_MD3_SPACING_DP)
        assertEquals(DisplaySpec.MIN_MD3_SPACING_DP, DisplaySpec.INPUT_RESULT_GAP_DP)
        val xml = source("res/layout/activity_calculator.xml")
        assertTrue("历史区仍是唯一带权重子项（0.75，吃掉剩余高度）",
            xml.contains("android:layout_weight=\"0.75\""))
        val inputBlock = xml.substringAfter("android:id=\"@+id/inputVerticalScroll\"")
            .substringBefore("</ScrollView>")
        assertFalse("表达式行不能再占权重", inputBlock.contains("layout_weight"))
        assertFalse("表达式行不能再用 72dp 最小高度撑空", inputBlock.contains("minHeight"))
        val resultBlock = xml.substringAfter("android:id=\"@+id/resultVerticalScroll\"")
            .substringBefore("</ScrollView>")
        assertFalse("结果行不能再占权重", resultBlock.contains("layout_weight"))
        assertFalse("结果行不能再用 72dp 最小高度撑空", resultBlock.contains("minHeight"))
        assertTrue("输入/输出之间只留 4dp（MD3 space50）",
            resultBlock.contains("android:layout_marginTop=\"4dp\""))
        assertFalse("不能再有 72dp minHeight 空档", xml.contains("android:minHeight=\"72dp\""))
    }

    // ------------------------------------------------------------------ 历史 LaTeX

    @Test
    fun historyPreviewCarriesTexAndFallsBackToPlainText() {
        val entries = listOf(
            SessionHistoryEntry("1+1", "2", 1, "2"),
            SessionHistoryEntry("1/3", "1/3", 2, "\\frac{1}{3}"),
            SessionHistoryEntry("bad[[", null, 3),
        )
        val lines = recentHistoryForPreview(entries, 4)
        assertEquals(3, lines.size)
        assertEquals("1+1  = 2", lines[0].text)
        // 批次 15：历史改为单行 `式子 = 结果`，tex 为拼接后的单行 TeX。
        assertEquals("\\frac{1}{3} = \\frac{1}{3}", lines[1].tex)
        assertEquals("1/3", lines[1].resultText)
        assertNull("失败条目无 TeX，退回文本", lines[2].tex)
        assertEquals("（失败）", lines[2].resultText)
        assertEquals("bad[[  （失败）", lines[2].text)
        assertEquals(0, lines.last().fadeIndex)
        assertEquals(2, lines.first().fadeIndex)
    }

    @Test
    fun historyStorePersistsOptionalTexWithoutBreakingOldSchema() {
        val dir = Files.createTempDirectory("cal-history-tex").toFile()
        try {
            val store = SessionHistoryStore(SessionStore(dir, "session.json"))
            store.record("1/3", "1/3", 5, "\\frac{1}{3}")
            store.record("1+1", "2", 6)
            store.save()
            val reloaded = SessionHistoryStore(SessionStore(dir, "session.json")).load()
            assertEquals(2, reloaded.size)
            assertEquals("\\frac{1}{3}", reloaded[0].tex)
            assertNull("无 TeX 条目保持旧三键口径", reloaded[1].tex)
            val raw = File(dir, "session.json").readText(Charsets.UTF_8)
            assertTrue(raw.contains("\"tex\""))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun historyPreviewRowsRenderWithTexViewAndFadeAlpha() {
        val xml = source("res/layout/activity_calculator.xml")
        assertTrue("历史容器是可编程 LinearLayout（多行 TexView）",
            xml.contains("android:id=\"@+id/historyPreview\""))
        val src = source("java/com/nonvioce/cal/CalculatorActivity.kt")
        assertTrue("历史结果用 TexView 渲染", src.contains("TexView(this)"))
        assertTrue("历史行把 Symja TeX 交给 TexView", src.contains("setResult(line.tex"))
        assertTrue("旧条目淡显走 HISTORY_FADE_ALPHAS", src.contains("DisplaySpec.HISTORY_FADE_ALPHAS"))
        assertTrue("历史行使用 mathColors（E-Ink 灰阶）", src.contains("historyMathColors"))
        assertTrue("CalculatorActivity 记录结果 TeX", src.contains("historyStore.record(expr, r.text.orEmpty(), r.elapsedMs, display.second)"))
    }

    // ------------------------------------------------------------------ 17 工具精确值（Symja 表达式）

    @Test
    fun toolExpressionsMirrorDartSymjaSource() {
        val binomExpr = binomialExactTableExpr("4", "1/3", 5)
        assertTrue(binomExpr.startsWith("[binomial(4, 0)*((1/3)^0)*(1-(1/3))^(4-(0))"))
        assertTrue(binomExpr.endsWith("binomial(4, 4)*((1/3)^4)*(1-(1/3))^(4-(4))]"))
        val hyperExpr = hypergeometricExactTableExpr("10", "4", "3", 0, 4)
        assertTrue(hyperExpr.startsWith("[binomial(4, 0)*binomial(10-4, 3-(0))/binomial(10, 3)"))
        assertTrue(hyperExpr.endsWith("binomial(4, 3)*binomial(10-4, 3-(3))/binomial(10, 3)]"))
        val stats = computeRegressionStatsExpr("[1, 2, 3]", "[2, 4, 6]", 10)
        assertTrue(stats.startsWith("evalf([mean([1, 2, 3])"))
        assertTrue(stats.endsWith(", 10)"))
        val pages = source("java/com/nonvioce/cal/tools/ToolPages.kt")
        val logic = source("java/com/nonvioce/cal/tools/ToolPageLogic.kt")
        assertTrue(pages.contains("fun binomialExactTableExpr"))
        assertTrue(pages.contains("binomial(\$n, \$i)"))
        assertTrue(pages.contains("exactApproxRows"))
        assertFalse("ToolPages 不再生成 Mathematica 表达式", pages.contains("With["))
        assertFalse("ToolPageLogic 不再用 Rationalize 表达式", logic.contains("Rationalize["))
        val tools = source("java/com/nonvioce/cal/ToolsActivity.kt")
        assertFalse("原生不得再用 double 概率冒充精确行",
            tools.contains("formatNumber(r.probabilities"))
    }

    @Test
    fun binomialExactFractionsForOneThird() {
        val r = computeBinomialRows(listOf("4", "1/3"), 10)
        val labels = r.rows.map { it.label }
        assertEquals(
            listOf(
                "期望 EX", "期望 EX（近似）", "方差 DX", "方差 DX（近似）",
                "P(X = 0)", "P(X = 1)", "P(X = 2)", "P(X = 3)", "P(X = 4)",
            ),
            labels,
        )
        assertEquals("4/3", r.rows[0].text)
        assertEquals("1.3333333333", r.rows[1].text)
        assertEquals("8/9", r.rows[2].text)
        assertEquals("0.8888888889", r.rows[3].text)
        val expected = listOf(
            "16/81 ≈ 0.1975308642",
            "32/81 ≈ 0.3950617284",
            "8/27 ≈ 0.2962962963",
            "8/81 ≈ 0.0987654321",
            "1/81 ≈ 0.012345679",
        )
        for (i in 0 until 5) {
            assertEquals("P(X = $i)", expected[i], r.rows[4 + i].text)
        }
        assertNotNull("EX 精确行带 TeX", r.rows[0].tex)
        // 批次 79：P 明细行补分数 TeX（精确 16/81 + 近似小数）。
        assertNotNull("P 明细行应带分数 TeX", r.rows[4].tex)
        assertTrue("P(X=0) TeX 应含 \\frac{16}{81}：${r.rows[4].tex}",
            r.rows[4].tex!!.contains("\\frac{16}{81}"))
        assertTrue("P(X=0) TeX 应含近似值：${r.rows[4].tex}",
            r.rows[4].tex!!.contains("\\approx 0.1975308642"))
        assertEquals(0, r.start)
        assertEquals(5, r.total)
        assertEquals(5, r.shown)
        assertEquals(5, r.chartProbabilities.size)
    }

    @Test
    fun binomialDecimalInputStillExactFractionFromSymja() {
        val r = computeBinomialRows(listOf("4", "0.3"), 10)
        assertEquals("6/5", r.rows[0].text)
        val p0 = r.rows.first { it.label == "P(X = 0)" }.text
        val exact0 = p0.substringBefore(" ≈ ").trim()
        assertTrue("p=0.3 也必须 Rationalize 成分数：$p0", Regex("^-?\\d+/\\d+$").matches(exact0))
        val p4 = r.rows.first { it.label == "P(X = 4)" }.text
        assertTrue("P(X=4) 精确部分是分数：$p4",
            Regex("^-?\\d+/\\d+$").matches(p4.substringBefore(" ≈ ").trim()))
    }

    @Test
    fun binomialTruncatesAt200LikeDart() {
        val expr = binomialExactTableExpr("300", "1/3", 200)
        assertTrue(expr.contains("binomial(300, 199)"))
        assertFalse(expr.contains("binomial(300, 200)"))
        assertEquals(200, com.nonvioce.cal.tools.DISTRIBUTION_DISPLAY_LIMIT)
    }

    @Test
    fun hypergeometricExactFractions() {
        val r = computeHypergeometricRows(listOf("10", "4", "3"), 10)
        assertEquals("6/5", r.rows[0].text)
        assertEquals("1.2", r.rows[1].text)
        assertEquals("14/25", r.rows[2].text)
        assertEquals("0.56", r.rows[3].text)
        assertEquals("1/6 ≈ 0.1666666667", r.rows.first { it.label == "P(X = 0)" }.text)
        assertEquals("1/2 ≈ 0.5", r.rows.first { it.label == "P(X = 1)" }.text)
        assertEquals("3/10 ≈ 0.3", r.rows.first { it.label == "P(X = 2)" }.text)
        assertEquals("1/30 ≈ 0.0333333333", r.rows.first { it.label == "P(X = 3)" }.text)
        assertEquals(4, r.total)
        assertEquals(4, r.chartProbabilities.size)
    }

    @Test
    fun regressionRowsComeFromDartSymjaExpression() {
        val rows = computeRegressionRows(listOf("1 2 3", "2 4 6"), 10)
        assertEquals(
            listOf(
                "x 均值 x̄", "y 均值 ȳ", "Σ(x−x̄)²", "Σ(y−ȳ)²", "Σ(x−x̄)(y−ȳ)",
                "相关系数 r", "斜率 b", "截距 a", "残差平方和", "决定系数 R²",
            ),
            rows.map { it.label },
        )
        val expected = listOf(2.0, 4.0, 2.0, 8.0, 4.0, 1.0, 2.0, 0.0, 0.0, 1.0)
        for (i in rows.indices) {
            val v = rows[i].text.toDoubleOrNull()
            assertNotNull("第 $i 行应是 Symja N[Round[..]] 数值：${rows[i].text}", v)
            assertEquals("第 $i 行数值", expected[i], v!!, 1e-9)
        }
        assertTrue("Dart 回归无 TeX", rows.all { it.tex == null })
    }

    @Test
    fun histogramRowsUseDartExpressionsAndExactFractions() {
        val r = computeHistogramRows(listOf("0", "1", "1/2 1/3 1/6", ""), 10)
        // 中位数 = 1（精确与近似同值，按 Dart exactAndApprox 只留一行）
        assertEquals(listOf("均值", "均值（近似）", "方差", "方差（近似）", "中位数"),
            r.rows.map { it.label })
        assertEquals("7/6", r.rows[0].text)
        assertEquals("1.1666666667", r.rows[1].text)
        assertEquals("1", r.rows[4].text)
        assertNotNull(r.rows[0].tex)
        assertEquals("边界标签用 Symja 原文", listOf("0", "1", "2", "3"), r.edgeLabels)
        val pct = computeHistogramRows(listOf("0", "1", "1/2 1/3 1/6", "3/4"), 10)
        assertTrue(pct.rows.any { it.label == "3/4 百分位数" })
    }

    @Test
    fun chiSquareAndMixedVarianceRowsExact() {
        val chi = computeChiSquareRows(listOf("10", "20", "30", "40"), 10)
        assertEquals("50/63", chi[0].text)
        assertEquals("0.7936507937", chi[1].text)
        assertNotNull(chi[0].tex)
        val mix = computeMixedVarianceRows(listOf("2 3", "1/2 3/2", "1 1"), 10)
        assertEquals("11/10", mix[0].text)
        assertEquals("1.1", mix[1].text)
        assertEquals("31/25", mix[2].text)
        assertEquals("1.24", mix[3].text)
    }

    @Test
    fun all17ToolsStillProduceExpectedRows() {
        // 1 错位相减
        assertEquals("3/2", computeCuoWeiRows(listOf("1", "0", "3", "0"), 10)[1].text)
        // 2/3 已单独测；4 卷积
        val conv = computeConvolutionRows(
            listOf(ConvRow("0", "1/2"), ConvRow("1", "1/2")),
            listOf(ConvRow("0", "1/3"), ConvRow("1", "1/3"), ConvRow("2", "1/3")),
            10,
        )
        assertTrue(conv[0].text.startsWith("1/6 ≈ "))
        // 5/6/7/8 已单独测；9 统计图表只有图表
        assertEquals(
            listOf("A", "B"),
            computeStatisticalCharts("bar", listOf(listOf("A", "0.5"), listOf("B", "2"))).labels,
        )
        // 10 分组分配
        assertEquals("150", computeGroupAllocationRows(listOf("5", "3"), 10)[0].text)
        // 11 n 边形染色
        assertEquals("30", computeCycleColoringRows(listOf("5", "3"), 10)[0].text)
        // 12 对称变换
        assertEquals(
            "(-7/5 ≈ -1.4, -1/5 ≈ -0.2)",
            computeSymmetryRows(listOf("1", "1", "2", "1", "0"), 0, 10)[0].text,
        )
        // 13 圆的方程
        assertEquals(
            "-2",
            computeCircleEquationRows(listOf("0", "0", "2", "0", "0", "2"), 10)[1].text,
        )
        // 14 三点法向量
        val vec = computeVectorNormalRows(listOf("0", "0", "0", "1", "0", "0", "0", "1", "0"))
        assertEquals("法向量 AB × AC", vec[0].label)
        // 15 二分法
        val bis = computeBisectionRows(listOf("x^3 - x - 2", "1", "2", "0.0001", "100"))
        assertEquals("近似解", bis[0].label)
        // 16 函数图像
        assertEquals("未能绘制的函数", functionPlotFailureRows(listOf("bad：x"))[0].label)
        // 17 参数方程
        assertEquals(
            "x = cos(t)，y = sin(t)；t ∈ [0, 6.3]，步长 0.1（共 64 个采样点）",
            parametricEquationText("cos(t)", "sin(t)", "0", "6.3", "0.1", 64),
        )
    }

    @Test
    fun exactSymjaProbeSanityUsesSameEngine() {
        // 防回归：Giac 引擎仍按小写函数名求值；精确列由 Kotlin 有理数产出。
        val raw = SymjaToolEval.exact("1/6 + 1/3")
        assertEquals("1/2", raw.text)
        val rows = ExactApproxFormatter.richRowsFor("P(X = 0)", "16/81", 10)
        assertEquals("16/81", rows[0].text)
        assertEquals("0.1975308642", rows[1].text)
        val table = computeBinomialRows(listOf("4", "1/3"), 10)
        val exact = table.rows
            .filter { it.label.startsWith("P(X = ") }
            .map { it.text.substringBefore(" ≈ ").trim() }
        assertEquals(listOf("16/81", "32/81", "8/27", "8/81", "1/81"), exact)
    }
}
